package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.network.PacketDistributor;

/** Unit 17025's key-2 chain arm on a real left-mouse press: the struck unit
 * enters SuperBoost (status 59020, Feature 33) and is dragged toward the pilot.
 * Records unedited client frames of the whole sequence. */
public final class ArenaChainPullClientTest {
    public static final String SCENARIO = "runtime_input_chain_arm_pull";
    /** The pilot's own unit is the one dragged, by an unpiloted 17025. */
    public static final String RIDER_SCENARIO = "runtime_input_chain_arm_pulled_rider";
    public static final String CLIP = "chain-arm-pull";
    public static final String RIDER_CLIP = "chain-arm-pulled-rider";
    private static boolean rider;
    private static final double TARGET_DISTANCE = 12.0;
    private static int stage, ticks, generation, failures, ownerId = -1, dragTicks, gripDraws, gripTick = -1;
    private static volatile int targetId = -1;
    private static double startDistance, endDistance;
    private static boolean stillDrag;

    private ArenaChainPullClientTest() {}

    public static void resetForBatch(String scenario) {
        rider = RIDER_SCENARIO.equals(scenario);
        stage = ticks = generation = failures = dragTicks = gripDraws = 0;
        ownerId = targetId = gripTick = -1;
        dev.capsulearena.client.renderer.SourcePullGripRenderer.clearObservations();
        startDistance = endDistance = 0;
        stillDrag = false;
        ArenaEvidenceCapture.reset();
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return null;
        if (++ticks > 400) return fail("timeout stage=" + stage);
        try {
            var owner = current();
            if (stage >= 3) ArenaEvidenceCapture.frame(clip());
            switch (stage) {
                case 0 -> {
                    var request = new BareMetalCombatFixturePayload(rider ? "10001" : "17025", "visual_boost_no_target");
                    generation = request.generation(); PacketDistributor.sendToServer(request); next(1);
                }
                case 1 -> {
                    if (owner == null || owner.getTestFixtureGeneration() != generation
                            || !owner.hasAppliedUnitDefinition() || ticks < 10) return null;
                    ownerId = owner.getId();
                    if (!rider) ArenaKeyboardFixture.tapSlot(1);
                    next(2);
                }
                case 2 -> {
                    if (owner == null || (!rider && owner.getWeaponSlot() != 1) || ticks < 5) return null;
                    spawnTarget(mc.getSingleplayerServer());
                    next(3);
                }
                case 3 -> {
                    if (owner == null || !(mc.level.getEntity(targetId) instanceof UnitEntity target)
                            || !target.hasAppliedUnitDefinition() || ticks < 20) return null;
                    startDistance = owner.position().distanceTo(target.position());
                    if (rider) fireFromTarget(mc.getSingleplayerServer());
                    else ArenaRuntimeTests.pressPrimaryAttack(3);
                    next(4);
                }
                case 4 -> {
                    if (owner == null || !(mc.level.getEntity(targetId) instanceof UnitEntity target)) return null;
                    UnitEntity dragged = rider ? owner : target;
                    int puller = rider ? targetId : ownerId;
                    boolean drag = dragged.isClientPullPresented();
                    if (drag) {
                        dragTicks++;
                        if (dragged.getClientPullAttackerId() != puller || dragged.getClientPullWeaponId() != 45038)
                            return fail("the drag must name the 17025 and weapon 45038");
                        if (!stillDrag && dragTicks == 3) { stillDrag = true; ArenaEvidenceCapture.still(clip() + "-drag"); }
                        String grip = checkGrip(dragged, rider ? target : owner);
                        if (grip != null) return fail(grip);
                    } else if (dragTicks > 0) {
                        endDistance = owner.position().distanceTo(target.position());
                        next(5);
                    } else if (ticks > 120) return fail("the struck unit was never dragged");
                }
                case 5 -> {
                    if (ticks < 30) return null;
                    if (!(mc.level.getEntity(targetId) instanceof UnitEntity target)) return fail("target vanished");
                    double settled = owner.position().distanceTo(target.position());
                    ArenaEvidenceCapture.still(clip() + "-after");
                    if (settled > startDistance - 6.0)
                        return fail("the drag must bring the unit toward the pilot: " + startDistance + " -> " + settled);
                    if (gripDraws == 0) return fail("the weapon's grip model was never drawn on the dragged unit");
                    return finish(settled);
                }
                default -> { return finish(0); }
            }
        } catch (Throwable error) { return fail(error.toString()); }
        return null;
    }

