package dev.capsulearena.tools.convert;

import com.google.gson.Gson;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.HostDataDocument;
import dev.combatcontent.protocol.PackInput;
import dev.combatcontent.protocol.PackManifest;
import dev.combatcontent.protocol.TableFragmentDocument;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Read-only release check of the protocol members and shared resource packs. */
final class CheckInstalledPacks {
    private static final String MANIFEST = "pack.json";
    private static final String RESOURCE_METADATA = "pack.mcmeta";
    private static final String IDENTITY = "content-identity.json";

    private record Inventory(List<String> manifests, List<ResourcePack> resources,
                             List<String> identities, long members) { }

    private record ResourcePack(String name, Map<String, String> files) { }

    private record Receipt(boolean passed, int protocolPacks, long protocolMembersPerSide,
                           int sharedResourceFilesPerSide, String bundleSha256) { }

    private CheckInstalledPacks() { }

    static int run(String[] args, PrintStream output) throws IOException {
        if (args.length < 1 || args.length > 2 || args[0].isBlank() || (args.length == 2 && args[1].isBlank())) {
            throw new IllegalArgumentException("--verify-play-packs <pack-roots> [<matching-pack-roots>]");
        }
        Inventory server = inventory(args[0]);
        if (args.length == 2) compare(server, inventory(args[1]));
        int resourceFiles = server.resources().stream().mapToInt(pack -> pack.files().size()).sum();
        var gson = new Gson();
        String digest = FolderPack.sha256(gson.toJson(server).getBytes(StandardCharsets.UTF_8));
        output.println(gson.toJson(new Receipt(true, server.manifests().size(), server.members(), resourceFiles, digest)));
        return 0;
    }

    private static void compare(Inventory server, Inventory client) throws IOException {
        if (!server.identities().equals(client.identities())) {
            throw new IOException("Client and server content identity files differ");
        }
        if (!server.manifests().equals(client.manifests())) {
            throw new IOException("Client and server protocol pack manifests differ");
        }
        compareResources(server.resources(), client.resources());
    }

    private static void compareResources(List<ResourcePack> server, List<ResourcePack> client) throws IOException {
        if (server.size() != client.size()) throw new IOException("Client and server shared resource pack counts differ");
        for (int i = 0; i < server.size(); i++) {
            ResourcePack expected = server.get(i);
            ResourcePack actual = client.get(i);
            if (!expected.name().equals(actual.name())) {
                throw new IOException("Client and server shared resource pack order differs at layer " + (i + 1)
                        + ": " + expected.name() + " vs " + actual.name());
            }
            var paths = new TreeSet<>(expected.files().keySet());
            paths.addAll(actual.files().keySet());
            for (String path : paths) {
                if (!Objects.equals(expected.files().get(path), actual.files().get(path))) {
                    throw new IOException("Client and server shared resource differs: " + expected.name() + "/" + path
                            + " (layer " + (i + 1) + ")");
                }
            }
        }
    }

    private static Inventory inventory(String selected) throws IOException {
        var manifests = new ArrayList<String>();
        var resources = new ArrayList<ResourcePack>();
        var resourceIds = new HashSet<String>();
        var engineMedia = new HashSet<String>();
        var identities = new TreeSet<String>();
        var fragments = new ArrayList<TableFragmentDocument>();
        long members = 0;
        for (String part : selected.split(Pattern.quote(File.pathSeparator))) {
            if (part.isBlank()) continue;
            Path root = Path.of(part).toRealPath();
            Path identity = root.resolve(IDENTITY);
            if (Files.exists(identity, LinkOption.NOFOLLOW_LINKS)) {
                requireFile(identity);
                identities.add(hash(identity));
            }
            // Match the runtime's resource discovery order and case-insensitive pack IDs.
            try (var children = Files.list(root)) {
                for (Path folder : children.sorted().toList()) {
                    if (!Files.isDirectory(folder)) continue;
                    Path manifest = folder.resolve(MANIFEST);
                    Path metadata = folder.resolve(RESOURCE_METADATA);
                    boolean protocol = Files.exists(manifest, LinkOption.NOFOLLOW_LINKS);
                    boolean resource = Files.exists(metadata, LinkOption.NOFOLLOW_LINKS);
                    if (!protocol && !resource) continue;
                    Path packRoot = folder.toRealPath();
                    if (!packRoot.startsWith(root)) {
                        throw new IOException("Pack directory escapes the selected collection: " + folder);
                    }
                    if (protocol) {
                        requireFile(manifest);
                        byte[] snapshot = PackInput.readDirectoryManifest(folder);
                        PackInput pack = PackInput.directory(folder, PackManifest.decode(snapshot));
                        for (var entry : pack.manifest().entries()) {
                            try {
                                byte[] payload = pack.read(entry);
                                if (entry.kind().equals("media_index")) {
                                    var media = HostDataDocument.decode(payload);
                                    if (!media.id().equals(entry.id())) {
                                        throw new IOException("media index identity differs: " + entry.path());
                                    }
                                    for (String name : media.data().keySet()) {
                                        if (!engineMedia.add(name)) throw new IOException("duplicate engine media: " + name);
                                    }
                                } else if (entry.kind().equals("table_fragment")) {
                                    var fragment = TableFragmentDocument.decode(payload);
                                    if (!fragment.id().equals(entry.id())) {
                                        throw new IOException("manifest/member identity differs: " + entry.path());
                                    }
                                    fragments.add(fragment);
                                }
                            } catch (IOException | IllegalArgumentException failure) {
                                throw new IOException(folder + ": " + failure.getMessage(), failure);
                            }
                            members++;
                        }
                        manifests.add(FolderPack.sha256(snapshot));
                    }
                    if (resource) {
                        requireFile(metadata);
                        String packId = folder.getFileName().toString().toLowerCase(Locale.ROOT);
                        if (!resourceIds.add(packId)) throw new IOException("Duplicate shared resource pack ID: " + packId);
                        resources.add(readResources(folder, packRoot));
                    }
                }
            }
        }
        if (manifests.isEmpty()) throw new IOException("No protocol packs under " + selected);
        try {
            TableFragmentDocument.merge(fragments);
        } catch (IllegalArgumentException failure) {
            throw new IOException("Protocol tables cannot be combined: " + failure.getMessage(), failure);
        }
        manifests.sort(String::compareTo);
        return new Inventory(List.copyOf(manifests), List.copyOf(resources), List.copyOf(identities), members);
    }

    private static ResourcePack readResources(Path folder, Path packRoot) throws IOException {
        var resources = new TreeMap<String, String>();
        try (var files = Files.walk(folder)) {
            for (Path file : files.toList()) {
                if (!file.toRealPath().startsWith(packRoot)) {
                    throw new IOException("Shared resource escapes its pack: " + file);
                }
                if (Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) continue;
                requireFile(file);
                resources.put(folder.relativize(file).toString().replace('\\', '/'), hash(file));
            }
        }
        return new ResourcePack(folder.getFileName().toString(), resources);
    }

    private static void requireFile(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Pack input is missing, linked, or not a regular file: " + file);
        }
    }

    private static String hash(Path file) throws IOException {
        try (var stream = new DigestInputStream(Files.newInputStream(file), MessageDigest.getInstance("SHA-256"))) {
            stream.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(stream.getMessageDigest().digest());
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }
}
