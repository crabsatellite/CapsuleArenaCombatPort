package dev.capsulearena.test;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.client.compat.ShaderPackCompat;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Two pilots fight on a dedicated server. Each client joins, takes a unit facing the other
 * pilot (server fixture {@code pvp_unit}), finds the other pilot's unit in its world and waits
 * until it is drawn, then fires its primary weapon at it until the other unit has lost health
 * and its own has too. When {@link #EXPECT_SHADERS_PROP} is set the world must be drawn by a
 * shader pack. Each client writes its own receipt; the topology runner judges both.
 */
public final class ArenaMultiplayerPvpClientTest {
    public static final String SCENARIO = "runtime_multiplayer_pvp";
    public static final String EXPECT_SHADERS_PROP = "capsulearena.tests.expectShaderPack";
    private static final String UNIT = System.getProperty("capsulearena.tests.pvpUnit", "10001");
    private static final int WEAPON_SLOT = Integer.getInteger("capsulearena.tests.pvpWeaponSlot", -1);
    private static final int PLAYERS = 2;
    private static final int FIRE_INTERVAL_TICKS = 10;
    private static final int SETTLE_TICKS = 40;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static int stage, ticks, totalTicks, generation, failures, shots, shaderDrawTicks, otherDrawsAtStart;
    private static float ownHealthAtStart, otherHealthAtStart;
    private static boolean done, seesOther, otherDrawn, damageDealt, damageTaken;
    private static String otherPilot = "";
    private static Path output;
    private static final List<JsonObject> TRACE = new java.util.ArrayList<>();

    private ArenaMultiplayerPvpClientTest() { }

    public static boolean requested() {
        return SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    public static Integer tick() {
        if (done) return failures;
        var mc = Minecraft.getInstance();
        try {
            if (++totalTicks > 6000) throw new IllegalStateException("multiplayer pvp timeout stage=" + stage);
            ticks++;
            if (stage == 0) {
                // A dedicated server's world, with both pilots online.
                if (mc.player == null || mc.level == null || mc.getConnection() == null
                        || mc.getSingleplayerServer() != null || mc.screen != null
                        || mc.getConnection().getOnlinePlayers().size() < PLAYERS) return null;
                if (output == null) output = root().resolve("run/tests/multiplayer-pvp-" + mc.player.getGameProfile().getName()
                        + "-" + UUID.randomUUID());
                if (WEAPON_SLOT < -1 || WEAPON_SLOT > 2 || dev.capsulearena.data.UnitRegistry.getUnit(UNIT) == null) {
                    throw new IllegalArgumentException("PVP fixture requires a loaded unit and an ordinary weapon slot");
                }
                var request = new BareMetalCombatFixturePayload(UNIT, "pvp_unit");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                next(1);
                return null;
            }
            var own = current();
            if (own == null || own.getTestFixtureGeneration() != generation || !own.hasAppliedUnitDefinition()) {
                if (ticks > 400) throw new IllegalStateException("no unit from the pvp fixture");
                return null;
            }
            UnitEntity other = otherPilotUnit(own);
            if (stage >= 2) TRACE.add(sample(own, other));
            if (stage == 1) {
                if (WEAPON_SLOT >= 0 && own.getWeaponSlot() != WEAPON_SLOT) {
                    ArenaKeyboardFixture.tapSlot(WEAPON_SLOT);
                    if (ticks > 400) throw new IllegalStateException("requested ordinary weapon did not commit");
                    return null;
                }
                // The other pilot's unit must be in this world and drawn.
                if (other == null) {
                    if (ticks > 600) throw new IllegalStateException("the other pilot's unit never appeared");
                    return null;
                }
                seesOther = true;
                if (UnitMeshRenderer.lastActionDraw(other) == null || UnitMeshRenderer.lastActionDraw(own) == null) {
                    if (ticks > 600) throw new IllegalStateException("the other pilot's unit was never drawn");
                    return null;
                }
                otherDrawn = true;
                otherDrawsAtStart = (int) UnitMeshRenderer.lastActionDraw(other).draws();
                otherPilot = pilotName(other);
                if (ticks < SETTLE_TICKS) return null;
                ownHealthAtStart = own.getHealth();
                otherHealthAtStart = other.getHealth();
                next(2);
                return null;
            }
            if (stage == 2) {
                if (other == null) throw new IllegalStateException("the other pilot's unit left the world");
                boolean aimed = aimAt(own, other);
                if (ShaderPackCompat.packDrawsWorld()) shaderDrawTicks++;
                if (aimed && ticks % FIRE_INTERVAL_TICKS == 1) {
                    ArenaRuntimeTests.pressPrimaryAttack(2);
                    shots++;
                }
                if (other.getHealth() < otherHealthAtStart) damageDealt = true;
                if (own.getHealth() < ownHealthAtStart) damageTaken = true;
                if (damageDealt && damageTaken) {
                    next(3);
                    return null;
                }
                if (ticks > 1200) throw new IllegalStateException("no exchange of damage: dealt=" + damageDealt
                        + " taken=" + damageTaken + " shots=" + shots);
                return null;
            }
            if (stage == 3) {
                // Keep the session up briefly so the other pilot also sees its damage land.
                if (ticks < SETTLE_TICKS * 2) return null;
                if (other != null && UnitMeshRenderer.lastActionDraw(other).draws() <= otherDrawsAtStart)
                    throw new IllegalStateException("the other pilot's unit stopped being drawn");
                if (Boolean.getBoolean(EXPECT_SHADERS_PROP) && shaderDrawTicks == 0)
                    throw new IllegalStateException("no shader pack drew the world");
                return finish();
            }
            return null;
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena multiplayer pvp] failed", e);
            return finish();
        }
    }

    private static UnitEntity otherPilotUnit(UnitEntity own) {
        var mc = Minecraft.getInstance();
        for (var entity : mc.level.entitiesForRendering()) {
            if (entity instanceof UnitEntity unit && unit != own && unit.isAlive()
                    && unit.getFirstPassenger() instanceof Player pilot && pilot != mc.player
                    && unit.distanceTo(own) < 64.0f) return unit;
        }
        return null;
    }

    private static String pilotName(UnitEntity unit) {
        return unit.getFirstPassenger() instanceof Player pilot ? pilot.getGameProfile().getName() : "";
    }

    private static boolean aimAt(UnitEntity pilot, UnitEntity target) {
        var mc = Minecraft.getInstance();
        var camera = mc.gameRenderer.getMainCamera();
        Vec3 eye = camera.getPosition();
        var bounds = target.getBoundingBox();
        Vec3 delta = bounds.getCenter().subtract(eye);
        Vec3 forward = new Vec3(camera.getLookVector());
        if (bounds.clip(eye, eye.add(forward.scale(delta.length() + 1))).isPresent()) return true;
        double yaw = Math.toDegrees(Math.atan2(-delta.x, delta.z));
        double pitch = -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
        var mouse = SourceMouseProfile.load();
        double scale = pilot.getSourceCameraInputScale() * (mouse.mouseSettingRaw208() * 30 + 150) * .75;
        int dx = (int) Math.round(Math.toRadians(Mth.wrapDegrees(yaw - camera.getYRot())) * scale);
        int dy = (int) Math.round(Math.toRadians(pitch - camera.getXRot()) * scale);
        ((SourceMouseTestAccess) (Object) mc.mouseHandler).capsulearena$injectMouseMotion(dx, mouse.invertMouseY() ? -dy : dy, 1.0 / 60);
        return false;
    }

    private static JsonObject sample(UnitEntity own, UnitEntity other) {
        var row = new JsonObject();
        row.addProperty("stage", stage);
        row.addProperty("stageTick", ticks);
        row.addProperty("ownHealth", own.getHealth());
        row.addProperty("otherHealth", other == null ? -1 : other.getHealth());
        row.addProperty("otherDraws", other == null || UnitMeshRenderer.lastActionDraw(other) == null ? -1
                : UnitMeshRenderer.lastActionDraw(other).draws());
        row.addProperty("shaderPackDrawsWorld", ShaderPackCompat.packDrawsWorld());
        return row;
    }

    private static Integer finish() {
        done = true;
        ArenaRuntimeTests.releasePrimaryAttack();
        try {
            var mc = Minecraft.getInstance();
            if (output == null) output = root().resolve("run/tests/multiplayer-pvp-" + UUID.randomUUID());
            Files.createDirectories(output);
            var receipt = new JsonObject();
            receipt.addProperty("scenario", SCENARIO);
            receipt.addProperty("pilot", mc.player == null ? "" : mc.player.getGameProfile().getName());
            receipt.addProperty("otherPilot", otherPilot);
            receipt.addProperty("passed", failures == 0);
            receipt.addProperty("requestedUnit", UNIT);
            receipt.addProperty("requestedWeaponSlot", WEAPON_SLOT);
            UnitEntity mounted = current();
            receipt.addProperty("actualUnit", mounted == null ? "" : mounted.getUnitId());
            receipt.addProperty("actualWeaponSlot", mounted == null ? -1 : mounted.getWeaponSlot());
            receipt.addProperty("loadedUnitDefinitions", dev.capsulearena.data.UnitRegistry.getUnitCount());
            receipt.addProperty("loadedOverlayForms", dev.capsulearena.data.SourceUnitCount.overlayUnitIds().size());
            receipt.addProperty("seesOther", seesOther);
            receipt.addProperty("otherDrawn", otherDrawn);
            receipt.addProperty("damageDealt", damageDealt);
            receipt.addProperty("damageTaken", damageTaken);
            receipt.addProperty("shots", shots);
            receipt.addProperty("shaderPackActive", ShaderPackCompat.active());
            receipt.addProperty("shaderDrawTicks", shaderDrawTicks);
            receipt.add("trace", GSON.toJsonTree(TRACE));
            receipt.addProperty("scope", "two clients on a dedicated server: each sees and draws the other's unit and "
                    + "they exchange primary-weapon damage; optional shader pack; not matches, rooms or specials");
            var path = output.resolve("receipt.json");
            Files.writeString(path, GSON.toJson(receipt) + "\n");
            CapsuleArena.LOGGER.info("[Arena multiplayer pvp] passed={} pilot={} other={} sees={} drawn={} dealt={} taken={} "
                            + "shaderActive={} shaderDrawTicks={} receipt={} sha256={}",
                    failures == 0, receipt.get("pilot").getAsString(), otherPilot, seesOther, otherDrawn, damageDealt,
                    damageTaken, ShaderPackCompat.active(), shaderDrawTicks, path,
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("multiplayer pvp evidence failed", e);
        }
        return failures;
    }

    private static void next(int value) { stage = value; ticks = 0; }

    private static UnitEntity current() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity unit ? unit : null;
    }

    private static Path root() {
        return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath().normalize();
    }
}
