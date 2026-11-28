package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.ModEntities;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import org.lwjgl.glfw.GLFW;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Real input hit -> replicated status -> actual W driving while slow -> expiry
 * -> same W driving restored. Player handoff is explicit scene arrangement,
 * not a connected second client, damage helper, or velocity/stat mutation. */
public final class ArenaWeaponContactClientTest {
    public static final String SCENARIO = "runtime_input_weapon_contact_slow";
    public static final String CONFUSION_SCENARIO = "runtime_input_weapon_contact_confusion";
    public static final String FAULT_SCENARIO = "runtime_input_weapon_contact_reload_fault";
    private static String scenario = SCENARIO;
    private static final java.util.Map<String,List<JsonObject>> ARTIFACTS = new java.util.HashMap<>();
    private static float confusedYaw, confusedPitch, normalYaw, normalPitch;
    private static int targetAmmoBefore, targetSoundBefore;
    private static int stage, ticks, failures, ownerId, targetId;
    private static boolean arranged, restoring, done, cleanupPassed;
    private static float baseSpeed, slowSpeed;
    private static long walkTick, hitTick;
    private static Vec3 walkStart;
    private static double slowDistance, restoredDistance;
    private static List<UUID> owned;
    private static List<Integer> removed;
    private static List<ItemStack> inventory;
    private static int selected;
    private static GameType mode;
    private static Vec3 originalPosition;
    private static float originalYaw, originalPitch;
    private static CompletableFuture<Void> action, restore;
    private static CompletableFuture<Sample> pending;
    private static Sample sample;
    private static JsonArray trace;
    private static Path output;
    private static List<JsonObject> artifacts = List.of();
    private static final java.util.Queue<net.minecraft.client.resources.sounds.SoundInstance> SOUNDS = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static boolean listenerRegistered;
    private static int activeSoundsAfterReset;
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> SOUND_LISTENER = event -> {
        var sound = event.getSound();
        if (sound.getLocation().getNamespace().equals(ContentIdentity.namespace()) && Math.abs(sound.getX() - .5) < 100 && Math.abs(sound.getZ() - .5) < 100)
            SOUNDS.add(sound);
    };
    private ArenaWeaponContactClientTest() {}
    public static List<JsonObject> artifacts() { return artifacts; }
    public static List<JsonObject> artifacts(String id) { return ARTIFACTS.getOrDefault(id,List.of()); }
    public static boolean handles(String id) { return SCENARIO.equals(id) || CONFUSION_SCENARIO.equals(id) || FAULT_SCENARIO.equals(id); }
    public static void resetForBatch() {
        resetForScenario(SCENARIO);
    }
    public static void resetForScenario(String id) {
        if(!handles(id))throw new IllegalArgumentException(id);
        scenario=id; ARTIFACTS.remove(id);
        stage = ticks = failures = 0; ownerId = targetId = -1;
        arranged = restoring = done = cleanupPassed = false;
        owned = new ArrayList<>(); removed = List.of(); inventory = null;
        action = restore = null; pending = null; sample = null;
        baseSpeed = slowSpeed = 0; slowDistance = restoredDistance = 0;
        trace = new JsonArray(); artifacts = List.of();
        SOUNDS.clear(); activeSoundsAfterReset = 0;
        confusedYaw=confusedPitch=normalYaw=normalPitch=0;
    }
    public static Integer tick() {
        if (done) return failures;
        var mc = Minecraft.getInstance();
        try {
            if (++ticks > 320) throw new IllegalStateException("contact client timeout stage=" + stage);
            if (restoring) {
                if (!restore.isDone()) return null;
                restore.join();
                if (mc.player.getVehicle() != null || removed.stream().anyMatch(id -> mc.level.getEntity(id) != null)) return null;
                SOUNDS.forEach(mc.getSoundManager()::stop);
                activeSoundsAfterReset = (int) SOUNDS.stream().filter(mc.getSoundManager()::isActive).count();
                if (activeSoundsAfterReset != 0) return null;
                cleanupPassed = true; return finish();
            }
            if (stage == 0) { arrange(); next(1); return null; }
            if (stage == 1) {
                if (!action.isDone()) return null; action.join();
                if (current() == null || current().getId() != ownerId || target() == null) return null;
                mc.player.setYRot(0); mc.player.setXRot(0); current().setYRot(0); current().setXRot(0);
                ArenaKeyboardFixture.tapSlot(CONFUSION_SCENARIO.equals(scenario)?1:2); next(2); return null;
            }
            sample = poll(); if (sample == null) return null;
            if (!sample.ownerAlive() || !sample.targetAlive()) throw new IllegalStateException("normal contact fixture destroyed");
            record();
            if(FAULT_SCENARIO.equals(scenario) && stage>=4) { fault(mc); return null; }
            if (stage == 2) {
                int slot=CONFUSION_SCENARIO.equals(scenario)?1:2;
                if (current().getWeaponSlot() != slot || sample.ownerSlot() != slot || sample.state() != AttackState.IDLE || ticks < 8) return null;
                int weapon=CONFUSION_SCENARIO.equals(scenario)?28839:FAULT_SCENARIO.equals(scenario)?42430:40021;
                if(sample.ownerWeapon()!=weapon)throw new IllegalStateException("source selected slot/weapon mismatch before attack");
                if (sample.targetHp() != 480 || sample.status() != 0) throw new IllegalStateException("fixture starts damaged or already slowed");
                baseSpeed = sample.speed(); KeyMapping.click(mc.options.keyPickItem.getKey()); next(3);
                targetAmmoBefore=sample.targetAmmo(); targetSoundBefore=sample.targetSounds();
            } else if (stage == 3) {
                if (ticks < 6) return null;
                ArenaRuntimeTests.pressPrimaryAttack(3); next(4);
            } else if (stage == 4) {
                var t = target();
                int status=CONFUSION_SCENARIO.equals(scenario)?59003:59001;
                int weapon=CONFUSION_SCENARIO.equals(scenario)?28839:40021;
                if (sample.targetHp() >= 480 || sample.hitWeapon() != weapon || sample.status() != status
                        || t == null || !t.getSourceCombatItemStatusIds().contains(status)) return null;
                if (sample.ownerStatusCount() != 0 || sample.speed() >= baseSpeed || sample.remaining() <= 30)
                    throw new IllegalStateException("wrong contact recipient/speed or insufficient driving window");
                slowSpeed = sample.speed(); hitTick = sample.tick(); ArenaRuntimeTests.releasePrimaryAttack();
                handoff(); next(5);
            } else if (stage == 5) {
                if (!action.isDone()) return null; action.join();
                if (current() == null || current().getId() != targetId || sample.pilotVehicle() != targetId || ticks < 5) return null;
                mc.player.setYRot(0); mc.player.setXRot(0);
                if(CONFUSION_SCENARIO.equals(scenario))observeMouse(true);
                walkStart = sample.position(); walkTick = sample.tick(); keyW(true); next(6);
            } else if (stage == 6 && sample.tick() - walkTick >= 20) {
                keyW(false); slowDistance = sample.position().distanceTo(walkStart);
                if (sample.status() != (CONFUSION_SCENARIO.equals(scenario)?59003:59001) || sample.speed() >= baseSpeed || slowDistance <= 1)
                    throw new IllegalStateException("slow state did not reach actual W movement");
                next(7);
            } else if (stage == 7) {
                var t = target();
                if (sample.status() != 0 || t == null || !t.getSourceCombatItemStatusIds().isEmpty()
                        || sample.velocitySquared() > .00001 || ticks < 12) return null;
                if (Math.abs(sample.speed() - baseSpeed) > .00001) throw new IllegalStateException("expiry did not restore exact movement");
                if(CONFUSION_SCENARIO.equals(scenario))observeMouse(false);
                walkStart = sample.position(); walkTick = sample.tick(); keyW(true); next(8);
            } else if (stage == 8 && sample.tick() - walkTick >= 20) {
                keyW(false); restoredDistance = sample.position().distanceTo(walkStart);
                if (restoredDistance <= slowDistance * 1.1) throw new IllegalStateException("restored actual movement not faster: " + slowDistance + " -> " + restoredDistance);
                next(9);
            } else if (stage == 9 && ticks > 5) cleanup();
            return null;
        } catch (Throwable error) {
            failures++; trace.add("FAIL: " + error); CapsuleArena.LOGGER.error("[Arena contact client] stage={}", stage, error);
            if (restoring || !arranged) return finish();
            cleanup(); return null;
        }
    }
    private static void arrange() throws Exception {
        var mc = Minecraft.getInstance();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/weapon-contact-") + UUID.randomUUID()); Files.createDirectories(output);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(SOUND_LISTENER); listenerRegistered = true;
        action = new CompletableFuture<>(); var future = action; var id = mc.player.getUUID();
        mc.getSingleplayerServer().execute(() -> {
            try {
                var p = mc.getSingleplayerServer().getPlayerList().getPlayer(id); var level = p.serverLevel();
                ArenaTestFixtures.requireDedicatedWorld(level);
                if (p.getVehicle() != null) throw new IllegalStateException("fixture already mounted");
                inventory = new ArrayList<>();
                for (int i = 0; i < p.getInventory().getContainerSize(); i++) inventory.add(p.getInventory().getItem(i).copy());
                selected = p.getInventory().selected; mode = p.gameMode.getGameModeForPlayer();
                originalPosition = p.position(); originalYaw = p.getYRot(); originalPitch = p.getXRot(); arranged = true;
                p.setGameMode(GameType.SURVIVAL);
                int floor = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 0, 0);
                var caster = create(level,CONFUSION_SCENARIO.equals(scenario)?"10208":FAULT_SCENARIO.equals(scenario)?"10070":"12003", floor, .5); ownerId = caster.getId();
                var target = create(level, "10001", floor, SCENARIO.equals(scenario)?12.5:3.5); targetId = target.getId();
                p.teleportTo(.5, floor, .5); p.setYRot(0); p.setXRot(0);
                if (!p.startRiding(caster, true)) throw new IllegalStateException("caster mount rejected");
                future.complete(null);
            } catch (Throwable error) { future.completeExceptionally(error); }
        });
    }
    private static UnitEntity create(net.minecraft.server.level.ServerLevel level, String unit, int floor, double z) {
        var g = ModEntities.UNIT_ENTITY.get().create(level); if (g == null) throw new IllegalStateException("construction failed");
        owned.add(g.getUUID()); g.addTag(ArenaTestFixtures.TAG); g.setPersistenceRequired();
        g.setUnitId(unit); g.moveTo(.5, floor, z, 0, 0);
        if (!level.addFreshEntity(g)) throw new IllegalStateException("spawn rejected"); return g;
    }
    private static void handoff() {
        var mc = Minecraft.getInstance(); var id = mc.player.getUUID(); action = new CompletableFuture<>(); var future = action;
        mc.getSingleplayerServer().execute(() -> {
            try {
                var p = mc.getSingleplayerServer().getPlayerList().getPlayer(id);
                var victim = (UnitEntity) p.serverLevel().getEntity(targetId);
                p.stopRiding(); if (!p.startRiding(victim, true)) throw new IllegalStateException("victim scene handoff rejected");
                future.complete(null);
            } catch (Throwable error) { future.completeExceptionally(error); }
        });
    }
    private static Sample poll() {
        var mc = Minecraft.getInstance();
        if (pending == null) {
            pending = new CompletableFuture<>(); var future = pending; var id = mc.player.getUUID();
            mc.getSingleplayerServer().execute(() -> {
                try {
                    var p = mc.getSingleplayerServer().getPlayerList().getPlayer(id); var level = p.serverLevel();
                    var owner = (UnitEntity) level.getEntity(ownerId); var t = (UnitEntity) level.getEntity(targetId);
                    future.complete(new Sample(level.getGameTime(), owner.isAlive(), t.isAlive(), owner.getWeaponSlot(),
                            owner.getAttackFSM().getCurrentState(), t.getHealth(), t.getLastHitWeaponId(),
                            t.getSourceCombatItemStatusId(), t.getSourceCombatItemStatusTicks(), owner.getSourceCombatItemStatusIds().size(),
                            t.getMovementFSM().getMaxRunSpeed(), t.position(), t.getMovementFSM().getVelocity().lengthSqr(),
                            p.getVehicle() == null ? -1 : p.getVehicle().getId(),
                            t.getAttackFSM().getWeaponSlot(1).getAmmoCurrent(),t.getWeaponSoundSequence(),
                            t.getWeaponSlot(),t.getAttackFSM().getCurrentState(),owner.getAttackFSM().getWeaponSlot(owner.getWeaponSlot()).getSourceWeaponId()));
                } catch (Throwable error) { future.completeExceptionally(error); }
            }); return null;
        }
        if (!pending.isDone()) return null; var s = pending.join(); pending = null; return s;
    }
    private static void record() {
        var row = new JsonObject(); row.addProperty("stage", stage); row.addProperty("serverTick", sample.tick());
        row.addProperty("targetHp", sample.targetHp()); row.addProperty("hitWeapon", sample.hitWeapon());
        row.addProperty("status", sample.status()); row.addProperty("remaining", sample.remaining());
        row.addProperty("casterStatusCount", sample.ownerStatusCount()); row.addProperty("runSpeed", sample.speed());
        row.addProperty("targetX", sample.position().x); row.addProperty("targetZ", sample.position().z);
        row.addProperty("pilotVehicle", sample.pilotVehicle());
        row.addProperty("targetAmmo",sample.targetAmmo());row.addProperty("targetSounds",sample.targetSounds());
        row.addProperty("targetSlot",sample.targetSlot());row.addProperty("targetState",sample.targetState().name());
        row.addProperty("ownerWeapon",sample.ownerWeapon());
        var t = target(); row.addProperty("clientStatus", t == null ? -1 : t.getSourceCombatItemStatusId());
        row.addProperty("clientRemaining", t == null ? -1 : t.getSourceCombatItemStatusTicks());
        row.addProperty("clientTargetHp", t == null ? -1 : t.getHealth()); trace.add(row);
    }
    private static void observeMouse(boolean confused) {
        var mc=Minecraft.getInstance();var profile=dev.capsulearena.client.camera.SourceMouseProfile.load();
        dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(profile);
        float yaw=mc.player.getYRot(),pitch=mc.player.getXRot();
        ((dev.capsulearena.client.camera.SourceMouseTestAccess)(Object)mc.mouseHandler)
                .capsulearena$injectMouseMotion(8,6,1.0/60.0);
        float dy=net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot()-yaw),dp=mc.player.getXRot()-pitch;
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
        if(confused) {confusedYaw=dy;confusedPitch=dp;
            if(current().getSourceCameraFeatureFlags()!=2 || dy>=0 || dp==0)throw new IllegalStateException("confusion did not reverse actual MouseHandler yaw/pitch");
        } else {normalYaw=dy;normalPitch=dp;
            if(current().getSourceCameraFeatureFlags()!=0 || dy<=0 || dp*confusedPitch>=0)throw new IllegalStateException("expired confusion did not restore actual mouse signs");
        }
    }
    private static void fault(Minecraft mc) {
        if(stage==4) {
            if(sample.targetHp()>=480 || sample.hitWeapon()!=42430 || sample.targetAmmo()!=0)return;
            if(targetAmmoBefore<=0)throw new IllegalStateException("fault fixture had no loaded rifle");
            hitTick=sample.tick();ArenaRuntimeTests.releasePrimaryAttack();handoff();next(5);
        } else if(stage==5) {
            if(!action.isDone())return;action.join();
            if(current()==null || current().getId()!=targetId || sample.pilotVehicle()!=targetId)return;
            // Source hurt deliberately rejects selection edges. Do not treat
            // a key pressed during that unrelated hit state as a retained input.
            if(sample.targetState()!=AttackState.IDLE || current().getSyncedAttackFsmState()!=AttackState.IDLE || ticks<8)return;
            ArenaKeyboardFixture.tapSlot(1);next(6);
        } else if(stage==6) {
            if(current().getWeaponSlot()!=1 || sample.targetSlot()!=1 || sample.targetState()!=AttackState.IDLE || sample.targetAmmo()<=0)return;
            targetAmmoBefore=sample.targetAmmo();targetSoundBefore=sample.targetSounds();
            ArenaRuntimeTests.pressPrimaryAttack(3);next(7);
        } else if(stage==7 && sample.targetSounds()>targetSoundBefore && sample.targetAmmo()<targetAmmoBefore) {
            ArenaRuntimeTests.releasePrimaryAttack();next(8);
        } else if(stage==8 && sample.targetState()==AttackState.IDLE && ticks>8)cleanup();
    }
    public static void cleanup() {
        if (!arranged || restoring) return;
        restoring = true; ticks = 0; ArenaRuntimeTests.releasePrimaryAttack(); keyW(false);
        var mc = Minecraft.getInstance(); var id = mc.player.getUUID(); restore = new CompletableFuture<>(); var future = restore;
        mc.getSingleplayerServer().execute(() -> {
            try {
                var p = mc.getSingleplayerServer().getPlayerList().getPlayer(id); var level = p.serverLevel(); var actors = new ArrayList<Entity>();
                for (var e : level.getAllEntities()) if (owned.contains(e.getUUID())) actors.add(e);
                for (var e : level.getAllEntities()) if (e instanceof ArenaProjectileEntity projectile && projectile.getOwner() != null
                        && owned.contains(projectile.getOwner().getUUID())) actors.add(e);
                removed = actors.stream().map(Entity::getId).toList();
                if (p.getVehicle() != null && owned.contains(p.getVehicle().getUUID())) p.stopRiding(); actors.forEach(Entity::discard);
                p.setGameMode(mode); for (int i = 0; i < inventory.size(); i++) p.getInventory().setItem(i, inventory.get(i));
                p.getInventory().selected = selected; p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(selected));
                p.connection.teleport(originalPosition.x, originalPosition.y, originalPosition.z, originalYaw, originalPitch);
                future.complete(null);
            } catch (Throwable error) { future.completeExceptionally(error); }
        });
    }
    private static Integer finish() {
        done = true;
        if (listenerRegistered) { net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(SOUND_LISTENER); listenerRegistered = false; }
        try {
            var r = new JsonObject(); r.addProperty("schemaVersion", 1); r.addProperty("scenario", scenario);
            r.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID")); r.addProperty("passed", failures == 0 && cleanupPassed);
            r.addProperty("cleanupPassed", cleanupPassed); r.addProperty("baseSpeed", baseSpeed); r.addProperty("slowSpeed", slowSpeed);
            r.addProperty("slowW20TicksDistance", slowDistance); r.addProperty("restoredW20TicksDistance", restoredDistance);
            r.addProperty("firstObservedHitTick", hitTick);
            r.addProperty("activeOwnedSoundsAfterReset", activeSoundsAfterReset);
            r.addProperty("confusedMouseYawDelta",confusedYaw);r.addProperty("normalMouseYawDelta",normalYaw);
            r.addProperty("confusedMousePitchDelta",confusedPitch);r.addProperty("normalMousePitchDelta",normalPitch);
            r.addProperty("inputScope", "actual-KeyboardHandler-slot-and-W; synthetic-KeyMapping-attack-lock; real-C2S-S2C; synthetic-scene-pilot-handoff");
            r.addProperty("scope", "normal-source-HP; natural contact and status expiry; no damage-velocity-or-status helper; no connected multiplayer or original pixel parity");
            r.add("trace", trace); var path = output.resolve("receipt.json");
            Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(r) + "\n");
            var a = new JsonObject(); a.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            a.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)))); artifacts = List.of(a);
            ARTIFACTS.put(scenario,artifacts);
        } catch (Exception error) { failures++; CapsuleArena.LOGGER.error("contact client evidence failed", error); }
        return failures;
    }
    private static void keyW(boolean down) { ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyUp.getKey().getValue(), down ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE); }
    private static UnitEntity current() { return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g ? g : null; }
    private static UnitEntity target() { return Minecraft.getInstance().level.getEntity(targetId) instanceof UnitEntity g ? g : null; }
    private static void next(int value) { stage = value; ticks = 0; }
    private static Path root() { return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath().normalize(); }
    private record Sample(long tick, boolean ownerAlive, boolean targetAlive, int ownerSlot, AttackState state,
                          float targetHp, int hitWeapon, int status, int remaining, int ownerStatusCount,
                          float speed, Vec3 position, double velocitySquared, int pilotVehicle,
                          int targetAmmo,int targetSounds,int targetSlot,AttackState targetState,int ownerWeapon) {}
}
