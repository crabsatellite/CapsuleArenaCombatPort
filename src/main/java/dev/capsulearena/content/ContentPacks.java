package dev.capsulearena.content;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.combatcontent.protocol.*;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.*;

/** Units, engine tables and media from protocol pack folders. Roots are selected by {@link #PROPERTY},
 * the installed game's {@link #ROOT_LIST}, or its {@link #DEFAULT_FOLDER}, in that order.
 * Unit documents, table fragments and media indexes are read
 * at load; media members are read, hash-checked and decoded only when the engine asks for them.
 * When configured, the inputs the packs cover come only from the packs; nothing falls back to the
 * original files. */
public final class ContentPacks {
    public static final String PROPERTY = "capsulearena.content.packs";
    /** The unit profile this engine reads: the keys of its unit definition JSON. */
    public static final String UNIT_PROFILE = "capsulearena:sd-unit/1";
    /** Engine media names a pack provides, mapped to its member documents. */
    public static final String MEDIA_INDEX_PROFILE = "capsulearena:media-index/1";
    public static final String CLIP_LAYOUT_PROFILE = "capsulearena:ani-layout/1";
    /** A clip outside the protocol's interval domain, carried as its exact source bytes. */
    public static final String CLIP_SOURCE_PROFILE = "capsulearena:ani-source/1";
    public static final String MODEL_LAYOUT_PROFILE = "capsulearena:mod-layout/1";
    public static final String OBS_BINDING_PROFILE = "capsulearena:obs-binding/1";
    // Identity discovery uses this class to locate the pack roots. Delay identity-dependent
    // paths until a pack member actually needs them.
    private static String engineRoot() { return "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root() + "/"; }
    private static String clipsPrefix() { return ContentIdentity.root() + "/animations/"; }
    private static List<String> modelPrefixes() {
        String root = ContentIdentity.root();
        return List.of(root + "/models/", root + "/obs-carriers/");
    }
    private static final Gson COMPACT = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

    /** A pack folder whose validated manifest and input are made when one of its members is first read: from
     * the manifest the saved startup results hold, or the input a full load already read. */
    static final class Pack {
        private final Path folder;
        private final byte[] saved;
        private volatile PackInput input;
        private volatile Map<String, PackManifest.Entry> entries;
        private volatile Map<String, String> digests;
        Pack(Path folder, byte[] saved) { this.folder = folder; this.saved = saved; }
        Pack(Path folder, PackInput input) { this.folder = folder; this.saved = null; this.input = input; this.entries = entriesById(input); }
        String name() { return folder.getFileName().toString(); }
        PackInput input() throws IOException {
            if (entries == null) synchronized (this) {
                if (entries == null) {
                    try { input = PackInput.directory(folder, ContentCache.manifest(saved)); }
                    catch (RuntimeException error) { throw new IOException("content pack refused: " + folder, error); }
                    entries = entriesById(input);
                }
            }
            return input;
        }
        /** A member's declared digest: from the pack's rebuilt manifest once there is one, otherwise read from
         * the saved manifest without rebuilding it. */
        String sha256(String id) throws IOException {
            var built = entries;
            if (built != null) {
                var entry = built.get(id);
                if (entry == null) throw new IOException("media member absent: " + id + " in " + folder);
                return entry.sha256();
            }
            var known = digests;
            if (known == null) {
                try { digests = known = ContentCache.manifestDigests(saved); }
                catch (RuntimeException error) { throw new IOException("content pack refused: " + folder, error); }
            }
            String digest = known.get(id);
            if (digest == null) throw new IOException("media member absent: " + id + " in " + folder);
            return digest;
        }
        PackManifest.Entry entry(String id, String kind) throws IOException {
            input();
            var entry = entries.get(id);
            if (entry == null || !entry.kind().equals(kind)) throw new IOException("media member absent or of another kind: " + id + " in " + folder);
            return entry;
        }
    }
    /** One member of a pack, read and hash-checked on demand; its declared digest names the results saved from it. */
    record Member(Pack pack, String id, String kind) {
        PackManifest.Entry entry() throws IOException { return pack.entry(id, kind); }
        byte[] read() throws IOException { return pack.input().read(entry()); }
        String sha256() throws IOException { return pack.sha256(id); }
    }
    record Clip(Member curves, Member rig, Member layout, Member source) { }
    record Model(Member rig, Member mesh, Member layout, Member program, Member obs, String sourceSha256) { }
    /** An engine model materialised from a pack: geometry, OBS presentation and the original's digest. */
    public record MaterializedModel(dev.capsulearena.format.ZoaModFile geometry,
                                    dev.capsulearena.animation.obs.ObsDataStore obs, String sourceSha256) { }

    /** Loaded content: unit definitions by numeric id, merged tables by engine table name, and
     * clips by engine media name. */
    public record Loaded(Map<String, byte[]> units, Map<String, byte[]> tables, Map<String, Clip> clips,
                         Map<String, Model> models, List<Path> resources, int packs, String manifestFingerprint) {
        public boolean providesClips() { return !clips.isEmpty(); }
        public boolean providesModels() { return !models.isEmpty(); }
    }

    private static volatile Loaded loaded;
    private static volatile boolean resolved;
    private static final Map<String, byte[]> CLIP_CACHE = new LinkedHashMap<>(256, .75f, true);

    static synchronized void resetForTests() {
        loaded = null;
        resolved = false;
        defaultRoot = null;
        synchronized (CLIP_CACHE) {
            CLIP_CACHE.clear();
        }
        synchronized (MODEL_CACHE) {
            MODEL_CACHE.clear();
            modelCacheContent = null;
        }
        BuiltinDefaultPacks.resetForTests();
    }
    private static Loaded clipCacheContent;
    /** Materialised models of one loaded content, shared by every reader: a spawn asks for the same model
     * from several readers in a row. Engine models are immutable (final fields, no writer of their arrays). */
    private static final Map<String, MaterializedModel> MODEL_CACHE = new LinkedHashMap<>(128, .75f, true);
    private static Loaded modelCacheContent;
    private ContentPacks() { }

    /** The pack root the game folder provides when {@link #PROPERTY} is unset. */
    public static final String DEFAULT_FOLDER = "capsulearena/packs";
    public static final String ROOT_LIST = "capsulearena/content-roots.txt";
    private static volatile String defaultRoot;

    /** The selected pack root list in load order, or blank when content packs are absent. */
    public static String configuration() {
        String property = System.getProperty(PROPERTY, "");
        return property.isBlank() ? defaultRoot() : property;
    }

    public static List<Path> effectiveRoots() {
        String configured = configuration();
        List<Path> userRoots = configured.isBlank() ? List.of() : roots(configured);
        BuiltinDefaultPacks.Resolution builtin = BuiltinDefaultPacks.resolve(userRoots);
        if (builtin.extraRoots().isEmpty()) return userRoots;
        var combined = new ArrayList<Path>();
        if (builtin.prependExtraRoots()) {
            combined.addAll(builtin.extraRoots());
            combined.addAll(userRoots);
        } else {
            combined.addAll(userRoots);
            combined.addAll(builtin.extraRoots());
        }
        return List.copyOf(combined);
    }

    private static String defaultRoot() {
        String found = defaultRoot;
        if (found == null) {
            Path gameDirectory;
            try {
                gameDirectory = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get();
            } catch (RuntimeException | LinkageError outsideGame) {
                gameDirectory = null;
            }
            found = gameDirectory == null ? "" : localRootConfiguration(gameDirectory);
            defaultRoot = found;
        }
        return found;
    }

    static String localRootConfiguration(Path gameDirectory) {
        Path selection = gameDirectory.resolve(ROOT_LIST);
        List<String> lines;
        try {
            lines = Files.readAllLines(selection, StandardCharsets.UTF_8);
        } catch (NoSuchFileException absent) {
            Path standard = gameDirectory.resolve(DEFAULT_FOLDER);
            return Files.isDirectory(standard) ? standard.toString() : "";
        } catch (IOException error) {
            throw new IllegalStateException("content root list unreadable: " + selection, error);
        }
        var selected = new ArrayList<String>();
        for (String line : lines) {
            String location = line.strip();
            if (location.isEmpty()) continue;
            if (location.indexOf(File.pathSeparatorChar) >= 0) {
                throw new IllegalStateException("content root list requires one directory per line: " + selection);
            }
            selected.add(gameDirectory.resolve(location).normalize().toAbsolutePath().toString());
        }
        if (selected.isEmpty()) throw new IllegalStateException("content root list is empty: " + selection);
        return String.join(File.pathSeparator, selected);
    }

    /** Whether a pack folder is configured, without loading it. */
    public static boolean configured() { return !effectiveRoots().isEmpty(); }

    /** Resource-pack folders (a {@code pack.mcmeta}) in the configured roots: the original content the
     * protocol packs do not cover, in Minecraft's resource layout. Empty when nothing is configured. */
    public static List<Path> resourceFolders() {
        if (!configured()) return List.of();
        var folders = new ArrayList<Path>();
        for (Path root : effectiveRoots()) {
            try (var list = Files.list(root)) {
                list.filter(path -> Files.isRegularFile(path.resolve("pack.mcmeta"), java.nio.file.LinkOption.NOFOLLOW_LINKS)).sorted().forEach(folders::add);
            } catch (IOException error) {
                throw new IllegalStateException("content pack folder unreadable: " + root, error);
            }
        }
        return List.copyOf(folders);
    }

    /** The loaded packs, or {@code null} when no pack folder is configured. */
    public static Loaded get() {
        if (!resolved) {
            synchronized (ContentPacks.class) {
                if (!resolved) {
                    List<Path> activeRoots = effectiveRoots();
                    loaded = activeRoots.isEmpty() ? null : load(activeRoots);
                    resolved = true;
                }
            }
        }
        return loaded;
    }

    static List<Path> roots(String configured) {
        var roots = new ArrayList<Path>();
        for (String part : configured.split(java.io.File.pathSeparator)) {
            if (part.isBlank()) continue;
            try { roots.add(Path.of(part).toRealPath()); }
            catch (IOException error) { throw new IllegalStateException("content pack folder unavailable: " + part, error); }
        }
        if (roots.isEmpty()) throw new IllegalStateException("content pack folder required");
        return roots;
    }

    /** Where read results are saved: {@link #CACHE_PROPERTY}, else the game folder's
     * {@code capsulearena/content-cache}; outside a game nothing is saved. */
    public static final String CACHE_PROPERTY = "capsulearena.content.cache";
    private static volatile Path cache;
    private static volatile boolean cacheResolved;

    static Path cacheDirectory() {
        if (!cacheResolved) {
            String configured = System.getProperty(CACHE_PROPERTY, "");
            Path resolved = null;
            if (!configured.isBlank()) resolved = Path.of(configured);
            else try {
                var game = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get();
                if (game != null) resolved = game.resolve("capsulearena/content-cache");
            } catch (RuntimeException | LinkageError outsideGame) { resolved = null; }
            cache = resolved; cacheResolved = true;
        }
        return cache;
    }

    static Loaded load(List<Path> roots) { return load(roots, cacheDirectory()); }

    /** Lists the pack folders. When every manifest's bytes are unchanged, the saved startup
     * results give the manifests, media rows, unit definitions and merged tables; otherwise everything is read
     * from the packs and saved. Members are hash-checked against the manifests whenever they are read. */
    static Loaded load(List<Path> roots, Path cacheDirectory) {
        var folders = new ArrayList<Path>(); var key = ContentCache.sha256();
        for (Path root : roots) {
            var rootFolders = new ArrayList<Path>();
            try (var list = Files.list(root)) {
                list.filter(path -> Files.isRegularFile(path.resolve("pack.json"), java.nio.file.LinkOption.NOFOLLOW_LINKS)).forEach(rootFolders::add);
            } catch (IOException error) {
                throw new IllegalStateException("content pack folder unreadable: " + root, error);
            }
            rootFolders.sort(Comparator.comparing(path -> path.getFileName().toString()));
            folders.addAll(rootFolders);
        }
        var manifests = parallel(folders, i -> PackInput.readDirectoryManifest(folders.get(i)));
        var manifestDigests = new ArrayList<byte[]>(manifests.size());
        for (int i = 0; i < folders.size(); i++) {
            var digest = ContentCache.sha256().digest(manifests.get(i));
            manifestDigests.add(digest);
            key.update(folders.get(i).toString().getBytes(StandardCharsets.UTF_8));
            key.update((byte) 0);
            key.update(digest);
        }
        // Installation paths and discovery order affect the local cache key but
        // do not change the manifests the player and server are comparing.
        var fingerprint = ContentCache.sha256();
        fingerprint.update("capsulearena:pack-manifests/1\0".getBytes(StandardCharsets.UTF_8));
        manifestDigests.sort(Arrays::compareUnsigned);
        manifestDigests.forEach(fingerprint::update);
        String manifestFingerprint = HexFormat.of().formatHex(fingerprint.digest());
        String startupKey = HexFormat.of().formatHex(key.digest());
        var saved = ContentCache.readStartup(cacheDirectory, startupKey);
        var packs = new ArrayList<Pack>(folders.size());
        Map<String, byte[]> units, tables; List<ContentCache.Media> media; boolean checked;
        if (saved != null && saved.manifests().size() == folders.size()) {
            for (int i = 0; i < folders.size(); i++) packs.add(new Pack(folders.get(i), saved.manifests().get(i)));
            units = saved.units(); tables = saved.tables(); media = saved.media(); checked = false;
        } else {
            // Decode the same bytes that named the cache, even if an installer
            // replaced pack.json between discovery and materialization.
            var inputs = parallel(folders, i -> PackInput.directory(folders.get(i), PackManifest.decode(manifests.get(i))));
            for (int i = 0; i < folders.size(); i++) packs.add(new Pack(folders.get(i), inputs.get(i)));
            checked = true;
            // Packs decode independently and in parallel; their results join in pack order, so the outcome
            // (and every duplicate check) is the same as reading them one by one.
            var read = parallel(folders, i -> {
                var packUnits = new ArrayList<Map.Entry<String, byte[]>>(); var packUnitIds = new ArrayList<String>();
                var packFragments = new ArrayList<TableFragmentDocument>(); var packMedia = new ArrayList<ContentCache.Media>();
                readUnitsAndTables(inputs.get(i), packUnits, packUnitIds, packFragments); readMediaIndexes(inputs.get(i), i, packMedia);
                return new PackRead(packUnits, packUnitIds, packFragments, packMedia);
            });
            units = new TreeMap<>(); var unitIds = new HashSet<String>(); var fragments = new ArrayList<TableFragmentDocument>();
            media = new ArrayList<>();
            for (int i = 0; i < read.size(); i++) {
                var pack = read.get(i);
                for (String id : pack.unitIds()) if (!unitIds.add(id)) throw new IllegalStateException("content pack refused: " + folders.get(i), new IOException("duplicate unit: " + id));
                for (var unit : pack.units()) if (units.put(unit.getKey(), unit.getValue()) != null)
                    throw new IllegalStateException("content pack refused: " + folders.get(i), new IOException("duplicate unit numeric id: " + unit.getKey()));
                fragments.addAll(pack.fragments()); media.addAll(pack.media());
            }
            tables = new TreeMap<>();
            for (var merged : TableFragmentDocument.merge(fragments).entrySet())
                tables.put(merged.getKey(), COMPACT.toJson(merged.getValue()).getBytes(StandardCharsets.UTF_8));
            ContentCache.writeStartup(cacheDirectory, startupKey,
                    new ContentCache.Startup(inputs.stream().map(input -> ContentCache.manifestBytes(input.manifest())).toList(), media, units, tables));
        }
        var formFamilies = dev.combatcontent.protocol.UnitFormRoutes.decode(
                tables.get(dev.combatcontent.protocol.UnitFormRoutes.TABLE));
        for (var family : formFamilies.values()) {
            if (!units.keySet().containsAll(family.members()))
                throw new IllegalStateException("unit form route references unpackaged forms for " + family.root());
        }
        var clips = new HashMap<String, Clip>();
        var models = new HashMap<String, Model>();
        for (var row : media) {
            try { addMedia(packs.get(row.pack()), row, checked, clips, models); }
            catch (IOException | RuntimeException error) { throw new IllegalStateException("content pack refused: " + folders.get(row.pack()), error); }
        }
        int packCount = packs.size();
        var resources = new ArrayList<Path>();
        for (Path root : roots)
            try (var list = Files.list(root)) {
                list.filter(path -> Files.isRegularFile(path.resolve("pack.mcmeta"), java.nio.file.LinkOption.NOFOLLOW_LINKS)).sorted().forEach(resources::add);
            } catch (IOException error) {
                throw new IllegalStateException("content pack folder unreadable: " + root, error);
            }
        return new Loaded(Collections.unmodifiableMap(units), Collections.unmodifiableMap(tables), Collections.unmodifiableMap(clips),
                Collections.unmodifiableMap(models), List.copyOf(resources), packCount, manifestFingerprint);
    }

    private record PackRead(List<Map.Entry<String, byte[]>> units, List<String> unitIds, List<TableFragmentDocument> fragments,
                            List<ContentCache.Media> media) { }
    @FunctionalInterface private interface PackStep<T> { T apply(int index) throws IOException; }

    /** One step per pack folder on the common pool; results in folder order; a failure names its folder. */
    private static <T> List<T> parallel(List<Path> folders, PackStep<T> step) {
        return java.util.stream.IntStream.range(0, folders.size()).parallel().mapToObj(i -> {
            try { return step.apply(i); }
            catch (IOException | RuntimeException error) { throw new IllegalStateException("content pack refused: " + folders.get(i), error); }
        }).toList();
    }

    private static void readUnitsAndTables(PackInput input, List<Map.Entry<String, byte[]>> units, List<String> unitIds,
                                           List<TableFragmentDocument> fragments) throws IOException {
        for (var entry : input.manifest().entries()) {
            switch (entry.kind()) {
                case "unit" -> {
                    var unit = UnitDocument.decode(input.read(entry));
                    if (!unit.id().equals(entry.id())) throw new IOException("manifest/member identity differs: " + entry.path());
                    if (!unit.profile().equals(UNIT_PROFILE)) throw new IOException("unit profile not supported: " + unit.id() + " " + unit.profile());
                    if (unit.numericId() == null) throw new IOException("unit needs a numeric id in this engine: " + unit.id());
                    unitIds.add(unit.id().value());
                    units.add(Map.entry(Integer.toString(unit.numericId()), COMPACT.toJson(unit.definition()).getBytes(StandardCharsets.UTF_8)));
                }
                case "table_fragment" -> {
                    var fragment = TableFragmentDocument.decode(input.read(entry));
                    if (!fragment.id().equals(entry.id())) throw new IOException("manifest/member identity differs: " + entry.path());
                    fragments.add(fragment);
                }
                default -> { }
            }
        }
    }

    /** Only the media indexes are read here; the members they name are read when that media is first used. */
    private static void readMediaIndexes(PackInput input, int pack, List<ContentCache.Media> media) throws IOException {
        for (var entry : input.manifest().entries()) {
            if (!entry.kind().equals("media_index")) continue;
            var data = HostDataDocument.decode(input.read(entry));
            if (!data.id().equals(entry.id())) throw new IOException("manifest/member identity differs: " + entry.path());
            if (!data.profile().equals(MEDIA_INDEX_PROFILE)) throw new IOException("media index profile: " + entry.path());
            for (var item : data.data().entrySet()) {
                String name = item.getKey();
                JsonObject row = item.getValue().getAsJsonObject();
                String folder = modelPrefixes().stream().filter(name::startsWith).findFirst().orElse(null);
                if (folder != null && name.endsWith(".mod") && !name.substring(folder.length()).contains("/")) {
                    if (!row.keySet().equals(Set.of("rig", "mesh", "layout", "program", "obs", "sourceSha256"))) throw new IOException("model media row fields: " + name);
                    String digest = row.get("sourceSha256").getAsString();
                    if (!digest.matches("[0-9a-f]{64}")) throw new IOException("model source digest: " + name);
                    media.add(new ContentCache.Media(name, pack, ContentCache.MODEL, List.of(row.get("rig").getAsString(), row.get("mesh").getAsString(),
                            row.get("layout").getAsString(), row.get("program").getAsString(), row.get("obs").getAsString()), digest));
                    continue;
                }
                if (!name.startsWith(clipsPrefix()) || !name.endsWith(".ani") || name.substring(clipsPrefix().length()).contains("/"))
                    throw new IOException("media name not supported: " + name);
                if (row.keySet().equals(Set.of("source"))) media.add(new ContentCache.Media(name, pack, ContentCache.SOURCE, List.of(row.get("source").getAsString()), ""));
                else if (row.keySet().equals(Set.of("clip", "rig", "layout")))
                    media.add(new ContentCache.Media(name, pack, ContentCache.CLIP, List.of(row.get("clip").getAsString(), row.get("rig").getAsString(), row.get("layout").getAsString()), ""));
                else throw new IOException("clip media row fields: " + name);
            }
        }
    }

    private static Map<String, PackManifest.Entry> entriesById(PackInput input) {
        var members = new HashMap<String, PackManifest.Entry>();
        for (var entry : input.manifest().entries()) members.put(entry.id().value(), entry);
        return members;
    }

    /** Media rows become lazily read members; a full load also checks each member exists with its kind now. */
    private static void addMedia(Pack pack, ContentCache.Media row, boolean check, Map<String, Clip> clips, Map<String, Model> models) throws IOException {
        var ids = row.members();
        switch (row.kind()) {
            case ContentCache.MODEL -> {
                var model = new Model(member(pack, ids.get(0), "model_rig", check), member(pack, ids.get(1), "mesh_data", check),
                        member(pack, ids.get(2), "host_data", check), member(pack, ids.get(3), "presentation_program", check),
                        member(pack, ids.get(4), "host_data", check), row.digest());
                if (models.put(row.name(), model) != null) throw new IOException("duplicate engine media: " + row.name());
            }
            case ContentCache.SOURCE -> {
                if (clips.put(row.name(), new Clip(null, null, null, member(pack, ids.get(0), "host_data", check))) != null)
                    throw new IOException("duplicate engine media: " + row.name());
            }
            case ContentCache.CLIP -> {
                var clip = new Clip(member(pack, ids.get(0), "animation", check), member(pack, ids.get(1), "animation_rig", check),
                        member(pack, ids.get(2), "host_data", check), null);
                if (clips.put(row.name(), clip) != null) throw new IOException("duplicate engine media: " + row.name());
            }
            default -> throw new IOException("media row kind: " + row.name());
        }
    }

    private static Member member(Pack pack, String id, String kind, boolean check) throws IOException {
        var member = new Member(pack, id, kind);
        if (check) member.entry();
        return member;
    }

    /** Whether {@code path} (a portable private-namespace path) is an input the packs provide. */
    static boolean served(Loaded content, String path) {
        if (!path.startsWith(engineRoot())) return false;
        String rest = path.substring(engineRoot().length());
        if (rest.startsWith("animations/")) return content.providesClips() && rest.endsWith(".ani") && rest.indexOf('/', "animations/".length()) < 0;
        // Models come from packs as materialised objects (ModelInputs); raw model bytes are not served.
        if (rest.startsWith("models/") || rest.startsWith("obs-carriers/")) return content.providesModels() && rest.endsWith(".mod");
        if (!rest.endsWith(".json")) return false;
        return !rest.contains("/") || rest.matches("runtime/[^/]+") || rest.matches("units/[^/]+");
    }

    /** Sound event ids the packs' resource folders declare in {@code assets/<namespace>/sounds.json}, sorted;
     * empty when no packs are configured. A pack adds a sound by declaring it there beside its file. */
    public static List<String> soundIds() {
        var content = get();
        if (content == null) return List.of();
        var ids = new TreeSet<String>();
        for (Path folder : content.resources()) {
            Path file = folder.resolve(("assets/"+ContentIdentity.namespace()+"/sounds.json"));
            if (!Files.isRegularFile(file)) continue;
            try { ids.addAll(com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonObject().keySet()); }
            catch (IOException | RuntimeException error) { throw new IllegalStateException("content pack sounds unreadable: " + file, error); }
        }
        return List.copyOf(ids);
    }

    /** A private-namespace path from the packs' resource folders, or {@code null} when none has it;
     * two folders providing the same path are refused. */
    static java.io.InputStream resource(Loaded content, String path) throws IOException {
        java.io.InputStream found = null;
        for (Path folder : content.resources()) {
            var stream = OriginalContentRoot.open(folder, path);
            if (stream == null) continue;
            if (found != null) { stream.close(); found.close(); throw new IOException("resource provided by two content folders: " + path); }
            found = stream;
        }
        return found;
    }

    /** Pack bytes for a served path, or {@code null} when the packs do not provide it. */
    static byte[] bytes(Loaded content, String path) throws IOException {
        String rest = path.substring(engineRoot().length());
        if (rest.startsWith("animations/")) return clip(content, (ContentIdentity.root()+"/") + rest);
        if (rest.startsWith("models/") || rest.startsWith("obs-carriers/")) return null;
        if (rest.startsWith("units/")) return content.units().get(rest.substring("units/".length(), rest.length() - ".json".length()));
        return content.tables().get(rest);
    }

    /** The engine clip bytes for an engine media name ({@code <root>/animations/<name>.ani}), projected
     * from the pack's documents, or {@code null} when no pack provides it. */
    public static byte[] clip(Loaded content, String name) throws IOException {
        synchronized (CLIP_CACHE) {
            if (clipCacheContent != content) {
                CLIP_CACHE.clear();
                clipCacheContent = content;
            }
            var cached = CLIP_CACHE.get(name);
            if (cached != null) return cached.clone();
        }
        var clip = content.clips().get(name);
        if (clip == null) return null;
        byte[] bytes;
        if (clip.source() != null) {
            var source = HostDataDocument.decode(clip.source().read());
            if (!source.profile().equals(CLIP_SOURCE_PROFILE)) throw new IOException("clip source profile: " + name);
            var data = source.data();
            bytes = Base64.getDecoder().decode(data.get("bytes").getAsString());
            if (!FolderPack.sha256(bytes).equals(data.get("sha256").getAsString())) throw new IOException("clip source digest differs: " + name);
        } else {
            bytes = savedClip(clip, name);
        }
        synchronized (CLIP_CACHE) {
            if (clipCacheContent == content) {
                CLIP_CACHE.put(name, bytes.clone());
                while (CLIP_CACHE.size() > 256) CLIP_CACHE.remove(CLIP_CACHE.keySet().iterator().next());
            }
        }
        return bytes;
    }

    /** A clip's projection: from its pack's saved store when the background warm-up has written it, otherwise
     * projected now. The store key is the digest of the members it came from. */
    private static byte[] savedClip(Clip clip, String name) throws IOException {
        byte[] saved = ContentCache.readStored(cacheDirectory(), clip.curves().pack().name(), clipKey(clip, name));
        return saved != null ? saved : projectClip(clip, name);
    }
    private static String clipKey(Clip clip, String name) throws IOException {
        return HexFormat.of().formatHex(ContentCache.sha256().digest((clip.curves().sha256() + "\n" + clip.rig().sha256()
                + "\n" + clip.layout().sha256() + "\n" + name).getBytes(StandardCharsets.UTF_8)));
    }
    private static byte[] projectClip(Clip clip, String name) throws IOException {
        var curves = AnimationDocument.decode(clip.curves().read());
        var rig = AnimationRigDocument.decode(clip.rig().read());
        var layout = HostDataDocument.decode(clip.layout().read());
        if (!layout.profile().equals(CLIP_LAYOUT_PROFILE)) throw new IOException("clip layout profile: " + name);
        String filename = name.substring(name.lastIndexOf('/') + 1);
        return dev.capsulearena.format.SourceAniRigProjection.materializeLayout(rig, curves,
                layout.data(), filename).sourceProjection();
    }

    /** A model's geometry bytes (the original's geometry section): saved on its first use, named by the digests
     * of the members it came from. The engine model is parsed from them, as the original files are. */
    private static byte[] savedGeometry(Model model, String filename) throws IOException {
        String key = HexFormat.of().formatHex(ContentCache.sha256().digest((model.rig().sha256() + "\n" + model.mesh().sha256()
                + "\n" + model.layout().sha256() + "\n" + filename).getBytes(StandardCharsets.UTF_8)));
        byte[] saved = ContentCache.readSaved(cacheDirectory(), "models", key, ".mod");
        if (saved != null) return saved;
        var rig = ModelRigDocument.decode(model.rig().read());
        var mesh = MeshDataDocument.decode(model.mesh().read());
        var layout = HostDataDocument.decode(model.layout().read());
        if (!layout.profile().equals(MODEL_LAYOUT_PROFILE)) throw new IOException("model layout profile: " + filename);
        byte[] prefix = dev.capsulearena.format.SourceModelGeometryProjection.materializeLayout(rig, mesh,
                layout.data(), filename).sourcePrefix();
        ContentCache.writeSaved(cacheDirectory(), "models", key, ".mod", prefix);
        return prefix;
    }

    /** A model's OBS presentation: saved on its first use as its consuming-API stream (whose SHA-256 is the
     * identity the binding certifies), named by the digests of the members it came from. */
    private static dev.capsulearena.animation.obs.ObsDataStore savedPresentation(Model model, String name) throws IOException {
        String key = HexFormat.of().formatHex(ContentCache.sha256().digest((model.program().sha256() + "\n"
                + model.obs().sha256() + "\nobs-api-stream/1").getBytes(StandardCharsets.UTF_8)));
        byte[] saved = ContentCache.readSaved(cacheDirectory(), "presentations", key, ".obsapi");
        if (saved != null) return dev.capsulearena.animation.obs.SourceObsApiIdentity.restore(saved);
        var program = PresentationProgramDocument.decode(model.program().read());
        var obs = HostDataDocument.decode(model.obs().read());
        if (!obs.profile().equals(OBS_BINDING_PROFILE)) throw new IOException("model binding profiles: " + name);
        var presentation = dev.capsulearena.animation.obs.SourcePresentationProjection.materializeBinding(program,
                obs.data());
        try { ContentCache.writeSaved(cacheDirectory(), "presentations", key, ".obsapi", dev.capsulearena.animation.obs.SourceObsApiIdentity.bytes(presentation)); }
        catch (Exception error) { throw new IOException("presentation not saved: " + name, error); }
        return presentation;
    }

    private static volatile boolean warming;

    /** Saves, in the background, every model geometry, presentation and clip not saved yet, so a unit's first spawn reads saved
     * results like later ones. One low-priority daemon thread per process; nothing when the packs give no media,
     * when nothing can be saved, or in test runs (their timing must not share the processor with it). */
    public static void warmInBackground() {
        var content = get(); var directory = cacheDirectory();
        if (content == null || directory == null || content.clips().isEmpty() && content.models().isEmpty()) return;
        if ((Boolean.getBoolean("capsulearena.tests.enabled") || Boolean.getBoolean("neoforge.gameTestServer")) && !Boolean.getBoolean("capsulearena.content.warmTests")) return;
        synchronized (ContentPacks.class) { if (warming) return; warming = true; }
        var thread = new Thread(() -> warm(content, directory), "capsulearena-content-warmup");
        thread.setDaemon(true); thread.setPriority(Thread.MIN_PRIORITY); thread.start();
    }

    /** Saves every model geometry and presentation and every pack's clip store not saved yet, on the calling thread. */
    static void warm(Loaded content, Path directory) {
        long started = System.nanoTime(); int models = 0, clips = 0;
        for (var entry : new TreeMap<>(content.models()).entrySet()) {
            try { savedGeometry(entry.getValue(), entry.getKey().substring(entry.getKey().lastIndexOf('/') + 1)); savedPresentation(entry.getValue(), entry.getKey()); models++; }
            catch (IOException | RuntimeException error) { org.slf4j.LoggerFactory.getLogger(ContentPacks.class).warn("Model not saved: {}", entry.getKey(), error); }
        }
        // Clips are saved a pack at a time, into that pack's store.
        var byPack = new TreeMap<String, TreeMap<String, Clip>>();
        for (var entry : content.clips().entrySet())
            if (entry.getValue().source() == null) byPack.computeIfAbsent(entry.getValue().curves().pack().name(), p -> new TreeMap<>()).put(entry.getKey(), entry.getValue());
        for (var pack : byPack.entrySet()) {
            try {
                var keys = new LinkedHashMap<String, String>();
                for (var clip : pack.getValue().entrySet()) keys.put(clip.getKey(), clipKey(clip.getValue(), clip.getKey()));
                if (ContentCache.stored(directory, pack.getKey(), keys.values())) continue;
                var projected = new LinkedHashMap<String, byte[]>();
                for (var clip : pack.getValue().entrySet()) projected.put(keys.get(clip.getKey()), projectClip(clip.getValue(), clip.getKey()));
                ContentCache.writeStore(directory, pack.getKey(), projected);
                clips += projected.size();
            } catch (IOException | RuntimeException error) { org.slf4j.LoggerFactory.getLogger(ContentPacks.class).warn("Clip store not saved: {}", pack.getKey(), error); }
        }
        org.slf4j.LoggerFactory.getLogger(ContentPacks.class).info("Content results saved: {} models, {} clips in {} s",
                models, clips, (System.nanoTime() - started) / 1_000_000_000L);
    }

    /** The engine model for an engine media name ({@code <root>/models/<name>.mod}): its geometry parsed from the
     * saved (or first rebuilt) geometry bytes, its presentation from the saved (or first materialised) API stream; {@code null}
     * when no pack provides it. */
    public static MaterializedModel model(Loaded content, String name, String filename) throws IOException {
        String key = name + '\n' + filename;
        synchronized (MODEL_CACHE) {
            if (modelCacheContent != content) { MODEL_CACHE.clear(); modelCacheContent = content; }
            var cached = MODEL_CACHE.get(key);
            if (cached != null) return cached;
        }
        var model = content.models().get(name);
        if (model == null) return null;
        var presentation = savedPresentation(model, name);
        var geometry = dev.capsulearena.format.ZoaModParser.parse(savedGeometry(model, filename), filename);
        var materialized = new MaterializedModel(geometry, presentation, model.sourceSha256());
        synchronized (MODEL_CACHE) {
            if (modelCacheContent == content) {
                MODEL_CACHE.put(key, materialized);
                while (MODEL_CACHE.size() > 96) MODEL_CACHE.remove(MODEL_CACHE.keySet().iterator().next());
            }
        }
        return materialized;
    }
}
