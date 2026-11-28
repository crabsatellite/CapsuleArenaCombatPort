package dev.combatcontent.runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/** Persistent official Lua 5.0 state with explicit host calls and bounded dispatch. */
public final class Lua50Runtime implements AutoCloseable {
    @FunctionalInterface public interface Host { Object call(String function, List<Object> arguments); }
    public record Function(String name) { public Function { Objects.requireNonNull(name); } }
    public record Results(List<?> values) { public Results { values = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(values)); } }
    /** Lua strings are byte sequences. Preserve non-UTF-8 source constants losslessly. */
    public record Bytes(byte[] value) {
        public Bytes { value = value.clone(); }
        @Override public byte[] value() { return value.clone(); }
    }
    private static Object decodeString(byte[] bytes) {
        String text = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        return java.util.Arrays.equals(bytes, text.getBytes(java.nio.charset.StandardCharsets.UTF_8)) ? text : new Bytes(bytes);
    }
    private static byte[] encodeString(String text) { return text.getBytes(java.nio.charset.StandardCharsets.UTF_8); }
    private static boolean loaded;
    private final Thread owner = Thread.currentThread();
    private long handle;
    private boolean active;

    private static synchronized void loadNative() {
        if (loaded) return;
        String architecture=System.getProperty("os.arch");
        if(!architecture.equals("amd64")&&!architecture.equals("x86_64"))
            throw new IllegalStateException("Lua native runtime unavailable for "+architecture);
        String configured = System.getProperty("combatcontent.lua50.library", "");
        if (!configured.isBlank()) System.load(Path.of(configured).toAbsolutePath().toString());
        else {
            String platform = System.getProperty("os.name").startsWith("Windows") ? "windows-amd64" : "linux-amd64";
            String filename = platform.startsWith("windows") ? "lua50-bridge.dll" : "liblua50-bridge.so";
            try (var input = Lua50Runtime.class.getResourceAsStream("/natives/" + platform + "/" + filename)) {
                if (input == null) throw new IllegalStateException("Lua 5.0 runtime missing for " + platform);
                byte[] bytes = input.readAllBytes();
                String hash = dev.combatcontent.protocol.FolderPack.sha256(bytes);
                Path directory = Path.of(System.getProperty("java.io.tmpdir"), "combatcontent-lua50", hash);
                Files.createDirectories(directory);
                Path library = directory.resolve(filename);
                if (!Files.isRegularFile(library)) {
                    Path temporary = Files.createTempFile(directory, "native-", ".staging");
                    try {
                        Files.write(temporary, bytes);
                        try { Files.move(temporary, library); }
                        catch (java.nio.file.FileAlreadyExistsException raced) { /* same digest owns this path */ }
                    } finally { Files.deleteIfExists(temporary); }
                }
                if (!java.util.Arrays.equals(bytes, Files.readAllBytes(library)))
                    throw new IllegalStateException("Lua native cache hash differs");
                System.load(library.toAbsolutePath().toString());
            } catch (IOException failure) { throw new IllegalStateException("Lua native runtime cannot load", failure); }
        }
        loaded = true;
    }

    public Lua50Runtime(Host host) {
        loadNative();
        handle = openNative(Objects.requireNonNull(host));
        if (handle == 0) throw new IllegalStateException("Lua state allocation failed");
    }
    private void check() {
        if (Thread.currentThread() != owner || handle == 0) throw new IllegalStateException("Lua owner or lifetime differs");
        if(active)throw new IllegalStateException("recursive Lua host dispatch");
    }
    public void global(String name, Object value) {
        check();active=true;
        try{setNative(handle, Objects.requireNonNull(name), value);}finally{active=false;}
    }
    public void load(String name, byte[] source) { load(name,source,1_000_000); }
    /** Explicit bounded preparation/replay lane. Per-decision dispatch remains 250,000. */
    public void load(String name, byte[] source, int instructionBudget) {
        check();
        if(instructionBudget<1000||instructionBudget>20_000_000)throw new IllegalArgumentException("Lua preparation instruction budget");
        active=true;
        try{executeNative(handle, Objects.requireNonNull(source), Objects.requireNonNull(name), instructionBudget);}finally{active=false;}
    }
    public Object invoke(String entry, List<?> arguments) {
        check();active=true;
        try{return invokeNative(handle, Objects.requireNonNull(entry), Objects.requireNonNull(arguments), 250_000);}finally{active=false;}
    }
    @Override public void close() {
        if (handle == 0) return;
        check(); closeNative(handle); handle = 0;
    }
    private static native long openNative(Host host);
    private static native void closeNative(long handle);
    private static native void setNative(long handle, String name, Object value);
    private static native void executeNative(long handle, byte[] source, String name, int budget);
    private static native Object invokeNative(long handle, String entry, List<?> arguments, int budget);
}
