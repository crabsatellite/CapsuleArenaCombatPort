package dev.capsulearena.test;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModCreativeTabs;
import dev.capsulearena.ModEntities;
import dev.capsulearena.client.hud.ArenaBattleHudRenderer;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.CreativeModeTabRegistry;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Bare-metal scenario verifying HUD suppression vs third-party overlays, creative tab ordering, and SP=30000 audio 0081. */
public final class ArenaWave0153ClientScenario {
    public static final String SCENARIO = "runtime_input_wave0153_hud_tab_sp_audio";

    private static boolean active;
    private static int phase, ticks, generation;
    private static double arenaX, arenaY, arenaZ;
    private static UUID targetDummyUuid;

    private static boolean tabOrderAuto;
    private static int arenaTabIndex = -1, toolsTabIndex = -1, spawnEggsTabIndex = -1;
    private static boolean creativeModeRequested, inventoryOpened, creativeStillCaptured, creativeExited;

    private static long baseBossCancel;
    private static int dismountSettledTick = -1;
    private static boolean pilotingSuppressed, pilotingCaptured;
    private static boolean dismountRequested, dismountedAllowed, dismountedCaptured, rdiTargetDetected;

    private static boolean spResetRequested, sp10kRequested, sp30kFirstRequested, spZeroRearmRequested, sp30kSecondRequested;
    private static long baseSpReady, baseSpMax, sp10kReadyDelta, sp30kFirstReadyDelta, sp30kSecondReadyDelta, spMaxDelta;
    private static String spFirstSound = "";
    private static boolean spCaptured;

    private ArenaWave0153ClientScenario() {}

    public static boolean handles(String id) {
        return SCENARIO.equals(id);
    }

    public static void resetForBatch(String id) {
        cleanup();
        active = SCENARIO.equals(id);
        phase = 0;
        ticks = 0;
        generation = 0;
        tabOrderAuto = false;
        arenaTabIndex = -1;
        toolsTabIndex = -1;
        spawnEggsTabIndex = -1;
        creativeModeRequested = false;
        inventoryOpened = false;
        creativeStillCaptured = false;
        creativeExited = false;
        baseBossCancel = 0L;
        dismountSettledTick = -1;
        pilotingSuppressed = false;
        pilotingCaptured = false;
        dismountRequested = false;
        dismountedAllowed = false;
        dismountedCaptured = false;
        rdiTargetDetected = false;
        spResetRequested = false;
        sp10kRequested = false;
        sp30kFirstRequested = false;
        spZeroRearmRequested = false;
        sp30kSecondRequested = false;
        baseSpReady = 0L;
        baseSpMax = 0L;
        sp10kReadyDelta = -1L;
        sp30kFirstReadyDelta = -1L;
        sp30kSecondReadyDelta = -1L;
        spMaxDelta = -1L;
        spFirstSound = "";
        spCaptured = false;
    }

