package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalTestControlPayload;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Samples the authoritative release and damage in the same server tick observer.
 * Each external fixture is formatted as label:unit:weapon:zero-based-slot:speed:scoped. */
public final class ArenaScopedDeliveryClientTest {
    public static final String SCENARIO = "runtime_input_scoped_delivery";
    private static final Consumer<ServerTickEvent.Post> OBSERVER = event -> observe(event.getServer());
    private static List<Fixture> cases;
    private static int index, stage, ticks, generation;
    private static long startRender;
    private static boolean registered, rendered;
    private static volatile Target target;
    private static volatile Sample sample = Sample.EMPTY;

    private record Fixture(String label, String unit, int weapon, int slot, int speed, boolean scoped) {
        static Fixture parse(String text) {
            String[] fields = text.split(":");
            if (fields.length != 6 || !fields[0].matches("[a-z0-9-]+"))
                throw new IllegalArgumentException("invalid scoped delivery fixture");
            return new Fixture(fields[0], fields[1], Integer.parseInt(fields[2]),
                    Integer.parseInt(fields[3]), Integer.parseInt(fields[4]), Boolean.parseBoolean(fields[5]));
        }
    }

    private record Target(ServerLevel level, int owner, int cow, int weapon, float initialHealth) {}
    private record Sample(long release, long hit, boolean moving, boolean scoped, float damage) {
        static final Sample EMPTY = new Sample(-1, -1, false, false, 0);
    }

    private ArenaScopedDeliveryClientTest() {}

    public static void cleanup() {
        if (registered) NeoForge.EVENT_BUS.unregister(OBSERVER);
        registered = rendered = false;
        target = null;
        sample = Sample.EMPTY;
    }

    public static void resetForBatch() {
        cleanup();
        cases = null;
        index = stage = ticks = generation = 0;
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (mc.player == null || mc.level == null || server == null || mc.screen != null || mc.getOverlay() != null)
            return null;
        if (++ticks > 160) return fail("timed out in stage " + stage + " with " + sample);
        try {
            if (cases == null) {
                cases = Arrays.stream(System.getProperty("capsulearena.tests.scopedDeliveryFixtures", "").split(","))
                        .map(Fixture::parse).toList();
                NeoForge.EVENT_BUS.addListener(OBSERVER);
                registered = true;
            }
            Fixture fixture = cases.get(index);
            UnitEntity owner = mc.player.getVehicle() instanceof UnitEntity unit
                    && unit.getTestFixtureGeneration() == generation ? unit : null;
            switch (stage) {
                case 0 -> {
                    var request = new BareMetalTestControlPayload(fixture.unit());
                    generation = request.generation();
                    PacketDistributor.sendToServer(request);
                    advance(1);
                }
                case 1 -> {
                    if (owner == null || !owner.hasAppliedUnitDefinition() || !owner.onGround() || ticks < 12) return null;
                    mc.player.setYRot(0);
                    mc.player.yRotO = 0;
                    mc.player.setXRot(0);
                    mc.player.xRotO = 0;
                    owner.setYRot(0);
                    owner.yRotO = 0;
                    ArenaKeyboardFixture.tapSlot(fixture.slot());
                    advance(2);
                }
                case 2 -> {
                    if (owner == null || owner.getWeaponSlot() != fixture.slot() || ticks < 12) return null;
                    var slot = owner.getAttackFSM().getWeaponSlot(fixture.slot());
                    if (slot == null || slot.getSourceWeaponId() != fixture.weapon()
                            || slot.getSourceProfile().speedRateRaw() != fixture.speed())
                        return fail("selected content differs from the fixture: " + fixture);
                    if (fixture.scoped()) ArenaKeyboardFixture.tapScope();
                    startRender = ArenaCameraController.appliedFrames();
                    advance(3);
                }
                case 3 -> {
                    if (owner == null || owner.isSourceCameraScoped() != fixture.scoped()
                            || owner.getSyncedAttackFsmState() != (fixture.scoped() ? AttackState.SNIPING : AttackState.IDLE)
                            || ticks < 30 || ArenaCameraController.appliedFrames() < startRender + 10) return null;
                    var camera = mc.gameRenderer.getMainCamera();
                    Vec3 direction = new Vec3(camera.getLookVector());
                    Vec3 center = camera.getPosition().add(direction.scale(fixture.scoped() ? 24 : 28));
                    int ownerId = owner.getId();
                    CapsuleArena.LOGGER.info("[Arena scoped delivery aim] case={} camera={} direction={} target={}",
                            fixture.label(), camera.getPosition(), direction, center);
                    server.execute(() -> placeTarget(server, fixture, ownerId, center));
                    advance(4);
                }
                case 4 -> {
                    if (target == null || mc.level.getEntity(target.cow()) == null || ticks < 12) return null;
                    ArenaRuntimeTests.pressPrimaryAttack(2);
                    advance(5);
                }
                case 5 -> {
                    if (owner == null) return null;
                    if (ticks <= 55) ArenaEvidenceCapture.frame(fixture.label());
                    if (!rendered && mc.level.getEntitiesOfClass(ArenaProjectileEntity.class,
                            owner.getBoundingBox().inflate(60), projectile -> projectile.getOwner() == owner
                                    && projectile.getSourceWeaponId() == fixture.weapon()
                                    && projectile.getClientRenderedFrames() > 0).size() > 0) {
                        rendered = true;
                        ArenaEvidenceCapture.still(fixture.label() + "-release");
                    }
                    Sample result = sample;
                    if (result.release() < 0) return null;
                    boolean expectedMoving = !fixture.scoped() && fixture.speed() > 0;
                    if (ticks < 38 || !rendered) return null;
                    CapsuleArena.LOGGER.info("[Arena scoped delivery result] case={} expectedMoving={} observed={} rendered={}",
                            fixture.label(), expectedMoving, result, rendered);
                    if (result.moving() != expectedMoving || result.scoped() != fixture.scoped())
                        return fail("wrong release route: " + fixture.label() + " " + result);
                    if (!(result.damage() > 0) || (expectedMoving ? result.hit() <= result.release() : result.hit() != result.release()))
                        return fail("wrong hit timing: " + fixture.label() + " " + result);
                    target = null;
                    sample = Sample.EMPTY;
                    rendered = false;
                    if (++index == cases.size()) {
                        cleanup();
                        return 0;
                    }
                    advance(0);
                }
                default -> throw new IllegalStateException("unknown scoped delivery test stage");
            }
        } catch (RuntimeException error) {
            return fail(error.toString());
        }
        return null;
    }

