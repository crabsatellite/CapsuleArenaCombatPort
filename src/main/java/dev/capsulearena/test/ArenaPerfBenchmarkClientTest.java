package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.util.ArenaTestFlags;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Automated high-load client FPS + active frame work + JFR hotspot benchmark.
 * Measures active RenderFrameEvent.Pre -> Post work excluding display-sync waits.
 */
public final class ArenaPerfBenchmarkClientTest {
    public static final String SCENARIO = "runtime_render_perf_benchmark";
    private static final int WARMUP_TICKS = 80;
    private static final int MEASURE_TICKS = 140;
    private static final int MAX_SAMPLES = 16384;

    private static boolean active;
    private static int phase, ticks, generation;
    private static boolean measuring;
    private static boolean upHeld, attackHeld;
    private static final List<UUID> spawnedBots = new ArrayList<>();

    private static long framePreNs;
    private static long renderThreadId = -1L;
    private static final long[] workNs = new long[MAX_SAMPLES];
    private static int workCount;
    private static long startAllocBytes, startWallNs, startGcCount, startGcMs;
    private static jdk.jfr.Recording jfrRecording;

    private static final Consumer<RenderFrameEvent.Pre> ON_PRE = event -> {
        if (measuring) {
            if (renderThreadId < 0L) renderThreadId = Thread.currentThread().threadId();
            framePreNs = System.nanoTime();
        }
    };
    private static final Consumer<RenderFrameEvent.Post> ON_POST = event -> {
        if (measuring && framePreNs > 0L && workCount < MAX_SAMPLES) {
            workNs[workCount++] = System.nanoTime() - framePreNs;
            framePreNs = 0L;
        }
    };

    private ArenaPerfBenchmarkClientTest() {}

    public static boolean handles(String id) {
        return SCENARIO.equals(id);
    }

    public static void resetForBatch(String id) {
        cleanup();
        active = SCENARIO.equals(id);
        if (!active) return;
        phase = ticks = generation = workCount = 0;
        measuring = false;
        framePreNs = 0L;
        renderThreadId = -1L;
        ArenaTestFlags.setPerfBenchmarkActive(false);
        NeoForge.EVENT_BUS.addListener(ON_PRE);
        NeoForge.EVENT_BUS.addListener(ON_POST);
    }

