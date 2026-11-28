package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Unedited evidence frames of the hidden test client: the completed main
 * framebuffer (world, effects and HUD) copied as PNG. Call from a client tick so
 * the previous frame is whole. Clips are bounded and written under
 * {@code <gameDir>/evidence/<clip>/NNNN.png}; stills as {@code evidence/<name>.png}.
 * The framebuffer is read on the render thread and encoded on a writer thread, as
 * Minecraft's own screenshots are, so recording does not slow the frames it records. */
public final class ArenaEvidenceCapture {
    private static final int MAX_CLIP_FRAMES = 900;
    /** Frames read but not yet on disk; a full queue makes the render thread wait. */
    private static final int MAX_PENDING_WRITES = 64;
    private static final Map<String, Integer> CLIP_FRAMES = new HashMap<>();
    private static final Semaphore PENDING = new Semaphore(MAX_PENDING_WRITES);
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, "arena-evidence-writer");
        thread.setDaemon(true);
        return thread;
    });

    private ArenaEvidenceCapture() {}

    public static void frame(String clip) {
        int index = CLIP_FRAMES.getOrDefault(clip, 0);
        if (index >= MAX_CLIP_FRAMES) return;
        if (write(root().resolve(clip).resolve(String.format("%04d.png", index)))) CLIP_FRAMES.put(clip, index + 1);
    }

    public static void still(String name) {
        if (write(root().resolve(name + ".png")))
            CapsuleArena.LOGGER.info("[Arena evidence] still={}", name);
    }

    public static int frames(String clip) {
        return CLIP_FRAMES.getOrDefault(clip, 0);
    }

    public static void reset() {
        CLIP_FRAMES.clear();
    }

    /** Waits until every frame read so far is on disk (before the client exits). */
    public static void awaitWrites() {
        try {
            if (PENDING.tryAcquire(MAX_PENDING_WRITES, 120, TimeUnit.SECONDS)) PENDING.release(MAX_PENDING_WRITES);
            else CapsuleArena.LOGGER.warn("[Arena evidence] frames still unwritten after 120 s");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static Path root() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("evidence");
    }

    private static boolean write(Path path) {
        if (!Boolean.getBoolean(ArenaRuntimeTests.ENABLED_PROP)) return false;
        com.mojang.blaze3d.platform.NativeImage image;
        try {
            image = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
        } catch (RuntimeException error) {
            CapsuleArena.LOGGER.warn("[Arena evidence] cannot read {}: {}", path.getFileName(), error.toString());
            return false;
        }
        PENDING.acquireUninterruptibly();
        WRITER.execute(() -> {
            try (image) {
                Files.createDirectories(path.getParent());
                image.writeToFile(path);
            } catch (IOException | RuntimeException error) {
                CapsuleArena.LOGGER.warn("[Arena evidence] cannot write {}: {}", path.getFileName(), error.toString());
            } finally {
                PENDING.release();
            }
        });
        return true;
    }
}