    private static void spawnTarget(net.minecraft.server.MinecraftServer server) {
        int id = ownerId;
        server.execute(() -> {
            if (!(server.overworld().getEntity(id) instanceof UnitEntity owner)) return;
            UnitEntity target = ModEntities.UNIT_ENTITY.get().create(server.overworld());
            if (target == null) return;
            double yaw = Math.toRadians(owner.getYRot());
            target.setPos(owner.getX() - Math.sin(yaw) * TARGET_DISTANCE, owner.getY(), owner.getZ() + Math.cos(yaw) * TARGET_DISTANCE);
            target.setYRot(owner.getYRot() + 180.0f);
            target.setUnitId(rider ? "17025" : "10001");
            target.setNoAi(true);
            target.addTag(ArenaTestFixtures.TAG);
            if (server.overworld().addFreshEntity(target)) {
                var health = target.getAttribute(Attributes.MAX_HEALTH);
                if (health != null) health.setBaseValue(5000.0);
                target.setHealth(5000.0f);
                targetId = target.getId();
            }
        });
    }

    /** Server thread: the unpiloted 17025 fires its key-2 chain arm straight at the pilot. */
    private static void fireFromTarget(net.minecraft.server.MinecraftServer server) {
        int id = targetId;
        server.execute(() -> {
            if (!(server.overworld().getEntity(id) instanceof UnitEntity attacker)) return;
            attacker.setWeaponSlot(1);
            attacker.getAttackFSM().tryAttack(1);
        });
    }

    /** The grip must sit on the dragged unit's collision sphere, on the attacker's side, facing it. */
    private static String checkGrip(UnitEntity dragged, UnitEntity attacker) {
        var draw = dev.capsulearena.client.renderer.SourcePullGripRenderer.lastDraw(dragged.getId());
        if (draw == null || draw.tick() == gripTick) return null;
        gripTick = draw.tick();
        if (draw.weaponId() != 45038) return "the grip must belong to weapon 45038: " + draw.weaponId();
        var profile = dragged.getUnitDefinition().getSourceMovementProfile();
        double scale = dragged.getSourceModelBaseScaleRaw() / 40.0;
        double horizontal = Math.hypot(draw.offset().x, draw.offset().z);
        double step = draw.tickStep() / 3.0;
        if (Math.abs(horizontal - (profile.unitExtentRaw31E() * scale - step)) > 1.0e-4
                || Math.abs(draw.offset().y - profile.unitCollisionCenterYRaw322() * scale) > 1.0e-4)
            return "the grip must sit on the collision sphere, one step behind: " + draw.offset();
        var toward = attacker.position().subtract(dragged.position()).multiply(1, 0, 1).normalize();
        if (draw.facing().dot(toward) < 0.99) return "the grip must face the attacker: " + draw.facing();
        gripDraws++;
        return null;
    }

    private static String clip() { return rider ? RIDER_CLIP : CLIP; }

    private static UnitEntity current() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity g ? g : null;
    }
    private static void next(int value) { stage = value; ticks = 0; }
    private static Integer fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[Arena chain pull] {}", message);
        return finish(0);
    }
    private static Integer finish(double settled) {
        ArenaRuntimeTests.releasePrimaryAttack();
        CapsuleArena.LOGGER.info("[Arena chain pull] grip skipped frames {}",
                dev.capsulearena.client.renderer.SourcePullGripRenderer.skippedFrames());
        cleanup();
        if (failures == 0)
            CapsuleArena.LOGGER.info("[Arena chain pull] PASS dragTicks={} gripDraws={} distance {} -> {} (drag end {}) frames={}",
                    dragTicks, gripDraws, String.format("%.2f", startDistance), String.format("%.2f", settled),
                    String.format("%.2f", endDistance), ArenaEvidenceCapture.frames(clip()));
        return failures;
    }
    static void cleanup() {
        var server = Minecraft.getInstance().getSingleplayerServer();
        int id = targetId;
        if (server != null && id >= 0)
            server.execute(() -> { var target = server.overworld().getEntity(id); if (target != null) target.discard(); });
    }
}
