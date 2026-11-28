package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The effect binaries the imported content declares: the {@code source} names its effect
 * manifest lists. An original effects folder can hold further files that nothing references by
 * id (dated variants beside the numbered effects); they are not part of the effect domain.
 */
public final class DeclaredEffectSources {
    private DeclaredEffectSources() {}

    /** The imported content's effects folder under {@code projectRoot}. */
    public static Path folder(Path projectRoot) {
        return projectRoot.resolve("content/original/assets/" + ContentIdentity.namespace() + "/"
                + ContentIdentity.root() + "/fxrs");
    }

    /** File names (for example {@code NNNN.zfx}) of every effect the manifest declares. */
    public static Set<String> names(Path projectRoot) throws IOException {
        var manifest = com.google.gson.JsonParser.parseString(Files.readString(projectRoot.resolve(
                "content/original/assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root()
                        + "/effects/manifest.json"))).getAsJsonObject();
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (var asset : manifest.getAsJsonArray("assets")) {
            String source = asset.getAsJsonObject().get("source").getAsString();
            names.add(source.substring(source.lastIndexOf('/') + 1));
        }
        return names;
    }

    /** The declared effect files present in the folder, sorted by name. */
    public static List<Path> files(Path projectRoot) throws IOException {
        var declared = names(projectRoot);
        try (var stream = Files.list(folder(projectRoot))) {
            return stream.filter(path -> Files.isRegularFile(path)
                            && declared.contains(path.getFileName().toString()))
                    .sorted().toList();
        }
    }
}