    public static void cleanup() {
        active = false;
        var mc = Minecraft.getInstance();
        if (mc != null && mc.screen instanceof CreativeModeInventoryScreen) {
            mc.setScreen(null);
        }
        var server = mc == null ? null : mc.getSingleplayerServer();
        if (server != null && mc.player != null) {
            var playerUuid = mc.player.getUUID();
            var tu = targetDummyUuid;
            targetDummyUuid = null;
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(playerUuid);
                if (sp != null && sp.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
                    sp.setGameMode(GameType.SURVIVAL);
                }
                if (tu != null) {
                    for (var lvl : server.getAllLevels()) {
                        var e = lvl.getEntity(tu);
                        if (e != null) e.discard();
                    }
                }
            });
        } else {
            targetDummyUuid = null;
        }
    }

    public static Integer tick() {
        if (!active) return null;
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null || mc.getOverlay() != null) {
            return null;
        }
        if (phase > 0 && mc.screen != null) {
            return null;
        }
        if (++ticks > 320) {
            return finish("timed out in wave0153 phase " + phase);
        }
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;

        return switch (phase) {
            case 0 -> {
                // Phase 0: Check standard NeoForge creative tab order & capture Creative UI
                if (!tabOrderAuto) {
                    List<CreativeModeTab> sorted = CreativeModeTabRegistry.getSortedCreativeModeTabs();
                    CreativeModeTab arena = ModCreativeTabs.ARENA.get();
                    CreativeModeTab tools = BuiltInRegistries.CREATIVE_MODE_TAB.getOrThrow(CreativeModeTabs.TOOLS_AND_UTILITIES);
                    CreativeModeTab eggs = BuiltInRegistries.CREATIVE_MODE_TAB.getOrThrow(CreativeModeTabs.SPAWN_EGGS);
                    arenaTabIndex = sorted.indexOf(arena);
                    toolsTabIndex = sorted.indexOf(tools);
                    spawnEggsTabIndex = sorted.indexOf(eggs);
                    tabOrderAuto = arenaTabIndex >= 0 && toolsTabIndex >= 0
                            && arenaTabIndex > toolsTabIndex
                            && (spawnEggsTabIndex < 0 || arenaTabIndex > spawnEggsTabIndex);
                }
                if (!creativeModeRequested) {
                    creativeModeRequested = true;
                    var playerUuid = mc.player.getUUID();
                    server.execute(() -> {
                        var sp = server.getPlayerList().getPlayer(playerUuid);
                        if (sp != null) sp.setGameMode(GameType.CREATIVE);
                    });
                }
                if (mc.gameMode != null && mc.gameMode.getPlayerMode().isCreative() && !inventoryOpened && ticks >= 4) {
                    inventoryOpened = true;
                    int invKey = mc.options.keyInventory.getKey().getValue();
                    ArenaKeyboardFixture.key(invKey, GLFW.GLFW_PRESS);
                    ArenaKeyboardFixture.key(invKey, GLFW.GLFW_RELEASE);
                }
                if (mc.screen instanceof CreativeModeInventoryScreen && !creativeStillCaptured && ticks >= 10) {
                    creativeStillCaptured = true;
                    ArenaEvidenceCapture.still("wave0153-251-creative-tab-order");
                }
                if (creativeStillCaptured && !creativeExited && ticks >= 14) {
                    creativeExited = true;
                    mc.setScreen(null);
                    var playerUuid = mc.player.getUUID();
                    server.execute(() -> {
                        var sp = server.getPlayerList().getPlayer(playerUuid);
                        if (sp != null) sp.setGameMode(GameType.SURVIVAL);
                    });
                }
                if (creativeExited && mc.screen == null && mc.gameMode != null && mc.gameMode.getPlayerMode() == GameType.SURVIVAL) {
                    String unitId = UnitRegistry.getUnit("90004") != null ? "90004" : "10001";
                    var fixture = new BareMetalCombatFixturePayload(unitId, "visual_melee_no_target");
                    generation = fixture.generation();
                    PacketDistributor.sendToServer(fixture);
                    advance();
                }
                yield null;
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || !unit.onGround() || ticks < 14) {
                    yield null;
                }
                ArenaEvidenceCapture.frame("wave0153-overview-clip");
                mc.player.setYRot(0.0f);
                mc.player.setXRot(3.0f);
                arenaX = unit.getX();
                arenaY = unit.getY();
                arenaZ = unit.getZ();
                var uuid = unit.getUUID();
                server.execute(() -> {
                    for (var lvl : server.getAllLevels()) {
                        if (lvl.getEntity(uuid) instanceof UnitEntity su) {
                            su.setYRot(0.0f);
                            su.teleportTo(arenaX, arenaY, arenaZ);
                            var dummy = new UnitEntity(ModEntities.UNIT_ENTITY.get(), lvl);
                            dummy.setUnitId("10001");
                            dummy.moveTo(arenaX, arenaY, arenaZ + 5.0, 180.0f, 0.0f);
                            dummy.setNoAi(true);
                            lvl.addFreshEntity(dummy);
                            targetDummyUuid = dummy.getUUID();
                        }
                    }
                });
                baseBossCancel = ArenaBattleHudRenderer.bossOverlayCancelCount();
                advance();
                yield null;
            }
            case 2 -> {
                // Phase 2: Piloting facing target unit -> suppress vanilla boss_overlay & RetroDamageIndicators
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0153-overview-clip");
                mc.player.setYRot(0.0f);
                mc.player.setXRot(3.0f);
                if (probeRetroDamageIndicatorTarget()) rdiTargetDetected = true;
                if (ticks >= 10 && ArenaBattleHudRenderer.bossOverlayCancelCount() > baseBossCancel
                        && ArenaBattleHudRenderer.lastBossOverlayCanceled()) {
                    pilotingSuppressed = true;
                }
                if (!pilotingCaptured && ticks >= 14) {
                    pilotingCaptured = true;
                    ArenaEvidenceCapture.still("wave0153-248-piloting-no-rdi");
                }
                if (ticks >= 18) {
                    advance();
                }
                yield null;
            }
            case 3 -> {
                // Phase 3: Dismount facing unit -> boss_overlay & RetroDamageIndicators restored
                ArenaEvidenceCapture.frame("wave0153-overview-clip");
                if (!dismountRequested) {
                    dismountRequested = true;
                    var playerUuid = mc.player.getUUID();
                    server.execute(() -> {
                        var sp = server.getPlayerList().getPlayer(playerUuid);
                        if (sp != null) {
                            sp.stopRiding();
                            sp.teleportTo(arenaX, arenaY, arenaZ - 2.5);
                            sp.setYRot(0.0f);
                            sp.setXRot(3.0f);
                        }
                    });
                }
                if (mc.player.getVehicle() == null) {
                    if (dismountSettledTick < 0) {
                        dismountSettledTick = ticks;
                        baseBossCancel = ArenaBattleHudRenderer.bossOverlayCancelCount();
                    }
                    mc.player.setYRot(0.0f);
                    mc.player.setXRot(3.0f);
                    if (probeRetroDamageIndicatorTarget()) rdiTargetDetected = true;
                    if (ticks >= dismountSettledTick + 8 && !ArenaBattleHudRenderer.lastBossOverlayCanceled()
                            && ArenaBattleHudRenderer.bossOverlayCancelCount() == baseBossCancel) {
                        dismountedAllowed = true;
                    }
                    if (!dismountedCaptured && ticks >= dismountSettledTick + 10) {
                        dismountedCaptured = true;
                        ArenaEvidenceCapture.still("wave0153-248-dismounted-rdi-restored");
                    }
                    if (ticks >= dismountSettledTick + 14) {
                        discardDummy(server);
                        var fixture = new BareMetalCombatFixturePayload("10001", "visual_melee_no_target");
                        generation = fixture.generation();
                        PacketDistributor.sendToServer(fixture);
                        advance();
                    }
                }
                yield null;
            }
            case 4 -> {
                // Phase 4: Verify SP=10000 silent, SP=30000 plays 0081 (not 0197), and re-arms after reset
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 10) {
                    yield null;
                }
                ArenaEvidenceCapture.frame("wave0153-overview-clip");
                if (!spResetRequested) {
                    spResetRequested = true;
                    setServerSp(server, unit.getUUID(), 0);
                }
                if (ticks >= 16 && ticks < 24 && unit.getSourceSp() == 0 && !sp10kRequested) {
                    sp10kRequested = true;
                    baseSpReady = ArenaBattleHudRenderer.spReadyCueCount();
                    baseSpMax = ArenaBattleHudRenderer.spMaxCueCount();
                    setServerSp(server, unit.getUUID(), 10000);
                }
                if (sp10kRequested && !sp30kFirstRequested && unit.getSourceSp() >= 10000 && ticks >= 26) {
                    sp10kReadyDelta = ArenaBattleHudRenderer.spReadyCueCount() - baseSpReady;
                    sp30kFirstRequested = true;
                    setServerSp(server, unit.getUUID(), 30000);
                }
                if (sp30kFirstRequested && !spZeroRearmRequested && unit.getSourceSp() >= 30000 && ticks >= 38) {
                    sp30kFirstReadyDelta = ArenaBattleHudRenderer.spReadyCueCount() - baseSpReady;
                    spMaxDelta = ArenaBattleHudRenderer.spMaxCueCount() - baseSpMax;
                    spFirstSound = ArenaBattleHudRenderer.lastSpReadySoundPath();
                    if (!spCaptured) {
                        spCaptured = true;
                        ArenaEvidenceCapture.still("wave0153-253-sp-full-0081");
                    }
                    spZeroRearmRequested = true;
                    setServerSp(server, unit.getUUID(), 0);
                }
                if (spZeroRearmRequested && !sp30kSecondRequested && unit.getSourceSp() == 0 && ticks >= 48) {
                    sp30kSecondRequested = true;
                    setServerSp(server, unit.getUUID(), 30000);
                }
                if (sp30kSecondRequested && unit.getSourceSp() >= 30000 && ticks >= 58) {
                    sp30kSecondReadyDelta = ArenaBattleHudRenderer.spReadyCueCount() - baseSpReady;
                    writeSummary(mc);
                    boolean spOk = sp10kReadyDelta == 0L
                            && sp30kFirstReadyDelta == 1L
                            && "0081".equals(spFirstSound)
                            && spMaxDelta == 0L
                            && sp30kSecondReadyDelta == 2L;
                    if (!tabOrderAuto || !pilotingSuppressed || !dismountedAllowed || !spOk) {
                        yield finish("wave0153 failed: tabAuto=" + tabOrderAuto
                                + " idx=" + arenaTabIndex + "/" + toolsTabIndex + "/" + spawnEggsTabIndex
                                + " pilotSuppressed=" + pilotingSuppressed
                                + " dismountAllowed=" + dismountedAllowed
                                + " rdiTarget=" + rdiTargetDetected
                                + " sp10k=" + sp10kReadyDelta
                                + " sp30k1=" + sp30kFirstReadyDelta + "(" + spFirstSound + ")"
                                + " sp30k2=" + sp30kSecondReadyDelta
                                + " spMaxDelta=" + spMaxDelta);
                    }
                    yield finish(null);
                }
                yield null;
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        };
    }

    private static void setServerSp(MinecraftServer server, UUID unitUuid, int sp) {
        server.execute(() -> {
            for (var lvl : server.getAllLevels()) {
                if (lvl.getEntity(unitUuid) instanceof UnitEntity su) {
                    su.setSourceSpForTest(sp);
                }
            }
        });
    }

    private static boolean probeRetroDamageIndicatorTarget() {
        try {
            Class<?> cls = Class.forName("com.github.alexmodguy.retrodamageindicators.RetroDamageIndicators");
            var field = cls.getDeclaredField("damageIndicatorEntity");
            field.setAccessible(true);
            return field.get(null) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void discardDummy(MinecraftServer server) {
        var tu = targetDummyUuid;
        targetDummyUuid = null;
        if (server != null && tu != null) {
            server.execute(() -> {
                for (var lvl : server.getAllLevels()) {
                    var e = lvl.getEntity(tu);
                    if (e != null) e.discard();
                }
            });
        }
    }

    private static void writeSummary(Minecraft mc) {
        JsonObject summary = new JsonObject();
        summary.addProperty("scenario", SCENARIO);
        summary.addProperty("tabOrderAuto", tabOrderAuto);
        summary.addProperty("arenaTabIndex", arenaTabIndex);
        summary.addProperty("toolsTabIndex", toolsTabIndex);
        summary.addProperty("spawnEggsTabIndex", spawnEggsTabIndex);
        summary.addProperty("pilotingSuppressed", pilotingSuppressed);
        summary.addProperty("dismountedAllowed", dismountedAllowed);
        summary.addProperty("rdiTargetDetected", rdiTargetDetected);
        summary.addProperty("sp10kReadyDelta", sp10kReadyDelta);
        summary.addProperty("sp30kFirstReadyDelta", sp30kFirstReadyDelta);
        summary.addProperty("sp30kSecondReadyDelta", sp30kSecondReadyDelta);
        summary.addProperty("spMaxDelta", spMaxDelta);
        summary.addProperty("spFirstSound", spFirstSound);
        try {
            Path dir = mc.gameDirectory.toPath().resolve("evidence");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("wave0153-trace.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(summary));
        } catch (Exception e) {
            CapsuleArena.LOGGER.warn("[Arena wave0153] failed to write trace", e);
        }
    }

    private static void advance() {
        phase++;
        ticks = 0;
    }

    private static Integer finish(String failure) {
        cleanup();
        if (failure == null) return 0;
        CapsuleArena.LOGGER.error("[Arena wave0153] {}", failure);
        return 1;
    }
}
