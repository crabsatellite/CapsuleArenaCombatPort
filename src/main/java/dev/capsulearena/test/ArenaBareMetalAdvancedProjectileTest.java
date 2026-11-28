package dev.capsulearena.test;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ArenaTextureManager;
import dev.capsulearena.client.renderer.ArenaProjectileRenderer;
import dev.capsulearena.client.render.TextureResolver;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/** Historical combined fixture; named missiles terminate on contact, not name-derived owner return. */
public final class ArenaBareMetalAdvancedProjectileTest {
    private static Stage stage = Stage.PREPARE_SPLIT;
    private static int stageTicks;
    private static int previousVehicleId = -1;
    private static int failures;
    private static int trackedProjectileId = -1;
    private static int targetId = -1;
    private static float targetHealthBefore;
    private static SourceMouseProfile mouse;
    private static final ArenaCameraAimFixture AIM = new ArenaCameraAimFixture();
    /** Containers one press releases: one per declared weapon node (6B1270, factory per node). */
    private static int splitContainers;

    private ArenaBareMetalAdvancedProjectileTest() {}

    public static void resetForBatch() {
        ArenaRuntimeTests.releasePrimaryAttack();ArenaMouseInputController.endDeterministicTest();
        stage=Stage.PREPARE_SPLIT;stageTicks=failures=splitContainers=0;AIM.reset();
        previousVehicleId=trackedProjectileId=targetId=-1;targetHealthBefore=0;mouse=null;
    }

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;
        if (stageTicks > 320) {
            fail("stage timed out: " + stage);
            return finish();
        }
        return switch (stage) {
            case PREPARE_SPLIT -> prepare("10043", Stage.WAIT_SPLIT_SOURCE);
            case WAIT_SPLIT_SOURCE -> waitForSource("10043", 0, Stage.ARM_SPLIT_INPUT);
            case ARM_SPLIT_INPUT -> armAttackAfterDelay(Stage.WAIT_SPLIT_PARENT);
            case WAIT_SPLIT_PARENT -> waitForSplitParent();
            case WAIT_SPLIT_CHILDREN -> waitForSplitChildren();
            case WAIT_SPLIT_RESULT -> waitForDamageThen(Stage.PREPARE_BOOMERANG);

            case PREPARE_BOOMERANG -> prepare("15017", Stage.WAIT_BOOMERANG_SOURCE);
            case WAIT_BOOMERANG_SOURCE -> waitForSource("15017", 1, Stage.ARM_BOOMERANG_INPUT);
            case ARM_BOOMERANG_INPUT -> armAttackAfterDelay(Stage.WAIT_BOOMERANG_OUTBOUND);
            case WAIT_BOOMERANG_OUTBOUND -> waitForOutbound(
                    45002, WeaponDeliveryKind.BOOMERANG_HOMING,
                    "txrs\\2954.txr", 85.0f, Stage.WAIT_BOOMERANG_RETURN);
            case WAIT_BOOMERANG_RETURN -> waitForReturn(45002, "Fxrs\\0045.zfx",
                    Stage.WAIT_BOOMERANG_REMOVAL);
            case WAIT_BOOMERANG_REMOVAL -> waitForRemoval(Stage.PREPARE_CHAIN_ARM);

            case PREPARE_CHAIN_ARM -> prepare("17025", Stage.WAIT_CHAIN_ARM_SOURCE);
            case WAIT_CHAIN_ARM_SOURCE -> waitForSource("17025", 1, Stage.ARM_CHAIN_ARM_INPUT);
            case ARM_CHAIN_ARM_INPUT -> armAttackAfterDelay(Stage.WAIT_CHAIN_ARM_OUTBOUND);
            case WAIT_CHAIN_ARM_OUTBOUND -> waitForOutbound(
                    45038, WeaponDeliveryKind.CHAIN_ARM,
                    "txrs\\2954.txr", 10.0f, Stage.WAIT_CHAIN_ARM_RETURN);
            case WAIT_CHAIN_ARM_RETURN -> waitForReturn(45038, "Fxrs\\0081.zfx",
                    Stage.WAIT_CHAIN_ARM_REMOVAL);
            case WAIT_CHAIN_ARM_REMOVAL -> waitForRemoval(Stage.COMPLETE);
            case COMPLETE -> finish();
        };
    }

    private static Integer prepare(String unitId, Stage next) {
        if (mouse == null) mouse = SourceMouseProfile.load();
        ArenaMouseInputController.beginDeterministicTest(mouse);
        ArenaRuntimeTests.releasePrimaryAttack();
        UnitEntity previous = currentMachine();
        previousVehicleId = previous == null ? -1 : previous.getId();
        trackedProjectileId = -1;
        targetId = -1;
        AIM.reset();
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload(unitId, "advanced_projectile"));
        advance(next);
        return null;
    }

    private static Integer waitForSource(String unitId, int slot, Stage next) {
        UnitEntity owner = currentMachine();
        if (owner == null || owner.getId() == previousVehicleId
                || !owner.hasAppliedUnitDefinition() || !unitId.equals(owner.getUnitId())) return null;
        Minecraft minecraft = Minecraft.getInstance();
        KeyMapping key = minecraft.options.keyHotbarSlots[slot];
        int expected = slot == 0 ? GLFW.GLFW_KEY_1 : GLFW.GLFW_KEY_2;
        if (key.getKey().getValue() != expected) {
            fail("registered hotbar slot lost physical key " + (slot + 1));
            return finish();
        }
        if (owner.getWeaponSlot() != slot) ArenaKeyboardFixture.tapSlot(slot);
        if (owner.getWeaponSlot() == slot && captureTargetBaseline(owner)) {
            advance(next);
        }
        return null;
    }

    private static boolean captureTargetBaseline(UnitEntity owner) {
        LivingEntity target = owner.level().getEntitiesOfClass(
                        LivingEntity.class, owner.getBoundingBox().inflate(128.0),
                        entity -> entity instanceof UnitEntity && entity != owner && entity.isAlive())
                .stream().findFirst().orElse(null);
        if (target != null) {
            targetId = target.getId();
            targetHealthBefore = target.getHealth();
            return true;
        }
        return false;
    }

    private static Integer armAttackAfterDelay(Stage next) {
        if (stageTicks < 20) return null;
        Minecraft minecraft = Minecraft.getInstance();
        var owner = currentMachine();
        if (owner == null || !(currentTarget() instanceof UnitEntity target)) return null;
        if (!AIM.step(owner, target.getSourceCombatOrigin(), mouse)) return null;
        CapsuleArena.LOGGER.info("[ArenaBareMetalAdvancedProjectileTest] actual-camera-aim owner={} target={} camera={} targetOrigin={} yawError={} pitchError={}",
                owner.getId(), target.getId(), minecraft.gameRenderer.getMainCamera().getPosition(),
                target.getSourceCombatOrigin(), AIM.yawError(), AIM.pitchError());
        ArenaRuntimeTests.pressPrimaryAttack();
        advance(next);
        return null;
    }

    private static Integer waitForSplitParent() {
        UnitEntity owner = currentMachine();
        if (owner == null) return null;
        // Slot 0 declares two nodes (missile_09_01, missile_10_01): one container per node.
        int expected = owner.getUnitDefinition().getSourceWeaponAttachmentNodesForSlot(0).size();
        List<ArenaProjectileEntity> parents = projectiles(45053);
        if (expected < 1 || parents.size() != expected) return null;
        ArenaRuntimeTests.releasePrimaryAttack();
        for (ArenaProjectileEntity parent : parents) {
            if (!"Fxrs\\0460.zfx".equals(parent.getMuzzleEffectPath())) {
                fail("unit 10043 container lost source 0460 muzzle ZFX path");
                return finish();
            }
        }
        splitContainers = expected;
        advance(Stage.WAIT_SPLIT_CHILDREN);
        return null;
    }

    private static Integer waitForSplitChildren() {
        List<ArenaProjectileEntity> children = projectiles(45056);
        if (children.size() != 3 * splitContainers || children.stream().anyMatch(p -> p.getClientRenderedFrames() < 1)) {
            return null;
        }
        if (!projectiles(45053).isEmpty()) {
            fail("unit 10043 container remained after spawning its source subweapon count");
            return finish();
        }
        for (ArenaProjectileEntity child : children) {
            if (child.getDeliveryKind() != WeaponDeliveryKind.HOMING_MISSILE
                    || !"txrs\\3090.txr".equals(child.getTrailTexturePath())
                    || child.getTrailSizeRaw() != 15.0f
                    || !"mdrs\\2535.mod".equals(child.getProjectileModelPath())) {
                fail("unit 10043 child lost source homing/trail identity");
                return finish();
            }
        }
        if (ArenaProjectileRenderer.renderedSourceModelDrawCount() < 1) {
            fail("unit 10043 source projectile MOD did not reach a client draw submission");
            return finish();
        }
        if (!sourceTrailTextureAvailable("txrs\\3090.txr")) {
            fail("unit 10043 source trail texture 3090 is unavailable to the live renderer");
            return finish();
        }
        advance(Stage.WAIT_SPLIT_RESULT);
        return null;
    }

    private static Integer waitForDamageThen(Stage next) {
        LivingEntity target = currentTarget();
        if (target != null && target.getHealth() < targetHealthBefore) advance(next);
        return null;
    }

    private static Integer waitForOutbound(int weaponId, WeaponDeliveryKind expectedKind,
                                           String trailPath, float trailSize, Stage next) {
        List<ArenaProjectileEntity> projectiles = projectiles(weaponId);
        if (projectiles.size() != 1) return null;
        ArenaProjectileEntity projectile = projectiles.getFirst();
        ArenaRuntimeTests.releasePrimaryAttack();
        if (projectile.getClientRenderedFrames() < 2) return null;
        if (projectile.getDeliveryKind() != expectedKind
                || !trailPath.equals(projectile.getTrailTexturePath())
                || projectile.getTrailSizeRaw() != trailSize
                || !expectedModelPath(weaponId).equals(projectile.getProjectileModelPath())) {
            fail("source return projectile lost delivery/trail identity for weapon " + weaponId);
            return finish();
        }
        if (ArenaProjectileRenderer.renderedSourceModelDrawCount() < 1) {
            fail("source projectile MOD did not reach a client draw submission for weapon " + weaponId);
            return finish();
        }
        if (!sourceTrailTextureAvailable(trailPath)) {
            fail("source trail texture is unavailable to the live renderer: " + trailPath);
            return finish();
        }
        trackedProjectileId = projectile.getId();
        advance(next);
        return null;
    }

    private static Integer waitForReturn(int weaponId, String impactPath, Stage next) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!(minecraft.level.getEntity(trackedProjectileId) instanceof ArenaProjectileEntity projectile)) {
            return null;
        }
        LivingEntity target = currentTarget();
        if (target == null || target.getHealth() >= targetHealthBefore || projectile.isMovingDelivery()) {
            return null;
        }
        if(projectile.isReturning()){fail("ordinary named missile installed unsupported owner return");return finish();}
        if (projectile.getSourceWeaponId() != weaponId
                || !impactPath.equals(projectile.getImpactEffectPath())
                || projectile.getImpactTargetId() != targetId) {
            fail("return projectile lost source impact/target identity for weapon " + weaponId);
            return finish();
        }
        advance(next);
        return null;
    }

    private static Integer waitForRemoval(Stage next) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level.getEntity(trackedProjectileId) == null) advance(next);
        return null;
    }

    private static List<ArenaProjectileEntity> projectiles(int sourceWeaponId) {
        UnitEntity owner = currentMachine();
        if (owner == null) return List.of();
        return owner.level().getEntitiesOfClass(
                ArenaProjectileEntity.class, owner.getBoundingBox().inflate(128.0),
                projectile -> projectile.getSourceWeaponId() == sourceWeaponId);
    }

    private static LivingEntity currentTarget() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.level != null && minecraft.level.getEntity(targetId) instanceof LivingEntity living
                ? living : null;
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static boolean sourceTrailTextureAvailable(String sourcePath) {
        var texture = TextureResolver.resolve(sourcePath);
        return texture != null && ArenaTextureManager.ensureRegisteredIfAvailable(texture);
    }

    private static String expectedModelPath(int weaponId) {
        return switch (weaponId) {
            case 45002 -> "mdrs\\2226.mod";
            case 45038 -> "mdrs\\2783.mod";
            default -> "";
        };
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalAdvancedProjectileTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalAdvancedProjectileTest] {}", message);
    }

    private static Integer finish() {
        ArenaRuntimeTests.releasePrimaryAttack();
        ArenaMouseInputController.endDeterministicTest();
        if (failures == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalAdvancedProjectileTest] PASS physical key split/boomerang/chain delivery, source models, and trails");
        }
        return failures;
    }

    private enum Stage {
        PREPARE_SPLIT, WAIT_SPLIT_SOURCE, ARM_SPLIT_INPUT, WAIT_SPLIT_PARENT,
        WAIT_SPLIT_CHILDREN, WAIT_SPLIT_RESULT,
        PREPARE_BOOMERANG, WAIT_BOOMERANG_SOURCE, ARM_BOOMERANG_INPUT,
        WAIT_BOOMERANG_OUTBOUND, WAIT_BOOMERANG_RETURN, WAIT_BOOMERANG_REMOVAL,
        PREPARE_CHAIN_ARM, WAIT_CHAIN_ARM_SOURCE, ARM_CHAIN_ARM_INPUT,
        WAIT_CHAIN_ARM_OUTBOUND, WAIT_CHAIN_ARM_RETURN, WAIT_CHAIN_ARM_REMOVAL,
        COMPLETE
    }
}
