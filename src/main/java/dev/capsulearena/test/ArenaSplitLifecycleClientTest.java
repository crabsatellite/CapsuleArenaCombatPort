package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.client.renderer.ArenaProjectileRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.HashMap;

/** One real key-1 split parent and its three normal homing children. */
public final class ArenaSplitLifecycleClientTest {
    public static final String SCENARIO = "runtime_input_split_lifecycle";
    public static final String ALTERNATE = "runtime_input_split_lifecycle_alternate";
    private static final java.util.Map<String,List<JsonObject>> ARTIFACTS = new HashMap<>();
    private static String scenario;
    private static int stage, ticks, failures, generation, targetId, parentId, ammoBefore, minimumAmmo;
    private static String unit; private static int slot, parentWeapon, childWeapon, expectedChildren;
    private static String parentModel, childModel, childTrail; private static float childTrailSize;
    private static int childModelDraws, parentModelDraws, ownerActionDraws, soundEvents, activeSounds, aimTicks, soundSequenceBefore;
    private static boolean done, childrenSeen, parentSeen, targetDamaged;
    private static final java.util.Set<Integer> SEEN_CHILD_IDS = new java.util.HashSet<>();
    private static int parentCountObserved;
    private static SourceMouseProfile mouse;
    private static JsonArray trace;
    private static Path output;
    private static final java.util.Queue<net.minecraft.client.resources.sounds.SoundInstance> SOUNDS =
            new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> AUDIO = event -> {
        if (scenario != null && scenario.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))
                && event.getSound().getLocation().getNamespace().equals(ContentIdentity.namespace())) {
            SOUNDS.add(event.getSound());
            if (event.getSound().getLocation().getPath().equals((ContentIdentity.root()+".sfx.0160"))) soundEvents++;
        }
    };

    private ArenaSplitLifecycleClientTest() {}

    public static boolean handles(String value) { return SCENARIO.equals(value) || ALTERNATE.equals(value); }
    public static List<JsonObject> artifacts(String value) { return ARTIFACTS.getOrDefault(value, List.of()); }

    public static void resetForScenario(String value) {
        if (!handles(value)) throw new IllegalArgumentException(value);
        scenario = value;
        unit = ALTERNATE.equals(value) ? "10043" : "10043";
        slot = ALTERNATE.equals(value) ? 1 : 0;
        parentWeapon = ALTERNATE.equals(value) ? 45054 : 45053;
        childWeapon = ALTERNATE.equals(value) ? 45055 : 45056;
        expectedChildren = ALTERNATE.equals(value) ? 15 : 3;
        parentModel = ALTERNATE.equals(value) ? "mdrs\\2534.mod" : "mdrs\\2598.mod";
        childModel = ALTERNATE.equals(value) ? "mdrs\\2536.mod" : "mdrs\\2535.mod";
        childTrail = ALTERNATE.equals(value) ? "txrs\\2954.txr" : "txrs\\3090.txr";
        childTrailSize = ALTERNATE.equals(value) ? 10.0f : 15.0f;
        stage = ticks = failures = childModelDraws = parentModelDraws = ownerActionDraws =
                soundEvents = activeSounds = aimTicks = 0;
        generation = targetId = parentId = -1;
        ammoBefore = minimumAmmo = 0;
        done = childrenSeen = parentSeen = targetDamaged = false;
        SEEN_CHILD_IDS.clear();
        parentCountObserved = 0;
        trace = new JsonArray(); SOUNDS.clear(); ARTIFACTS.remove(value);
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/split-lifecycle-") + UUID.randomUUID());
        mouse = SourceMouseProfile.load();
        ArenaMouseInputController.beginDeterministicTest(mouse);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(AUDIO);
    }

    public static Integer tick() {
        if (done) return failures;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (++ticks > 700) throw new IllegalStateException("split lifecycle timeout stage=" + stage);
            UnitEntity owner = current();
            if (stage == 0) {
                BareMetalCombatFixturePayload request =
                new BareMetalCombatFixturePayload(unit, "advanced_projectile");
                generation = request.generation();
                PacketDistributor.sendToServer(request); next(1); return null;
            }
            if (owner == null || owner.getTestFixtureGeneration() != generation
                    || !owner.hasAppliedUnitDefinition()) return null;
            if (stage == 1) {
                var targets = mc.level.getEntitiesOfClass(UnitEntity.class,
                        owner.getBoundingBox().inflate(80), g -> g != owner && g.isAlive()
                                && g.hasAppliedUnitDefinition());
                if (targets.size() != 1 || targets.getFirst().getHealth() != 480.0f) return null;
                targetId = targets.getFirst().getId();
                int expectedKey = slot == 0 ? org.lwjgl.glfw.GLFW.GLFW_KEY_1 : org.lwjgl.glfw.GLFW.GLFW_KEY_2;
                if (mc.options.keyHotbarSlots[slot].getKey().getValue() != expectedKey)
                    throw new IllegalStateException("split source lost physical key " + (slot + 1));
                ArenaKeyboardFixture.tapSlot(slot); next(2); return null;
            }
            if (stage == 2) {
                if (owner.getWeaponSlot() != slot || owner.getSyncedAttackFsmState() != AttackState.IDLE
                        || ticks < 15) return null;
                var target = (UnitEntity) mc.level.getEntity(targetId);
                Vec3 delta = target.getSourceCombatOrigin().subtract(mc.gameRenderer.getMainCamera().getPosition());
                float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
                float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
                float yawError = Mth.wrapDegrees(yaw - mc.gameRenderer.getMainCamera().getYRot());
                float pitchError = pitch - mc.gameRenderer.getMainCamera().getXRot();
                double denominator = owner.getSourceCameraInputScale() * (mouse.mouseSettingRaw208() * 30 + 150);
                int dx = (int) Math.round(Math.toRadians(yawError) * denominator * .75);
                int dy = (int) Math.round(Math.toRadians(pitchError) * denominator * .75);
                ((SourceMouseTestAccess) (Object) mc.mouseHandler).capsulearena$injectMouseMotion(
                        dx, mouse.invertMouseY() ? -dy : dy, 1.0 / 60);
                aimTicks = Math.abs(yawError) < .5 && Math.abs(pitchError) < .5 ? aimTicks + 1 : 0;
                if (aimTicks < 3) return null;
                ammoBefore = minimumAmmo = owner.getSyncedWeaponHudAmmoCurrent(slot);
                soundSequenceBefore = owner.getWeaponSoundSequence();
                ArenaRuntimeTests.pressPrimaryAttack(2); next(3); return null;
            }
            if (stage == 3) {
                minimumAmmo = Math.min(minimumAmmo, owner.getSyncedWeaponHudAmmoCurrent(slot));
                var parent = projectiles(owner, parentWeapon);
                if (parent.isEmpty()) return null;
                ArenaRuntimeTests.releasePrimaryAttack();
                var p = parent.getFirst(); parentId = p.getId(); parentSeen = true;
                parentCountObserved = Math.max(parentCountObserved, parent.size());
                if (!"Fxrs\\0460.zfx".equals(p.getMuzzleEffectPath())
                        || !parentModel.equals(p.getProjectileModelPath()))
                    throw new IllegalStateException("split parent lost source visual identity");
                next(4); return null;
            }
            if (stage == 4) {
                minimumAmmo = Math.min(minimumAmmo, owner.getSyncedWeaponHudAmmoCurrent(slot));
                parentModelDraws = Math.max(parentModelDraws,
                        (int) ArenaProjectileRenderer.renderedSourceModelDrawCount());
                parentCountObserved = Math.max(parentCountObserved, projectiles(owner, parentWeapon).size());
                var children = projectiles(owner, childWeapon);
                for (var child : children) {
                    SEEN_CHILD_IDS.add(child.getId());
                }
                if (SEEN_CHILD_IDS.size() >= expectedChildren * Math.max(1, parentCountObserved)) {
                    childrenSeen = true;
                }
                for (var child : children) {
                    childModelDraws = Math.max(childModelDraws, (int) child.getClientSourceModelDrawCount());
                    if (child.getDeliveryKind() != WeaponDeliveryKind.HOMING_MISSILE
                            || !childTrail.equals(child.getTrailTexturePath())
                            || child.getTrailSizeRaw() != childTrailSize
                            || !childModel.equals(child.getProjectileModelPath()))
                        throw new IllegalStateException("split child lost source homing/trail/model identity weapon="
                                +childWeapon+" kind="+child.getDeliveryKind()+" trail="+child.getTrailTexturePath()
                                +" size="+child.getTrailSizeRaw()+" model="+child.getProjectileModelPath());
                }
                if (!childrenSeen) return null;
                var target = (UnitEntity) mc.level.getEntity(targetId);
                targetDamaged |= target != null && target.getHealth() < 480.0f;
                if (targetDamaged && children.isEmpty()) next(5);
                if (ticks % 10 == 0) {
                    var row = new JsonObject(); row.addProperty("tick", ticks);
                    row.addProperty("parentAlive", mc.level.getEntity(parentId) != null);
                    row.addProperty("children", children.size()); row.addProperty("targetHp", target == null ? 0 : target.getHealth());
                    trace.add(row);
                }
                return null;
            }
            if (stage == 5) {
                SOUNDS.forEach(mc.getSoundManager()::stop);
                activeSounds = (int) SOUNDS.stream().filter(mc.getSoundManager()::isActive).count();
                if (activeSounds != 0) return null;
                if (!childrenSeen || !targetDamaged || parentModelDraws < 1 || childModelDraws < 1
                        || (soundEvents < 1 && current().getWeaponSoundSequence() <= soundSequenceBefore)
                        || minimumAmmo != ammoBefore - 1)
                    throw new IllegalStateException("split lifecycle evidence incomplete children=" + childrenSeen
                            + " damage=" + targetDamaged + " parentDraw=" + parentModelDraws
                            + " childDraw=" + childModelDraws + " sounds=" + soundEvents);
                return finish();
            }
            return null;
        } catch (Throwable error) {
            failures++; CapsuleArena.LOGGER.error("[Arena split lifecycle] failed {}", SCENARIO, error);
            ArenaRuntimeTests.releasePrimaryAttack(); SOUNDS.forEach(mc.getSoundManager()::stop);
            return finish();
        }
    }

    private static List<ArenaProjectileEntity> projectiles(UnitEntity owner, int weaponId) {
        return owner.level().getEntitiesOfClass(ArenaProjectileEntity.class,
                owner.getBoundingBox().inflate(128), p -> p.getOwner() == owner
                        && p.getSourceWeaponId() == weaponId && !p.isImpactOnly());
    }

    private static Integer finish() {
        done = true; ArenaRuntimeTests.releasePrimaryAttack();
        ArenaMouseInputController.endDeterministicTest();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO);
        try {
            Files.createDirectories(output);
            JsonObject receipt = new JsonObject(); receipt.addProperty("schemaVersion", 1);
            receipt.addProperty("scenario", scenario); receipt.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("capturedAtUtc", Instant.now().toString()); receipt.addProperty("passed", failures == 0);
            receipt.addProperty("unit", unit); receipt.addProperty("slot", slot); receipt.addProperty("parentWeapon", parentWeapon); receipt.addProperty("childWeapon", childWeapon);
            receipt.addProperty("expectedChildren", expectedChildren);
            receipt.addProperty("parentObserved", parentSeen); receipt.addProperty("childrenObserved", childrenSeen);
            receipt.addProperty("targetDamaged", targetDamaged); receipt.addProperty("parentModelDraws", parentModelDraws);
            receipt.addProperty("childModelDraws", childModelDraws); receipt.addProperty("soundEvents", soundEvents);
            receipt.addProperty("soundSequenceDelta", current() == null ? 0 : current().getWeaponSoundSequence() - soundSequenceBefore);
            receipt.addProperty("ammoBefore", ammoBefore); receipt.addProperty("minimumAmmo", minimumAmmo);
            receipt.addProperty("activeOwnedSoundsAfterReset", activeSounds); receipt.add("trace", trace);
            receipt.addProperty("inputScope", "actual-KeyboardHandler-key1; actual-MouseHandler-aim; synthetic-KeyMapping-attack; real-C2S-S2C");
            receipt.addProperty("fixtureScope", "normal-source-HP480-target-at1760-source-units; no-damage-ammo-state-budget-or-expiry-helper");
            receipt.addProperty("scope", "one-split-parent-three-homing-children-natural-world-lifecycle; not-all-split-slots-all-units-original-pixels-or-PvP");
            Path path = output.resolve("receipt.json");
            Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(receipt) + "\n");
            JsonObject artifact = new JsonObject(); artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            ARTIFACTS.put(scenario, List.of(artifact));
            if (failures == 0) CapsuleArena.LOGGER.info("[Arena split lifecycle] PASS parent=45053 children=3 child=45056");
        } catch (Exception error) { failures++; CapsuleArena.LOGGER.error("split lifecycle evidence failed", error); }
        return failures;
    }

    private static Path root() { return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath().normalize(); }
    private static UnitEntity current() { return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g ? g : null; }
    private static void next(int value) { stage = value; ticks = 0; }
}
