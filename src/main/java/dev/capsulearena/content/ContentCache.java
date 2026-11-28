package dev.capsulearena.content;

import dev.combatcontent.protocol.ContentId;
import dev.combatcontent.protocol.PackManifest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.CRC32;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Results of reading the content packs, saved so they are computed once per machine: the startup
 * snapshot (every pack's manifest and media index rows in a compressed header; every unit definition and
 * merged table stored as is, each with its CRC-32, a table read only when first asked for), keyed by the
 * bytes of every pack manifest file, and each clip's engine bytes, keyed by its source members'
 * digests. Everything saved was derived from hash-checked pack members, and members read later are still
 * hash-checked against the saved manifests. A file that does not read back intact is rebuilt. */
final class ContentCache {
    private static final Logger LOGGER = LoggerFactory.getLogger(ContentCache.class);
    private static final int STARTUP_MAGIC = 0x43415053, STARTUP_VERSION = 4;
    private ContentCache() { }

    /** One media name a pack serves: its kind ({@link #MODEL}, {@link #CLIP}, {@link #SOURCE}), the members by
     * id, and for models the original's digest. */
    record Media(String name, int pack, int kind, List<String> members, String digest) { }
    static final int MODEL = 0, CLIP = 1, SOURCE = 2;
    /** {@code manifests}: each pack's manifest as {@link #manifestBytes} wrote it, decoded only when the pack is first used. */
    record Startup(List<byte[]> manifests, List<Media> media, Map<String, byte[]> units, Map<String, byte[]> tables) { }
    private record Slice(long offset, int length, long crc) { }

