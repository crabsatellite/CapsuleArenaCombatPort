package dev.capsulearena.tools.convert;

import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;

/** Publishes a new collection only after all of its component exports have finished. */
final class PlayPackExporter {
    private static final String IDENTITY = "content-identity.json";

    private PlayPackExporter() { }

    static int run(String[] args, PrintStream out) throws IOException {
        if (args.length != 3) {
            throw new IllegalArgumentException("--play-packs <content-root> <NEW-output-directory> <license-declaration>");
        }
        Path source = Path.of(args[0]).toRealPath();
        Path output = Path.of(args[1]).toAbsolutePath().normalize();
        if (output.getParent() == null) throw new FileAlreadyExistsException(output.toString());
        Path parent = output.getParent().toRealPath();
        output = parent.resolve(output.getFileName());
        if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(output.toString());
        if (output.startsWith(source)) throw new IOException("Output must be outside the source: " + output);

        byte[] descriptor = Files.readAllBytes(source.resolve(IDENTITY));
        String configuredIdentity = System.getProperty(ToolContentIdentity.PROPERTY, "");
        if (configuredIdentity.isBlank() || !Arrays.equals(descriptor, Files.readAllBytes(Path.of(configuredIdentity)))) {
            throw new IOException("The tool content identity must match the source's " + IDENTITY);
        }

        Path staging = Files.createTempDirectory(parent, ".play-pack-export-");
        Path collection = staging.resolve("collection");
        String[] stageArgs = {source.toString(), collection.toString(), args[2]};
        try {
            UnitPackExporter.run(stageArgs, out);
            ClipPackExporter.run(stageArgs, out);
            requireNoRefusals(collection.resolve("clips-export-report.json"));
            ModelPackExporter.run(stageArgs, out);
            requireNoRefusals(collection.resolve("models-export-report.json"));
            ResourcePackExporter.run(stageArgs, out);
            Files.write(collection.resolve(IDENTITY), descriptor);
            Files.move(collection, output);
        } catch (IOException | RuntimeException | Error failure) {
            try (var files = Files.walk(staging)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        Files.delete(staging);
        out.println("Published play pack collection: " + output);
        return 0;
    }

    private static void requireNoRefusals(Path report) throws IOException {
        var refused = JsonParser.parseString(Files.readString(report)).getAsJsonObject().getAsJsonObject("refused");
        if (!refused.isEmpty()) {
            var first = refused.entrySet().iterator().next();
            throw new IOException(report.getFileName() + " recorded " + refused.size() + " refused assets; first: "
                    + first.getKey() + " (" + first.getValue().getAsString() + ")");
        }
    }
}