    private static void placeTarget(MinecraftServer server, Fixture fixture, int ownerId, Vec3 center) {
        if (!(server.overworld().getEntity(ownerId) instanceof UnitEntity owner)) return;
        var level = (ServerLevel) owner.level();
        Cow cow = EntityType.COW.create(level);
        if (cow == null) throw new IllegalStateException("failed to create delivery target");
        cow.addTag(ArenaTestFixtures.TAG);
        cow.setNoAi(true);
        cow.setNoGravity(true);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024);
        cow.setHealth(cow.getMaxHealth());
        cow.setPos(center.x, center.y - cow.getBbHeight() / 2, center.z);
        if (!level.addFreshEntity(cow)) throw new IllegalStateException("failed to place delivery target");
        target = new Target(level, ownerId, cow.getId(), fixture.weapon(), cow.getHealth());
    }

    private static void observe(MinecraftServer server) {
        Target test = target;
        if (test == null || test.level().getServer() != server) return;
        if (!(test.level().getEntity(test.owner()) instanceof UnitEntity owner)
                || !(test.level().getEntity(test.cow()) instanceof Cow cow)) return;
        Sample current = sample;
        long release = current.release();
        long hit = current.hit();
        boolean moving = current.moving();
        boolean scoped = current.scoped();
        float damage = test.initialHealth() - cow.getHealth();
        long time = test.level().getGameTime();
        if (release < 0) {
            for (ArenaProjectileEntity actor : test.level().getEntitiesOfClass(ArenaProjectileEntity.class,
                    owner.getBoundingBox().inflate(60), p -> p.getOwner() == owner && p.getSourceWeaponId() == test.weapon())) {
                release = time;
                moving = actor.isMovingDelivery();
                scoped = actor.isSourceManualSniperShot();
                break;
            }
        }
        if (hit < 0 && damage > 0) hit = time;
        if (target == test) sample = new Sample(release, hit, moving, scoped, damage);
    }

    private static void advance(int next) {
        stage = next;
        ticks = 0;
    }

    private static int fail(String message) {
        CapsuleArena.LOGGER.error("[Arena scoped delivery] {}", message);
        cleanup();
        return 1;
    }
}
