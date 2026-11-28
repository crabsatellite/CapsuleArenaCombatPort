package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Optional offline tool: explicit event bindings and qualified WAVE inputs become a host resource pack. */
public final class AudioPackImporter {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private record Input(Path path, String sha256, ContentId id, ContentId event) { }
    private AudioPackImporter() { }

    public static int run(String[] args, PrintStream out) throws IOException {
        if (args.length != 2) throw new IllegalArgumentException("--audio-pack <recipe.json> <NEW-output-directory>");
        Path recipe = Path.of(args[0]).toRealPath(), output = Path.of(args[1]).toAbsolutePath().normalize();
        if (Files.size(recipe) > 4 * 1024 * 1024) throw new IOException("audio recipe byte budget");
        byte[] recipeBytes = Files.readAllBytes(recipe);
        var root = JsonParser.parseString(new String(recipeBytes, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        if (!root.keySet().equals(Set.of("schemaVersion", "licenseDeclaration", "inputs")) || root.get("schemaVersion").getAsInt() != 1)
            throw new IllegalArgumentException("unsupported audio recipe schema");
        String declaration = root.get("licenseDeclaration").getAsString();
        if (declaration.isBlank() || declaration.length() > 2048) throw new IllegalArgumentException("explicit rights declaration required");
        var rows = root.getAsJsonArray("inputs");
        if (rows.isEmpty() || rows.size() > 2048) throw new IllegalArgumentException("audio recipe count budget");
        if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(output.toString());
        var inputs = new ArrayList<Input>(); var events = new HashSet<ContentId>(); var ids = new HashSet<ContentId>();
        // Admit the complete request before creating a loadable candidate. Re-read hashes at commit.
        for (var row : rows) {
            var entry = row.getAsJsonObject();
            if (!entry.keySet().equals(Set.of("input", "sha256", "id", "event"))) throw new IllegalArgumentException("unsupported audio input fields");
            var input = new Input(recipe.getParent().resolve(entry.get("input").getAsString()).toRealPath(),
                    entry.get("sha256").getAsString(), new ContentId(entry.get("id").getAsString()), new ContentId(entry.get("event").getAsString()));
            String eventNamespace = input.event.value().split(":", 2)[0];
            if (eventNamespace.equals(".") || eventNamespace.equals("..")) throw new IllegalArgumentException("relative event namespace");
            if (!input.sha256.matches("[0-9a-f]{64}") || !events.add(input.event) || !ids.add(input.id)) throw new IllegalArgumentException("duplicate identity or invalid input hash");
            convert(input); inputs.add(input);
        }
        Files.createDirectory(output);
        var namespaces = new TreeMap<String, JsonObject>(); var report = new JsonArray();
        for (var input : inputs) {
            var result = convert(input); var audio = result.audio(); byte[] encoded = audio.encode();
            String hash = FolderPack.sha256(encoded), name = "external_pcm/pack/" + hash;
            Path asset = output.resolve("assets/combatcontent/sounds/" + name + ".ccau");
            Files.createDirectories(asset.getParent()); Files.write(asset, encoded, StandardOpenOption.CREATE_NEW);
            String event = input.event.value(); int colon = event.indexOf(':');
            var entry = new JsonObject(); entry.addProperty("replace", true); var sounds = new JsonArray();
            var sound = new JsonObject(); sound.addProperty("name", "combatcontent:" + name); sounds.add(sound); entry.add("sounds", sounds);
            namespaces.computeIfAbsent(event.substring(0, colon), ignored -> new JsonObject()).add(event.substring(colon + 1), entry);
            var row = new JsonObject(); row.addProperty("input", input.path.toString()); row.addProperty("inputSha256", input.sha256);
            row.addProperty("id", audio.id().value()); row.addProperty("event", event); row.addProperty("resource", "combatcontent:sounds/" + name + ".ogg");
            row.addProperty("asset", output.relativize(asset).toString().replace('\\', '/')); row.addProperty("sha256", hash);
            row.addProperty("pcmSha256", FolderPack.sha256(audio.pcm())); row.addProperty("sourceBits", result.sourceBits());
            row.addProperty("sampleRate", audio.sampleRate()); row.addProperty("channels", audio.channels()); row.addProperty("frames", audio.frames()); report.add(row);
        }
        for (var namespace : namespaces.entrySet()) {
            Path target = output.resolve("assets/" + namespace.getKey() + "/sounds.json"); Files.createDirectories(target.getParent());
            Files.writeString(target, JSON.toJson(namespace.getValue()) + "\n", StandardOpenOption.CREATE_NEW);
        }
        var receipt = new JsonObject(); receipt.addProperty("schemaVersion", 1); receipt.addProperty("licenseDeclaration", declaration);
        receipt.addProperty("recipeSha256", FolderPack.sha256(recipeBytes)); receipt.add("assets", report);
        receipt.addProperty("originalPlaybackParity", false); receipt.addProperty("samplePolicy", "PCM16 bytes unchanged; PCM8 unsigned-to-signed16 exact expansion; rate/channels/frames unchanged");
        Files.writeString(output.resolve("conversion-report.json"), JSON.toJson(receipt) + "\n", StandardOpenOption.CREATE_NEW);
        var metadata = new JsonObject(); var pack = new JsonObject(); pack.addProperty("pack_format", 34); pack.addProperty("description", "External combat audio inputs"); metadata.add("pack", pack);
        // The final marker makes the completely written candidate discoverable by Minecraft.
        Files.writeString(output.resolve("pack.mcmeta"), JSON.toJson(metadata) + "\n", StandardOpenOption.CREATE_NEW);
        out.println("External PCM resource pack: " + inputs.size() + " inputs; native playback parity=false");
        return 0;
    }

    private static WaveAudioConverter.Result convert(Input input) throws IOException {
        if (!Files.isRegularFile(input.path) || Files.size(input.path) > WaveAudioConverter.MAX_SOURCE_BYTES) throw new IOException("bounded regular WAVE source required");
        byte[] bytes;
        try (var stream = Files.newInputStream(input.path)) { bytes = stream.readNBytes(WaveAudioConverter.MAX_SOURCE_BYTES + 1); }
        if (!FolderPack.sha256(bytes).equals(input.sha256)) throw new IOException("qualified WAVE input hash differs: " + input.path);
        return WaveAudioConverter.convert(input.id, bytes);
    }
}
