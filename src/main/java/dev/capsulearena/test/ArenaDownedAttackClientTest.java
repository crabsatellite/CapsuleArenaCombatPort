package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceReactionTimeline.Stage;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.util.EnumSet;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** The pilot's own unit is knocked down by a real five-contact 10001 chain.
 * Real left-mouse presses during FALLING, HELD and GETUP must not start a new
 * attack (0x6B8DE0 returns at 0x6B8E85/0x6B8E9B); after the reaction a fresh
 * press fires. Records unedited client frames of the whole sequence. */
public final class ArenaDownedAttackClientTest {
    public static final String SCENARIO = "runtime_input_downed_attack_admission";
    public static final String CLIP = "downed-attack";
    private static final EnumSet<Stage> DOWNED = EnumSet.of(Stage.FALLING, Stage.HELD, Stage.GETUP);
    private static int stage, ticks, generation, failures, ownerId = -1, pressCooldown;
    private static final EnumSet<Stage> pressedStages = EnumSet.noneOf(Stage.class);
    private static boolean stillDown, stillRecovered;
    private static int controlProjectiles, controlAmmo;
    private static volatile int strikerId = -1;
    private static volatile boolean knocked;
    private static volatile int ammoAtKnock = -1;
    private static volatile int serverRaw = 1, serverAmmo = -1, serverProjectiles, heldWhileDowned, violations;
    private static volatile Stage serverStage = Stage.DONE;
    private static volatile AttackState serverAttack = AttackState.IDLE;
    private static volatile String firstViolation = "";
    private static final Consumer<ServerTickEvent.Post> DRIVER = event -> drive(event.getServer());
    private static boolean driverRegistered;

