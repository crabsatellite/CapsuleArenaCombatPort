package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalTestControlPayload;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
    private static final int FIXTURE_LOAD_LIMIT = 1600;
    private static final Consumer<ServerTickEvent.Post> OBSERVER = event -> observe(event.getServer());
    private static List<Fixture> cases;
    private static int index, stage, ticks, generation;
    private static int unconfirmedShots;
    private static long startRender;
    private static int ammoBeforeShot;
    private static int sequenceBeforeShot;
    private static boolean registered, rendered;
    private static String renderedBy;
    private static volatile Target target;
    private static volatile boolean targetSawPreparedScope;
    private static volatile Sample sample = Sample.EMPTY;
    private static volatile PreparationGate preparation;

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
    private record Sample(long release, long hit, boolean moving, boolean scoped, float damage, int ammo, int cooldown) {
        static final Sample EMPTY = new Sample(-1, -1, false, false, 0, -1, -1);
    }

    private static final class PreparationGate {
        final int owner;
        final int slot;
        final CountDownLatch resume = new CountDownLatch(1);
        volatile boolean armed;
        volatile boolean waiting;
        volatile boolean expired;
        volatile boolean alreadyPrepared;
        volatile int ammoBefore = -1;
        volatile int ammoAfter = -1;
        volatile int cooldownAfter = -1;
        boolean predicted;

        PreparationGate(int owner, int slot) {
            this.owner = owner;
            this.slot = slot;
        }
    }

    private ArenaScopedDeliveryClientTest() {}

    public static void cleanup() {
        PreparationGate gate = preparation;
        if (gate != null) gate.resume.countDown();
        preparation = null;
        if (registered) NeoForge.EVENT_BUS.unregister(OBSERVER);
        registered = rendered = false;
        renderedBy = null;
        target = null;
        targetSawPreparedScope = false;
        sample = Sample.EMPTY;
    }

    public static void resetForBatch() {
        cleanup();
        cases = null;
        index = stage = ticks = generation = unconfirmedShots = 0;
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (mc.player == null || mc.level == null || server == null || mc.screen != null || mc.getOverlay() != null)
            return null;
        if (++ticks > (stage == 1 ? FIXTURE_LOAD_LIMIT : 160))
            return fail("timed out in stage " + stage + " with " + sample);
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
                    if (fixture.scoped()) {
                        if (Boolean.getBoolean("capsulearena.tests.scopedPreparationBoundary")) {
                            preparation = new PreparationGate(owner.getId(), fixture.slot());
                        }
                        ArenaKeyboardFixture.tapScope();
                    }
                    startRender = ArenaCameraController.appliedFrames();
                    advance(preparation == null ? 3 : 6);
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
                    if (owner == null || target == null || mc.level.getEntity(target.cow()) == null || ticks < 12) return null;
                    if (fixture.scoped() && !targetSawPreparedScope) return null;
                    ammoBeforeShot = owner.getSyncedWeaponHudAmmoCurrent(fixture.slot());
                    sequenceBeforeShot = owner.getCombatActionSequence();
                    ArenaRuntimeTests.pressPrimaryAttack(2);
                    advance(5);
                }
                case 5 -> {
                    if (owner == null) return null;
                    if (ticks <= 55) ArenaEvidenceCapture.frame(fixture.label());
                    if (!rendered) {
                        var visibleActors = mc.level.getEntitiesOfClass(ArenaProjectileEntity.class,
                                owner.getBoundingBox().inflate(60), projectile -> projectile.getOwner() == owner
                                        && projectile.getSourceWeaponId() == fixture.weapon()
                                        && projectile.getClientRenderedFrames() > 0);
                        if (!visibleActors.isEmpty()) renderedBy = "projectile";
                        else if (fixture.scoped() && Boolean.getBoolean("capsulearena.tests.scopedPreparationBoundary")
                                && drewConfirmedScopedAction(owner, fixture.slot())) renderedBy = "confirmed-fire-action";
                        if (renderedBy != null) {
                            rendered = true;
                            ArenaEvidenceCapture.still(fixture.label() + "-release");
                        }
                    }
                    Sample result = sample;
                    if (result.release() < 0) return null;
                    boolean expectedMoving = !fixture.scoped() && fixture.speed() > 0;
                    if (ticks < 38 || !rendered) return null;
                    CapsuleArena.LOGGER.info("[Arena scoped delivery result] case={} expectedMoving={} observed={} renderedBy={}",
                            fixture.label(), expectedMoving, result, renderedBy);
                    if (result.moving() != expectedMoving || result.scoped() != fixture.scoped())
                        return fail("wrong release route: " + fixture.label() + " " + result);
                    if (!(result.damage() > 0) || (expectedMoving ? result.hit() <= result.release() : result.hit() != result.release()))
                        return fail("wrong hit timing: " + fixture.label() + " " + result);
                    if (fixture.scoped() && ammoBeforeShot > 0 && result.ammo() >= ammoBeforeShot)
                        return fail("the server fired without spending ammo: " + fixture.label() + " " + result);
                    target = null;
                    targetSawPreparedScope = false;
                    sample = Sample.EMPTY;
                    rendered = false;
                    renderedBy = null;
                    if (++index == cases.size()) {
                        if (unconfirmedShots != 0) return fail(unconfirmedShots + " shots presented before server preparation");
                        cleanup();
                        return 0;
                    }
                    advance(0);
                }
                case 6 -> {
                    if (preparation.alreadyPrepared) return fail("the server reached readiness before the preparation fence");
                    if (owner == null || !owner.isSourceCameraScoped()
                            || owner.getSyncedAttackFsmState() != AttackState.SNIPING) return null;
                    preparation.armed = true;
                    var animation = UnitMeshRenderer.lastRenderedAnimation(owner.getId());
                    String prepare = owner.getUnitDefinition().getCombatWeapon(fixture.slot()).getAnimations().get("snipe_loop");
                    var playback = UnitMeshRenderer.lastPlaybackAdvance(owner);
                    if (preparation.expired) return fail("the preparation fence expired before the input: expected clip "
                            + prepare + ", drawn clip " + animation + ", playback " + playback);
                    if (!preparation.waiting || animation == null || !animation.getPath().endsWith("/" + prepare + ".ani")
                            || playback == null || !playback.wasFinished()) return null;
                    CapsuleArena.LOGGER.info("[Arena scoped delivery boundary] case={} localPrepareFrame={} serverReady=false beforeAmmo={}",
                            fixture.label(), playback.currentFrame(), preparation.ammoBefore);
                    ArenaRuntimeTests.pressPrimaryAttack(2);
                    advance(7);
                }
                case 7 -> {
                    if (preparation.expired) return fail("the server preparation fence expired during observation");
                    if (owner == null) return null;
                    var animation = UnitMeshRenderer.lastRenderedAnimation(owner.getId());
                    String fire = owner.getUnitDefinition().getCombatWeapon(fixture.slot()).getAnimations().get("snipe_fire");
                    if (!preparation.predicted && animation != null && animation.getPath().endsWith("/" + fire + ".ani")) {
                        preparation.predicted = true;
                        ArenaEvidenceCapture.still(fixture.label() + "-unconfirmed-shot");
                    }
                    if (ticks < 6) return null;
                    preparation.resume.countDown();
                    advance(8);
                }
                case 8 -> {
                    if (preparation.expired) return fail("the server preparation fence expired");
                    if (preparation.ammoAfter < 0 || ticks < 10) return null;
                    boolean spent = preparation.ammoBefore != preparation.ammoAfter || preparation.cooldownAfter > 0;
                    CapsuleArena.LOGGER.info("[Arena scoped delivery boundary] case={} predicted={} spent={} afterAmmo={} afterCooldown={}",
                            fixture.label(), preparation.predicted, spent, preparation.ammoAfter, preparation.cooldownAfter);
                    if (spent) return fail("the early released click was applied: " + fixture.label());
                    if (preparation.predicted) unconfirmedShots++;
                    preparation = null;
                    startRender = ArenaCameraController.appliedFrames();
                    advance(3);
                }
                default -> throw new IllegalStateException("unknown scoped delivery test stage");
            }
        } catch (RuntimeException error) {
            return fail(error.toString());
        }
        return null;
    }

    private static boolean drewConfirmedScopedAction(UnitEntity owner, int slot) {
        var draw = UnitMeshRenderer.lastActionDraw(owner);
        String fire = owner.getUnitDefinition().getCombatWeapon(slot).getAnimations().get("snipe_fire");
        return draw != null && draw.sequence() != sequenceBeforeShot && draw.state() == AttackState.SNIPER_ATTACK
                && draw.activeSlot() == slot && draw.animation() != null && draw.animation().getPath().endsWith("/" + fire + ".ani");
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
        observePreparation(server);
        Target test = target;
        if (test == null || test.level().getServer() != server) return;
        if (!(test.level().getEntity(test.owner()) instanceof UnitEntity owner)
                || !(test.level().getEntity(test.cow()) instanceof Cow cow)) return;
        if (owner.getAttackFSM().isSniperPrepared()) targetSawPreparedScope = true;
        Sample current = sample;
        long release = current.release();
        long hit = current.hit();
        boolean moving = current.moving();
        boolean scoped = current.scoped();
        int ammo = current.ammo();
        int cooldown = current.cooldown();
        float damage = test.initialHealth() - cow.getHealth();
        long time = test.level().getGameTime();
        if (release < 0) {
            for (ArenaProjectileEntity actor : test.level().getEntitiesOfClass(ArenaProjectileEntity.class,
                    owner.getBoundingBox().inflate(60), p -> p.getOwner() == owner && p.getSourceWeaponId() == test.weapon())) {
                release = time;
                moving = actor.isMovingDelivery();
                scoped = actor.isSourceManualSniperShot();
                int slot = owner.getAttackFSM().getActiveSlot();
                ammo = owner.getAttackFSM().getWeaponSlot(slot).getAmmoCurrent();
                cooldown = owner.getAttackFSM().getCooldownTimer(slot);
                break;
            }
        }
        if (hit < 0 && damage > 0) hit = time;
        if (target == test) sample = new Sample(release, hit, moving, scoped, damage, ammo, cooldown);
    }

    private static void observePreparation(MinecraftServer server) {
        PreparationGate gate = preparation;
        if (gate == null || !gate.armed || !(server.overworld().getEntity(gate.owner) instanceof UnitEntity owner)) return;
        var attack = owner.getAttackFSM();
        if (gate.ammoBefore < 0) {
            if (attack.getCurrentState() != AttackState.SNIPING) return;
            if (attack.isSniperPrepared()) {
                gate.alreadyPrepared = true;
                return;
            }
            gate.ammoBefore = attack.getWeaponSlot(gate.slot).getAmmoCurrent();
            gate.waiting = true;
            try {
                gate.expired = !gate.resume.await(7, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                gate.expired = true;
            } finally {
                gate.waiting = false;
            }
            return;
        }
        if (gate.ammoAfter < 0) {
            gate.cooldownAfter = attack.getCooldownTimer(gate.slot);
            gate.ammoAfter = attack.getWeaponSlot(gate.slot).getAmmoCurrent();
        }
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