    static Startup readStartup(Path directory, String key) {
        if (directory == null) return null;
        Path file = directory.resolve("startup-" + key + ".bin");
        if (!Files.isRegularFile(file)) return null;
        try (var channel = FileChannel.open(file, StandardOpenOption.READ)) {
            var length = ByteBuffer.allocate(8); readFully(channel, length, 0);
            long headerLength = length.flip().getLong();
            if (headerLength < 0 || headerLength > (64 << 20)) return null;
            var compressed = ByteBuffer.allocate((int) headerLength); readFully(channel, compressed, 8);
            long data = 8 + headerLength;
            // GZIP verifies the header's CRC-32 and length; every unit and table carries its own CRC-32.
            try (var in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new ByteArrayInputStream(compressed.array()), 1 << 16), 1 << 16))) {
                if (in.readInt() != STARTUP_MAGIC || in.readInt() != STARTUP_VERSION || !string(in).equals(key)) return null;
                int count = count(in, 100_000);
                var manifests = new ArrayList<byte[]>(count);
                for (int i = 0; i < count; i++) { byte[] manifest = new byte[count(in, 16 << 20)]; in.readFully(manifest); manifests.add(manifest); }
                count = count(in, 1_000_000);
                var media = new ArrayList<Media>(count);
                for (int i = 0; i < count; i++) {
                    String name = string(in); int pack = in.readInt(), kind = in.readUnsignedByte(), members = count(in, 8);
                    var ids = new ArrayList<String>(members); for (int m = 0; m < members; m++) ids.add(string(in));
                    media.add(new Media(name, pack, kind, List.copyOf(ids), string(in)));
                }
                var units = slices(in); var tables = slices(in);
                if (in.read() != -1) return null;
                // Every unit is read at startup: one pass over their contiguous bytes.
                var unitBytes = new TreeMap<String, byte[]>();
                if (!units.isEmpty()) {
                    long first = Long.MAX_VALUE, last = 0;
                    for (var slice : units.values()) { first = Math.min(first, slice.offset()); last = Math.max(last, slice.offset() + slice.length()); }
                    var region = ByteBuffer.allocate(Math.toIntExact(last - first)); readFully(channel, region, data + first);
                    for (var e : units.entrySet()) {
                        int at = (int) (e.getValue().offset() - first);
                        byte[] value = Arrays.copyOfRange(region.array(), at, at + e.getValue().length());
                        if (crc(value) != e.getValue().crc()) return null;
                        unitBytes.put(e.getKey(), value);
                    }
                }
                return new Startup(manifests, media, unitBytes, new SavedTables(file, data, tables));
            }
        } catch (IOException | RuntimeException error) {
            LOGGER.warn("Content startup cache unreadable, rebuilding: {}", file, error);
            return null;
        }
    }

    /** Saved tables, each read from the snapshot (and checked) the first time it is asked for. */
    private static final class SavedTables extends AbstractMap<String, byte[]> {
        private final Path file;
        private final long data;
        private final Map<String, Slice> slices;
        private final ConcurrentHashMap<String, byte[]> read = new ConcurrentHashMap<>();
        SavedTables(Path file, long data, Map<String, Slice> slices) { this.file = file; this.data = data; this.slices = Collections.unmodifiableMap(slices); }
        @Override public boolean containsKey(Object key) { return slices.containsKey(key); }
        @Override public byte[] get(Object key) {
            if (!(key instanceof String name) || !slices.containsKey(name)) return null;
            return read.computeIfAbsent(name, this::load);
        }
        private byte[] load(String name) {
            var slice = slices.get(name);
            try (var channel = FileChannel.open(file, StandardOpenOption.READ)) {
                var buffer = ByteBuffer.allocate(slice.length()); readFully(channel, buffer, data + slice.offset());
                byte[] value = buffer.array();
                if (crc(value) != slice.crc()) throw new IllegalStateException("saved table damaged: " + name + "; delete " + file);
                return value;
            } catch (IOException error) { throw new UncheckedIOException("saved table unreadable: " + name, error); }
        }
        @Override public Set<String> keySet() { return slices.keySet(); }
        @Override public int size() { return slices.size(); }
        @Override public Set<Entry<String, byte[]>> entrySet() {
            var entries = new LinkedHashSet<Entry<String, byte[]>>();
            for (String name : slices.keySet()) entries.add(new SimpleImmutableEntry<>(name, get(name)));
            return Collections.unmodifiableSet(entries);
        }
    }

    static void writeStartup(Path directory, String key, Startup startup) {
        if (directory == null) return;
        try {
            Files.createDirectories(directory);
            Path file = directory.resolve("startup-" + key + ".bin"), temporary = directory.resolve("startup-" + key + ".tmp");
            var header = new ByteArrayOutputStream();
            long[] offset = {0};
            try (var out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(header, 1 << 16), 1 << 16))) {
                out.writeInt(STARTUP_MAGIC); out.writeInt(STARTUP_VERSION); string(out, key);
                out.writeInt(startup.manifests().size());
                for (byte[] manifest : startup.manifests()) { out.writeInt(manifest.length); out.write(manifest); }
                out.writeInt(startup.media().size());
                for (var m : startup.media()) {
                    string(out, m.name()); out.writeInt(m.pack()); out.writeByte(m.kind()); out.writeInt(m.members().size());
                    for (String id : m.members()) string(out, id);
                    string(out, m.digest());
                }
                slices(out, startup.units(), offset); slices(out, startup.tables(), offset);
            }
            byte[] headerBytes = header.toByteArray();
            try (var out = new BufferedOutputStream(Files.newOutputStream(temporary), 1 << 20)) {
                out.write(ByteBuffer.allocate(8).putLong(headerBytes.length).array()); out.write(headerBytes);
                for (var value : startup.units().values()) out.write(value);
                for (var value : startup.tables().values()) out.write(value);
            }
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            try (var list = Files.list(directory)) {
                for (Path stale : list.filter(p -> p.getFileName().toString().startsWith("startup-") && !p.equals(file)).toList())
                    Files.deleteIfExists(stale);
            }
        } catch (IOException | RuntimeException error) {
            LOGGER.warn("Content startup cache not saved: {}", directory, error);
        }
    }

    /** A manifest in the snapshot's compact form. */
    static byte[] manifestBytes(PackManifest manifest) {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            string(out, manifest.id().value()); string(out, manifest.license()); out.writeInt(manifest.entries().size());
            for (var e : manifest.entries()) { string(out, e.id().value()); string(out, e.kind()); string(out, e.path()); string(out, e.sha256()); }
        } catch (IOException error) { throw new UncheckedIOException(error); }
        return bytes.toByteArray();
    }
    /** Each member's declared digest by member id, read from a manifest {@link #manifestBytes} saved (which was
     * validated when it was saved); for naming saved results without rebuilding the manifest. */
    static Map<String, String> manifestDigests(byte[] saved) {
        try (var in = new DataInputStream(new ByteArrayInputStream(saved))) {
            string(in); string(in); int entries = count(in, 4096);
            var digests = new HashMap<String, String>(entries * 2);
            for (int e = 0; e < entries; e++) { String id = string(in); string(in); string(in); digests.put(id, string(in)); }
            return digests;
        } catch (IOException error) { throw new UncheckedIOException("saved manifest unreadable", error); }
    }
    /** The manifest {@link #manifestBytes} saved, validated again as it is rebuilt. */
    static PackManifest manifest(byte[] saved) {
        try (var in = new DataInputStream(new ByteArrayInputStream(saved))) {
            var id = new ContentId(string(in)); String license = string(in); int entries = count(in, 4096);
            var list = new ArrayList<PackManifest.Entry>(entries);
            for (int e = 0; e < entries; e++) list.add(new PackManifest.Entry(new ContentId(string(in)), string(in), string(in), string(in)));
            if (in.read() != -1) throw new IOException("saved manifest tail");
            return new PackManifest(id, license, list);
        } catch (IOException error) { throw new UncheckedIOException("saved manifest unreadable", error); }
    }

    private static void slices(DataOutputStream out, Map<String, byte[]> values, long[] offset) throws IOException {
        out.writeInt(values.size());
        for (var entry : values.entrySet()) {
            string(out, entry.getKey()); out.writeLong(offset[0]); out.writeInt(entry.getValue().length); out.writeLong(crc(entry.getValue()));
            offset[0] += entry.getValue().length;
        }
    }
    private static Map<String, Slice> slices(DataInputStream in) throws IOException {
        int count = count(in, 1_000_000); var values = new LinkedHashMap<String, Slice>();
        for (int i = 0; i < count; i++) {
            String name = string(in); long at = in.readLong(); int length = count(in, 64 << 20); long crc = in.readLong();
            if (at < 0) throw new IOException("startup cache offset");
            values.put(name, new Slice(at, length, crc));
        }
        return values;
    }
    private static void readFully(FileChannel channel, ByteBuffer buffer, long position) throws IOException {
        while (buffer.hasRemaining()) { int n = channel.read(buffer, position + buffer.position()); if (n < 0) throw new EOFException("startup cache truncated"); }
    }
    private static long crc(byte[] value) { var crc = new CRC32(); crc.update(value); return crc.getValue(); }
    private static void string(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8); out.writeInt(bytes.length); out.write(bytes);
    }
    private static String string(DataInputStream in) throws IOException {
        byte[] bytes = new byte[count(in, 1 << 16)]; in.readFully(bytes); return new String(bytes, StandardCharsets.UTF_8);
    }
    private static int count(DataInputStream in, int max) throws IOException {
        int n = in.readInt(); if (n < 0 || n > max) throw new IOException("startup cache count"); return n;
    }

    /** A result saved after its first computation ({@code models/<key>.mod}: a model's geometry bytes;
     * {@code presentations/<key>.obsapi}: a model's OBS presentation API stream), followed by its CRC-32; the key
     * is the digest of its source members. An absent or damaged file reads as not saved. */
    static byte[] readSaved(Path directory, String folder, String key, String extension) {
        if (directory == null) return null;
        try {
            byte[] stored = Files.readAllBytes(directory.resolve(folder).resolve(key + extension));
            if (stored.length < 8) return null;
            byte[] bytes = Arrays.copyOf(stored, stored.length - 8);
            if (ByteBuffer.wrap(stored, stored.length - 8, 8).getLong() != crc(bytes)) return null;
            return bytes;
        } catch (IOException | RuntimeException error) { return null; }
    }
    static void writeSaved(Path directory, String folderName, String key, String extension, byte[] bytes) {
        if (directory == null) return;
        try {
            Path folder = Files.createDirectories(directory.resolve(folderName));
            Path file = folder.resolve(key + extension), temporary = folder.resolve(key + "." + Thread.currentThread().threadId() + ".tmp");
            try (var out = Files.newOutputStream(temporary)) { out.write(bytes); out.write(ByteBuffer.allocate(8).putLong(crc(bytes)).array()); }
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException error) { LOGGER.warn("Content result not saved: {}/{}", folderName, key, error); }
    }

    /** Saved clips of one pack in one file (index of key, offset, length, CRC-32, then the bytes), read by
     * offset through a handle kept open; written whole by the background warm-up. */
    private record Store(FileChannel channel, long data, Map<String, Slice> index) { }
    private static final Store ABSENT = new Store(null, 0, Map.of());
    private static final ConcurrentHashMap<Path, Store> STORES = new ConcurrentHashMap<>();

    static byte[] readStored(Path directory, String pack, String key) {
        if (directory == null) return null;
        var store = STORES.computeIfAbsent(directory.resolve("clips").resolve(pack + ".store"), ContentCache::openStore);
        var slice = store.index().get(key);
        if (slice == null) return null;
        try {
            var buffer = ByteBuffer.allocate(slice.length()); readFully(store.channel(), buffer, store.data() + slice.offset());
            byte[] value = buffer.array();
            return crc(value) == slice.crc() ? value : null;
        } catch (IOException error) { return null; }
    }
    static boolean stored(Path directory, String pack, Collection<String> keys) {
        if (directory == null) return false;
        var store = STORES.computeIfAbsent(directory.resolve("clips").resolve(pack + ".store"), ContentCache::openStore);
        return store.index().keySet().containsAll(keys);
    }
    private static Store openStore(Path file) {
        if (!Files.isRegularFile(file)) return ABSENT;
        try {
            var channel = FileChannel.open(file, StandardOpenOption.READ);
            try {
                var length = ByteBuffer.allocate(4); readFully(channel, length, 0);
                int headerLength = length.flip().getInt();
                if (headerLength < 0 || headerLength > (16 << 20)) { channel.close(); return ABSENT; }
                var header = ByteBuffer.allocate(headerLength); readFully(channel, header, 4);
                var in = new DataInputStream(new ByteArrayInputStream(header.array()));
                if (in.readInt() != STORE_MAGIC) { channel.close(); return ABSENT; }
                var index = new HashMap<String, Slice>(); int count = count(in, 100_000);
                for (int i = 0; i < count; i++) { String key = string(in); index.put(key, new Slice(in.readLong(), count(in, 64 << 20), in.readLong())); }
                return new Store(channel, 4 + headerLength, index);
            } catch (IOException | RuntimeException error) { channel.close(); return ABSENT; }
        } catch (IOException error) { return ABSENT; }
    }
    private static final int STORE_MAGIC = 0x43415054;
    static void writeStore(Path directory, String pack, Map<String, byte[]> clips) {
        if (directory == null || clips.isEmpty()) return;
        try {
            Path folder = Files.createDirectories(directory.resolve("clips"));
            Path file = folder.resolve(pack + ".store"), temporary = folder.resolve(pack + ".tmp");
            var header = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(header)) {
                out.writeInt(STORE_MAGIC); out.writeInt(clips.size()); long offset = 0;
                for (var e : clips.entrySet()) { string(out, e.getKey()); out.writeLong(offset); out.writeInt(e.getValue().length); out.writeLong(crc(e.getValue())); offset += e.getValue().length; }
            }
            try (var out = new BufferedOutputStream(Files.newOutputStream(temporary), 1 << 20)) {
                out.write(ByteBuffer.allocate(4).putInt(header.size()).array()); header.writeTo(out);
                for (byte[] value : clips.values()) out.write(value);
            }
            var previous = STORES.remove(file);
            if (previous != null && previous.channel() != null) previous.channel().close();
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            STORES.put(file, openStore(file));
        } catch (IOException error) { LOGGER.warn("Clip store not saved: {}", pack, error); }
    }

    static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }
}