    private ArenaDownedAttackClientTest() {}

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = failures = pressCooldown = controlProjectiles = 0;
        controlAmmo = 0;
        ownerId = strikerId = ammoAtKnock = serverAmmo = -1;
        knocked = stillDown = stillRecovered = false;
        serverRaw = 1; serverProjectiles = heldWhileDowned = violations = 0;
        serverStage = Stage.DONE; serverAttack = AttackState.IDLE; firstViolation = "";
        pressedStages.clear();
        ArenaEvidenceCapture.reset();
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return null;
        if (++ticks > 700) return fail("timeout stage=" + stage + " raw=" + serverRaw + " stage=" + serverStage);
        try {
            var owner = current();
            if (stage >= 3) ArenaEvidenceCapture.frame(CLIP);
            switch (stage) {
                case 0 -> {
                    var request = new BareMetalCombatFixturePayload("10001", "visual_boost_no_target");
                    generation = request.generation(); PacketDistributor.sendToServer(request); next(1);
                }
                case 1 -> {
                    if (owner == null || owner.getTestFixtureGeneration() != generation
                            || !owner.hasAppliedUnitDefinition() || ticks < 10) return null;
                    ownerId = owner.getId();
                    ArenaKeyboardFixture.tapSlot(1);
                    next(2);
                }
                case 2 -> {
                    if (owner == null || owner.getWeaponSlot() != 1 || ticks < 5) return null;
                    spawnStriker(mc.getSingleplayerServer());
                    next(3);
                }
                case 3 -> {
                    if (violations > 0) return fail("downed unit started a new attack: " + firstViolation);
                    if (!knocked) return null;
                    if (serverRaw == 2 && DOWNED.contains(serverStage)) {
                        boolean firstInGetup = serverStage != Stage.GETUP || !pressedStages.contains(Stage.GETUP);
                        if (--pressCooldown <= 0 && firstInGetup) {
                            ArenaRuntimeTests.pressPrimaryAttack(3);
                            pressedStages.add(serverStage);
                            pressCooldown = 6;
                            if (!stillDown) { stillDown = true; ArenaEvidenceCapture.still(CLIP + "-press-while-down"); }
                        }
                        return null;
                    }
                    if (serverRaw == 2 || owner == null || owner.isSourceKnockdownAttackBlocked()
                            || serverAttack != AttackState.IDLE) return null;
                    if (!pressedStages.containsAll(DOWNED))
                        return fail("presses did not reach every downed phase: " + pressedStages);
                    if (heldWhileDowned == 0) return fail("the server never received the downed-phase presses");
                    next(4);
                }
                case 4 -> {
                    if (ticks < 12) return null;
                    controlProjectiles = serverProjectiles; controlAmmo = serverAmmo;
                    ArenaRuntimeTests.pressPrimaryAttack(3);
                    next(5);
                }
                case 5 -> {
                    boolean fired = serverProjectiles > controlProjectiles || serverAmmo < controlAmmo
                            || serverAttack == AttackState.RANGE_ATTACK;
                    if (!fired) return ticks > 60 ? fail("the recovered unit did not fire a fresh press") : null;
                    if (!stillRecovered && ticks >= 4) { stillRecovered = true; ArenaEvidenceCapture.still(CLIP + "-recovered-shot"); }
                    if (ticks < 30) return null;
                    return finish();
                }
                default -> { return finish(); }
            }
        } catch (Throwable error) { return fail(error.toString()); }
        return null;
    }

    private static void spawnStriker(MinecraftServer server) {
        int id = ownerId;
        server.execute(() -> {
            if (!(server.overworld().getEntity(id) instanceof UnitEntity owner)) return;
            var health = owner.getAttribute(Attributes.MAX_HEALTH);
            if (health != null) health.setBaseValue(5000.0);
            owner.setHealth(5000.0f);
            UnitEntity striker = ModEntities.UNIT_ENTITY.get().create(server.overworld());
            if (striker == null) return;
            striker.setUnitId("10001");
            striker.addTag(ArenaTestFixtures.TAG);
            placeInFront(owner, striker, 3.0);
            if (server.overworld().addFreshEntity(striker)) strikerId = striker.getId();
            if (!driverRegistered) { NeoForge.EVENT_BUS.addListener(DRIVER); driverRegistered = true; }
        });
    }

    private static void placeInFront(UnitEntity owner, UnitEntity striker, double distance) {
        double yaw = Math.toRadians(owner.getYRot());
        striker.setPos(owner.getX() - Math.sin(yaw) * distance, owner.getY(), owner.getZ() + Math.cos(yaw) * distance);
        striker.setYRot(owner.getYRot() + 180.0f);
    }

    /** Server thread. Drives the striker's real melee chain and samples the
     * pilot unit; it never writes the pilot unit's state, input or clocks. */
    private static void drive(MinecraftServer server) {
        if (!(server.overworld().getEntity(ownerId) instanceof UnitEntity owner)) return;
        var striker = server.overworld().getEntity(strikerId) instanceof UnitEntity unit ? unit : null;
        int projectiles = owner.level().getEntitiesOfClass(ArenaProjectileEntity.class,
                owner.getBoundingBox().inflate(100.0), projectile -> projectile.getOwner() == owner).size();
        int ammo = owner.getAttackFSM().getWeaponSlot(1).getAmmoCurrent();
        int raw = owner.getSourceServerHurtStateRaw();
        var reaction = owner.getSourceReactionStage();
        var attack = owner.getAttackFSM().getCurrentState();
        if (!knocked && striker != null) {
            if (raw == 2) {
                knocked = true; ammoAtKnock = ammo;
                double yaw = Math.toRadians(owner.getYRot());
                striker.setPos(owner.getX() + Math.cos(yaw) * 10.0, owner.getY(), owner.getZ() + Math.sin(yaw) * 10.0);
            } else {
                placeInFront(owner, striker, 3.0);
                var strike = striker.getAttackFSM();
                if (strike.getCurrentState() == AttackState.IDLE || strike.getMeleeContinuationTicksRemaining() > 0)
                    strike.tryAttack(0);
            }
        }
        if (knocked && raw == 2 && DOWNED.contains(reaction)) {
            if (owner.isOriginalPrimaryAttackInputHeld()) heldWhileDowned++;
            if (attack == AttackState.RANGE_ATTACK || owner.getAttackFSM().hasPendingSourceOrdinaryRange()
                    || ammo < ammoAtKnock || projectiles > 0) {
                if (violations++ == 0)
                    firstViolation = reaction + " attack=" + attack + " ammo=" + ammo + "/" + ammoAtKnock
                            + " projectiles=" + projectiles;
            }
        }
        serverRaw = raw; serverStage = reaction; serverAttack = attack; serverAmmo = ammo; serverProjectiles = projectiles;
    }

    private static UnitEntity current() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity g ? g : null;
    }

    private static void next(int value) { stage = value; ticks = 0; }

    private static Integer fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[Arena downed attack] {}", message);
        return finish();
    }

    private static Integer finish() {
        ArenaRuntimeTests.releasePrimaryAttack();
        cleanup();
        if (failures == 0)
            CapsuleArena.LOGGER.info("[Arena downed attack] PASS pressedPhases={} serverHeldWhileDowned={} refused=true recoveredShot=true frames={}",
                    pressedStages, heldWhileDowned, ArenaEvidenceCapture.frames(CLIP));
        return failures;
    }

    static void cleanup() {
        if (driverRegistered) { NeoForge.EVENT_BUS.unregister(DRIVER); driverRegistered = false; }
        var server = Minecraft.getInstance().getSingleplayerServer();
        int id = strikerId;
        if (server != null && id >= 0)
            server.execute(() -> { var striker = server.overworld().getEntity(id); if (striker != null) striker.discard(); });
    }
}
