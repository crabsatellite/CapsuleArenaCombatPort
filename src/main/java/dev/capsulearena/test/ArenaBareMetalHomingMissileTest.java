package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.ArenaProjectileRenderer;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.combat.ArenaCombatSpatialAdapter;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Physical key-3 source homing initializer trace in an integrated client. */
public final class ArenaBareMetalHomingMissileTest {
    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static int projectileId = -1;
    private static int targetId = -1;
    private static float targetHealthBefore;
    private static Vec3 lastPosition;
    private static Vec3 initialPosition;
    private static int movementSamples;
    private static int changedPositionSamples;
    private static CompletableFuture<Void> targetArrangement;

    private static boolean unlockedOffAxis() {
        return Boolean.getBoolean("capsulearena.tests.unlockedHoming");
    }

    private ArenaBareMetalHomingMissileTest() {}

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;
        if (stageTicks > 300) {
            fail("stage timed out: " + stage);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                PacketDistributor.sendToServer(
                        new BareMetalCombatFixturePayload("17008", "homing_missile"));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> {
                UnitEntity entity = currentMachine();
                if (entity != null && "17008".equals(entity.getUnitId())) {
                    minecraft.player.setYRot(0.0f);
                    minecraft.player.setXRot(0.0f);
                    entity.setYRot(0.0f);
                    pressOriginalKey3();
                    advance(Stage.WAIT_SLOT);
                }
                yield null;
            }
            case WAIT_SLOT -> {
                UnitEntity entity = currentMachine();
                if (entity != null && entity.getWeaponSlot() == 2) advance(Stage.ARM_INPUT);
                yield null;
            }
            case ARM_INPUT -> {
                if (unlockedOffAxis() && !arrangeOffAxisTarget(minecraft)) yield null;
                if (stageTicks >= 20) {
                    if (unlockedOffAxis() && minecraft.options.keyUse.isDown()) {
                        fail("off-axis homing probe must leave right-click released");
                        yield finish();
                    }
                    ArenaRuntimeTests.pressPrimaryAttack();
                    advance(Stage.WAIT_PROJECTILE);
                }
                yield null;
            }
            case WAIT_PROJECTILE -> waitForProjectile();
            case SAMPLE_MOVEMENT -> sampleMovement();
            case WAIT_IMPACT -> waitForImpact();
            case WAIT_REMOVAL -> waitForRemoval();
            case COMPLETE -> finish();
        };
    }

    private static boolean arrangeOffAxisTarget(Minecraft minecraft) {
        UnitEntity owner = currentMachine();
        if (owner == null) return false;
        if (targetArrangement == null) {
            var targets = owner.level().getEntitiesOfClass(UnitEntity.class, owner.getBoundingBox().inflate(100),
                    target -> target != owner && target.isAlive());
            if (targets.size() != 1) return false;
            targetId = targets.getFirst().getId();
            targetArrangement = placeOffAxisTarget(minecraft, owner.getId(), targetId, 45);
        }
        if (!targetArrangement.isDone()) return false;
        targetArrangement.join();
        return owner.level().getEntity(targetId) instanceof UnitEntity placed
                && Math.abs(placed.getX() - owner.getX()) > 8;
    }

    static CompletableFuture<Void> placeOffAxisTarget(Minecraft minecraft, int ownerId, int victimId, double forward) {
        var server = minecraft.getSingleplayerServer();
        var playerId = minecraft.player.getUUID();
        var completed = new CompletableFuture<Void>();
        server.execute(() -> {
            try {
                var level = server.getPlayerList().getPlayer(playerId).serverLevel();
                if (!(level.getEntity(victimId) instanceof UnitEntity victim)
                        || !(level.getEntity(ownerId) instanceof UnitEntity source))
                    throw new IllegalStateException("off-axis fixture entities missing");
                victim.setPos(source.getX() + 9, victim.getY(), source.getZ() + forward);
                completed.complete(null);
            } catch (RuntimeException error) {
                completed.completeExceptionally(error);
            }
        });
        return completed;
    }

    private static Integer waitForProjectile() {
        List<ArenaProjectileEntity> projectiles = currentProjectiles();
        if (!projectiles.isEmpty()) {
            ArenaProjectileEntity projectile = projectiles.getFirst();
            projectileId = projectile.getId();
            lastPosition = projectile.position();
            initialPosition = lastPosition;
            UnitEntity owner = currentMachine();
            if (owner == null || owner.level() == null) return null;
            LivingEntity target = owner.level().getEntitiesOfClass(
                            LivingEntity.class, owner.getBoundingBox().inflate(128.0),
                            entity -> entity instanceof UnitEntity
                                    && entity != owner && entity.isAlive())
                    .stream().findFirst().orElse(null);
            if (target == null) return null;
            targetId = target.getId();
            targetHealthBefore = target.getHealth();
            if (projectile.getSourceWeaponId() != 41151
                    || projectile.getDeliveryKind() != WeaponDeliveryKind.HOMING_MISSILE) {
                fail("moving client projectile lost 41151 homing identity");
                return finish();
            }
            float expectedSpeed = ArenaCombatSpatialAdapter.toMinecraftProjectileSpeed(45);
            if (Math.abs(projectile.getDeltaMovement().length() - expectedSpeed) > 0.001) {
                fail("weapon 41151 velocity mismatch: expected=" + expectedSpeed
                        + " actual=" + projectile.getDeltaMovement().length());
                return finish();
            }
            if (projectile.getClientRenderedFrames() < 1
                    || ArenaProjectileRenderer.renderedSourceModelDrawCount() < 1) return null;
            if (unlockedOffAxis() && projectile.getSourceFunnelTargetId() != targetId) {
                fail("off-axis projectile target=" + projectile.getSourceFunnelTargetId()
                        + " expected=" + targetId + " right-click=" + Minecraft.getInstance().options.keyUse.isDown());
                return finish();
            }
            if (!"mdrs\\1310.mod".equals(projectile.getProjectileModelPath())) {
                fail("homing projectile lost or did not draw source MOD 1310");
                return finish();
            }
            if (!owner.getLastWeaponSoundId().equals((ContentIdentity.root()+".sfx.0160"))
                    || owner.getWeaponSoundSequence() < 1) return null;
            advance(Stage.SAMPLE_MOVEMENT);
        }
        return null;
    }

    private static Integer sampleMovement() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        if (!(minecraft.level.getEntity(projectileId) instanceof ArenaProjectileEntity projectile)) {
            fail("homing projectile disappeared before movement sampling completed");
            return finish();
        }
        if (projectile.position().distanceToSqr(lastPosition) > 0.0001) {
            changedPositionSamples++;
        }
        lastPosition = projectile.position();
        movementSamples++;
        if (movementSamples >= 5) {
            if (unlockedOffAxis() && Math.abs(lastPosition.x - initialPosition.x) < 0.5) {
                fail("off-axis missile did not bend towards its synchronized target");
                return finish();
            }
            if (changedPositionSamples < 2
                    || projectile.position().distanceToSqr(initialPosition) < 0.25) {
                fail("homing projectile did not produce a sustained synchronized movement trace");
                return finish();
            }
            advance(Stage.WAIT_IMPACT);
        }
        return null;
    }

    private static Integer waitForImpact() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        Entity target = minecraft.level.getEntity(targetId);
        Entity projectileEntity = minecraft.level.getEntity(projectileId);
        if (target instanceof LivingEntity living
                && projectileEntity instanceof ArenaProjectileEntity projectile
                && projectile.getImpactTargetId() == targetId
                && living.getHealth() < targetHealthBefore) {
            var impact = dev.capsulearena.vfx.ArenaEffectManager.getInstance()
                    .getEffect(projectile.getClientImpactEffectId());
            if (impact == null || !impact.def.sourcePath.endsWith("0045.zfx")) return null;
            if (unlockedOffAxis()) ArenaEvidenceCapture.still("unlocked-homing-impact");
            advance(Stage.WAIT_REMOVAL);
        }
        return null;
    }

    private static Integer waitForRemoval() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null && minecraft.level.getEntity(projectileId) == null) {
            advance(Stage.COMPLETE);
        }
        return null;
    }

    private static List<ArenaProjectileEntity> currentProjectiles() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity entity = currentMachine();
        if (minecraft.level == null || entity == null) return List.of();
        return minecraft.level.getEntitiesOfClass(
                ArenaProjectileEntity.class, entity.getBoundingBox().inflate(128.0),
                projectile -> projectile.getSourceWeaponId() == 41151);
    }

    private static void pressOriginalKey3() {
        Minecraft minecraft = Minecraft.getInstance();
        KeyMapping key3 = minecraft.options.keyHotbarSlots[2];
        if (key3.getKey().getValue() != GLFW.GLFW_KEY_3) {
            fail("registered hotbar slot 3 is not physical key 3");
            return;
        }
        KeyMapping.click(key3.getKey());
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalHomingMissileTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalHomingMissileTest] {}", message);
    }

    private static Integer finish() {
        if (failures == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHomingMissileTest] PASS physical key 3 homing SpeedRate45*3/40=3.375 source-model movement and impact");
        }
        return failures;
    }

    private enum Stage { PREPARE, WAIT_SOURCE, WAIT_SLOT, ARM_INPUT, WAIT_PROJECTILE, SAMPLE_MOVEMENT, WAIT_IMPACT, WAIT_REMOVAL, COMPLETE }
}