    public static void cleanup() {
        active = false;
        measuring = false;
        ArenaTestFlags.setPerfBenchmarkActive(false);
        try { NeoForge.EVENT_BUS.unregister(ON_PRE); } catch (Exception ignored) {}
        try { NeoForge.EVENT_BUS.unregister(ON_POST); } catch (Exception ignored) {}
        if (jfrRecording != null) {
            try { jfrRecording.close(); } catch (Exception ignored) {}
            jfrRecording = null;
        }
        var mc = Minecraft.getInstance();
        if (mc != null && mc.options != null) {
            mc.options.framerateLimit().set(60);
            if (upHeld) { ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_RELEASE); upHeld = false; }
            if (attackHeld) { ArenaRuntimeTests.releasePrimaryAttack(); attackHeld = false; }
        }
        var server = mc == null ? null : mc.getSingleplayerServer();
        if (server != null && !spawnedBots.isEmpty()) {
            var ids = new ArrayList<>(spawnedBots);
            spawnedBots.clear();
            server.execute(() -> {
                for (var lvl : server.getAllLevels()) {
                    for (var uuid : ids) {
                        var e = lvl.getEntity(uuid);
                        if (e != null) e.discard();
                    }
                }
            });
        } else {
            spawnedBots.clear();
        }
        ArenaMouseInputController.endDeterministicTest();
    }

    public static Integer tick() {
        if (!active) return null;
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null
                || mc.screen != null || mc.getOverlay() != null) {
            return null;
        }
        ticks++;
        if (ticks > 400) {
            CapsuleArena.LOGGER.error("[Arena perf] timed out in phase {}", phase);
            cleanup();
            return 1;
        }
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;
        return switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10121", "visual_melee_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                phase = 1;
                ticks = 0;
                yield null;
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition()
                        || UnitMeshRenderer.lastActionDraw(unit) == null || ticks < 14) {
                    yield null;
                }
                ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
                mc.player.setYRot(0.0f);
                mc.player.setXRot(6.0f);
                var uuid = unit.getUUID();
                server.execute(() -> {
                    for (var lvl : server.getAllLevels()) {
                        if (lvl.getEntity(uuid) instanceof UnitEntity su) {
                            su.setYRot(0.0f);
                            String[] botUnits = {"10001", "10121"};
                            for (int i = 0; i < 7; i++) {
                                var bot = new UnitEntity(ModEntities.UNIT_ENTITY.get(), lvl);
                                bot.setUnitId(botUnits[i & 1]);
                                double ox = (i - 3) * 2.2;
                                double oz = 8.0 + (i % 3) * 2.5;
                                bot.moveTo(su.getX() + ox, su.getY() + 0.5, su.getZ() + oz, 180.0f, 0.0f);
                                bot.setNoAi(true);
                                bot.setOnGround(true);
                                bot.setMovementState(UnitEntity.STATE_DASH);
                                lvl.addFreshEntity(bot);
                                spawnedBots.add(bot.getUUID());
                            }
                        }
                    }
                });
                ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_PRESS);
                upHeld = true;
                ArenaRuntimeTests.pressPrimaryAttack(400);
                attackHeld = true;
                ArenaTestFlags.setPerfBenchmarkActive(true);
                phase = 2;
                ticks = 0;
                yield null;
            }
            case 2 -> {
                if (ticks >= WARMUP_TICKS) {
                    startMeasurement(mc);
                    phase = 3;
                    ticks = 0;
                }
                yield null;
            }
            case 3 -> {
                if (ticks == MEASURE_TICKS / 2) {
                    ArenaEvidenceCapture.still("wave0150-perf-after");
                }
                if (ticks >= MEASURE_TICKS) {
                    String err = finishMeasurement(mc);
                    cleanup();
                    if (err != null) {
                        CapsuleArena.LOGGER.error("[Arena perf] {}", err);
                        yield 1;
                    }
                    yield 0;
                }
                yield null;
            }
            default -> 1;
        };
    }

    private static void startMeasurement(Minecraft mc) {
        workCount = 0;
        framePreNs = 0L;
        renderThreadId = Thread.currentThread().threadId();
        startAllocBytes = threadAllocatedBytes(renderThreadId);
        startGcCount = gcCount();
        startGcMs = gcTimeMs();
        startWallNs = System.nanoTime();
        try {
            jfrRecording = new jdk.jfr.Recording();
            jfrRecording.setName("wave0150-perf");
            jfrRecording.setMaxSize(16L * 1024L * 1024L);
            jfrRecording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(10));
            jfrRecording.enable("jdk.ObjectAllocationSample");
            jfrRecording.enable("jdk.GCPhasePause");
            jfrRecording.start();
        } catch (Exception e) {
            CapsuleArena.LOGGER.warn("[Arena perf] failed to start JFR recording", e);
            jfrRecording = null;
        }
        measuring = true;
    }

    private static String finishMeasurement(Minecraft mc) {
        measuring = false;
        long wallNs = Math.max(1L, System.nanoTime() - startAllocWallFallback());
        long allocDelta = Math.max(0L, threadAllocatedBytes(renderThreadId) - startAllocBytes);
        long gcCountDelta = Math.max(0L, gcCount() - startGcCount);
        long gcMsDelta = Math.max(0L, gcTimeMs() - startGcMs);

        int n = workCount;
        if (n < 10) return "too few rendered frames measured: " + n;
        long[] sorted = Arrays.copyOf(workNs, n);
        Arrays.sort(sorted);
        long sumNs = 0L;
        for (int i = 0; i < n; i++) sumNs += workNs[i];
        double avgMs = (sumNs / (double) n) / 1_000_000.0;
        double p50Ms = sorted[n / 2] / 1_000_000.0;
        double p95Ms = sorted[(int) Math.min(n - 1, Math.floor(n * 0.95))] / 1_000_000.0;
        double maxMs = sorted[n - 1] / 1_000_000.0;
        double wallSec = wallNs / 1_000_000_000.0;
        double realRenderedFps = n / wallSec;
        double impliedUncappedFps = avgMs > 0.001 ? 1000.0 / avgMs : 0.0;
        double allocKbPerFrame = (allocDelta / (double) n) / 1024.0;
        double allocMbPerSec = (allocDelta / (1024.0 * 1024.0)) / wallSec;

        List<String> topCpuSelf = List.of();
        List<String> topCpuInclusive = List.of();
        List<String> topAlloc = List.of();
        if (jfrRecording != null) {
            try {
                Path jfrPath = mc.gameDirectory.toPath().resolve("evidence/wave0150-perf.jfr");
                Files.createDirectories(jfrPath.getParent());
                jfrRecording.stop();
                jfrRecording.dump(jfrPath);
                jfrRecording.close();
                jfrRecording = null;
                var summary = summarizeJfr(jfrPath);
                topCpuSelf = summary.self();
                topCpuInclusive = summary.inclusive();
                topAlloc = summary.alloc();
            } catch (Exception e) {
                CapsuleArena.LOGGER.warn("[Arena perf] failed to dump/parse JFR", e);
            }
        }

        String round = System.getProperty("capsulearena.perf.round", "round0");
        var json = new StringBuilder(2048);
        json.append('{');
        json.append("\"scenario\":\"").append(SCENARIO).append("\",");
        json.append("\"round\":\"").append(escapeJson(round)).append("\",");
        json.append("\"frames\":").append(n).append(',');
        json.append(String.format(Locale.ROOT, "\"wallSeconds\":%.3f,", wallSec));
        json.append(String.format(Locale.ROOT, "\"avgWorkMs\":%.4f,", avgMs));
        json.append(String.format(Locale.ROOT, "\"p50WorkMs\":%.4f,", p50Ms));
        json.append(String.format(Locale.ROOT, "\"p95WorkMs\":%.4f,", p95Ms));
        json.append(String.format(Locale.ROOT, "\"maxWorkMs\":%.4f,", maxMs));
        json.append(String.format(Locale.ROOT, "\"impliedUncappedFps\":%.2f,", impliedUncappedFps));
        json.append(String.format(Locale.ROOT, "\"realRenderedFps\":%.2f,", realRenderedFps));
        json.append(String.format(Locale.ROOT, "\"allocKbPerFrame\":%.2f,", allocKbPerFrame));
        json.append(String.format(Locale.ROOT, "\"allocMbPerSec\":%.2f,", allocMbPerSec));
        json.append("\"gcCount\":").append(gcCountDelta).append(',');
        json.append("\"gcPauseMs\":").append(gcMsDelta).append(',');
        json.append("\"topCpuSelf\":").append(toJsonArray(topCpuSelf)).append(',');
        json.append("\"topCpuInclusive\":").append(toJsonArray(topCpuInclusive)).append(',');
        json.append("\"topAlloc\":").append(toJsonArray(topAlloc));
        json.append('}');

        try {
            Path evDir = mc.gameDirectory.toPath().resolve("evidence");
            Files.createDirectories(evDir);
            String payload = json.toString();
            Files.writeString(evDir.resolve("wave0150-perf-benchmark.json"), payload);
            Files.writeString(evDir.resolve("perf-" + round + ".json"), payload);
        } catch (Exception e) {
            return "failed to write perf receipt: " + e;
        }
        CapsuleArena.LOGGER.info(
                "[Arena perf] round={} frames={} avgWorkMs={} p95WorkMs={} impliedFps={} realFps={} allocMBps={}",
                round, n, String.format(Locale.ROOT, "%.3f", avgMs),
                String.format(Locale.ROOT, "%.3f", p95Ms),
                String.format(Locale.ROOT, "%.1f", impliedUncappedFps),
                String.format(Locale.ROOT, "%.1f", realRenderedFps),
                String.format(Locale.ROOT, "%.2f", allocMbPerSec));
        return null;
    }

    private static long startAllocWallFallback() {
        return startWallNs;
    }

    private record JfrSummary(List<String> self, List<String> inclusive, List<String> alloc) {}

    private static JfrSummary summarizeJfr(Path jfrPath) throws Exception {
        Map<String, Integer> selfCounts = new HashMap<>();
        Map<String, Integer> inclCounts = new HashMap<>();
        Map<String, Long> allocBytes = new HashMap<>();
        for (jdk.jfr.consumer.RecordedEvent ev : jdk.jfr.consumer.RecordingFile.readAllEvents(jfrPath)) {
            String name = ev.getEventType().getName();
            var trace = ev.getStackTrace();
            if (trace == null || trace.getFrames().isEmpty()) continue;
            var frames = trace.getFrames();
            if ("jdk.ExecutionSample".equals(name)) {
                var top = frames.getFirst().getMethod();
                String topSig = shortFrame(top);
                selfCounts.merge(topSig, 1, Integer::sum);
                for (int i = 0; i < Math.min(frames.size(), 24); i++) {
                    var m = frames.get(i).getMethod();
                    String type = m.getType().getName();
                    if (type.startsWith("dev.capsulearena.") || type.startsWith("org.lwjgl.opengl.")) {
                        inclCounts.merge(shortFrame(m), 1, Integer::sum);
                    }
                }
            } else if ("jdk.ObjectAllocationSample".equals(name)) {
                long w = ev.getLong("weight");
                for (int i = 0; i < Math.min(frames.size(), 16); i++) {
                    var m = frames.get(i).getMethod();
                    String type = m.getType().getName();
                    if (type.startsWith("dev.capsulearena.")) {
                        allocBytes.merge(shortFrame(m), w, Long::sum);
                        break;
                    }
                }
            }
        }
        return new JfrSummary(topStrings(selfCounts, 12), topStrings(inclCounts, 15), topLongStrings(allocBytes, 10));
    }

    private static String shortFrame(jdk.jfr.consumer.RecordedMethod m) {
        String cls = m.getType().getName();
        int idx = cls.lastIndexOf('.');
        return (idx >= 0 ? cls.substring(idx + 1) : cls) + "." + m.getName();
    }

    private static List<String> topStrings(Map<String, Integer> map, int limit) {
        return map.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .limit(limit)
                .map(e -> e.getKey() + ":" + e.getValue())
                .toList();
    }

    private static List<String> topLongStrings(Map<String, Long> map, int limit) {
        return map.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                .limit(limit)
                .map(e -> e.getKey() + ":" + (e.getValue() / 1024) + "KB")
                .toList();
    }

    private static String toJsonArray(List<String> items) {
        var sb = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('"').append(escapeJson(items.get(i))).append('"');
        }
        return sb.append(']').toString();
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static long threadAllocatedBytes(long threadId) {
        if (threadId < 0L) return 0L;
        if (ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean sun
                && sun.isThreadAllocatedMemorySupported()) {
            return Math.max(0L, sun.getThreadAllocatedBytes(threadId));
        }
        return 0L;
    }

    private static long gcCount() {
        long sum = 0L;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            long c = gc.getCollectionCount();
            if (c > 0L) sum += c;
        }
        return sum;
    }

    private static long gcTimeMs() {
        long sum = 0L;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            long t = gc.getCollectionTime();
            if (t > 0L) sum += t;
        }
        return sum;
    }
}
