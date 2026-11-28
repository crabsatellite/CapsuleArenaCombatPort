package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.combat.ArenaCombatSpatialAdapter;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/** Physical key-3 trace for the explicitly unresolved straight physical delivery adapter. */
public final class ArenaBareMetalPhysicalProjectileTest {
    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static int projectileId = -1;
    private static int previousVehicleId = -1;
    private static int targetId = -1;
    private static float targetHealthBefore;
    private static Vec3 initialPosition;
    private static Vec3 lastPosition;
    private static int changedPositionSamples;

    private ArenaBareMetalPhysicalProjectileTest() {}

    static void resetForBatch() {
        stage = Stage.PREPARE;
        stageTicks = 0;
        failures = 0;
        projectileId = -1;
        previousVehicleId = -1;
        targetId = -1;
        targetHealthBefore = 0.0f;
        initialPosition = null;
        lastPosition = null;
        changedPositionSamples = 0;
    }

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
                UnitEntity previous = currentMachine();
                previousVehicleId = previous != null ? previous.getId() : -1;
                PacketDistributor.sendToServer(
                        new BareMetalCombatFixturePayload(
                                "10022", customAttackMode()
                                        ? "custom_attack" : "physical_projectile"));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> waitForSource();
            case WAIT_SLOT -> waitForSlot();
            case ARM_INPUT -> armInput();
            case WAIT_PROJECTILE -> waitForProjectile();
            case SAMPLE_MOVEMENT -> sampleMovement();
            case WAIT_IMPACT -> waitForImpact();
            case WAIT_REMOVAL -> waitForRemoval();
            case COMPLETE -> finish();
        };
    }

    private static Integer waitForSource() {
        UnitEntity entity = currentMachine();
        if (entity != null && entity.getId() != previousVehicleId
                && "10022".equals(entity.getUnitId())) {
            if (customAttackMode()
                    && !entity.getSourceCustomMovementSkillIds().equals(
                            List.of(30329, 30533))) {
                return null;
            }
            Minecraft minecraft = Minecraft.getInstance();
            LivingEntity target = entity.level().getEntitiesOfClass(
                            LivingEntity.class, entity.getBoundingBox().inflate(128.0),
                            candidate -> candidate instanceof UnitEntity
                                    && candidate != entity && candidate.isAlive())
                    .stream().findFirst().orElse(null);
            if (target == null) return null;
            targetId = target.getId();
            targetHealthBefore = target.getHealth();
            Vec3 aimDelta = target.getBoundingBox().getCenter().subtract(entity.getEyePosition());
            double horizontal = Math.sqrt(aimDelta.x * aimDelta.x + aimDelta.z * aimDelta.z);
            float yaw = (float) Math.toDegrees(Math.atan2(-aimDelta.x, aimDelta.z));
            float pitch = (float) Math.toDegrees(-Math.atan2(aimDelta.y, horizontal));
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalPhysicalProjectileTest] aim owner={} eye={} target={} center={} yaw={} pitch={}",
                    entity.getId(), entity.getEyePosition(), target.getId(),
                    target.getBoundingBox().getCenter(), yaw, pitch);
            minecraft.player.setYRot(yaw);
            minecraft.player.setXRot(pitch);
            entity.setYRot(yaw);
            entity.setXRot(pitch);
            KeyMapping key3 = minecraft.options.keyHotbarSlots[2];
            if (key3.getKey().getValue() != GLFW.GLFW_KEY_3) {
                fail("registered source weapon slot 3 is not physical key 3");
                return finish();
            }
            KeyMapping.click(key3.getKey());
            minecraft.options.keyUse.setDown(true);
            advance(Stage.WAIT_SLOT);
        }
        return null;
    }

    private static Integer waitForSlot() {
        UnitEntity entity = currentMachine();
        if (entity != null && entity.getWeaponSlot() == 2
                && entity.getLockedTargetId() >= 0) {
            targetId = entity.getLockedTargetId();
            if (entity.level().getEntity(targetId) instanceof LivingEntity target) {
                targetHealthBefore = target.getHealth();
                advance(Stage.ARM_INPUT);
            }
        }
        return null;
    }

    private static Integer armInput() {
        if (stageTicks >= 20) {
            ArenaRuntimeTests.pressPrimaryAttack();
            advance(Stage.WAIT_PROJECTILE);
        }
        return null;
    }

    private static Integer waitForProjectile() {
        List<ArenaProjectileEntity> projectiles = currentProjectiles();
        if (projectiles.isEmpty()) return null;
        ArenaProjectileEntity projectile = projectiles.getFirst();
        UnitEntity owner = currentMachine();
        if (owner == null) return null;
        projectileId = projectile.getId();
        initialPosition = projectile.position();
        lastPosition = initialPosition;
        if (projectile.getDeliveryKind() != WeaponDeliveryKind.LINEAR_UNGUIDED_PROJECTILE) {
            fail("weapon 40006 lost source CMissile linear-unguided identity");
            return finish();
        }
        int expectedAddRaw = customAttackMode() ? 60 : 0;
        float expectedSpeed = ArenaCombatSpatialAdapter
                .toMinecraftProjectileSpeedWithAddition(60, expectedAddRaw);
        if (!projectile.hasSourceMotionSnapshot()) {
            fail("physical projectile reached client without uncapped source motion snapshot");
            return finish();
        }
        if (projectile.getBaseSpeedRateRaw() != 60
                || projectile.getDynamicSpeedAddRaw() != expectedAddRaw
                || projectile.getEffectiveSpeedRateRaw() != 60 + expectedAddRaw) {
            fail("weapon 40006 source speed telemetry mismatch: base="
                    + projectile.getBaseSpeedRateRaw() + " add="
                    + projectile.getDynamicSpeedAddRaw() + " effective="
                    + projectile.getEffectiveSpeedRateRaw());
            return finish();
        }
        if (Math.abs(projectile.getDeltaMovement().length() - expectedSpeed) > 0.001) {
            fail("weapon 40006 velocity mismatch: expected=" + expectedSpeed
                    + " actual=" + projectile.getDeltaMovement().length());
            return finish();
        }
        if (customAttackMode()) {
            var sourceSlot = owner.getAttackFSM().getWeaponSlot(2);
            float basePlayback = sourceSlot.getSourceAnimationPlaybackRate("range_fire");
            float expectedPlayback = owner.getSourceAttackSkillModifiers(2)
                    .effectiveOrdinaryPlaybackRate(basePlayback, 1.05f);
            if (Math.abs(owner.getSourceCombatAnimationPlaybackRate()
                    - expectedPlayback) > 0.0001f) {
                fail("custom option 3663017 C98 playback mismatch: expected="
                        + expectedPlayback + " actual="
                        + owner.getSourceCombatAnimationPlaybackRate());
                return finish();
            }
        }
        if (!owner.getLastWeaponSoundId().equals((ContentIdentity.root()+".sfx.0160"))) return null;
        advance(Stage.SAMPLE_MOVEMENT);
        return null;
    }

    private static Integer sampleMovement() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!(minecraft.level.getEntity(projectileId) instanceof ArenaProjectileEntity projectile)) {
            fail("physical projectile disappeared before synchronized movement sampling");
            return finish();
        }
        if (projectile.position().distanceToSqr(lastPosition) > 0.0001) changedPositionSamples++;
        if (projectile.getImpactTargetId() == -1 && projectile.isMovingDelivery()) {
            float expectedSpeed = ArenaCombatSpatialAdapter.toMinecraftProjectileSpeedWithAddition(
                    60, customAttackMode() ? 60 : 0);
            if (Math.abs(projectile.getDeltaMovement().length() - expectedSpeed) > 0.001) {
                fail("later motion packet clamped source velocity during flight");
                return finish();
            }
        }
        lastPosition = projectile.position();
        if (stageTicks >= 5) {
            if (changedPositionSamples < 2
                    || projectile.position().distanceToSqr(initialPosition) < 0.25) {
                fail("physical projectile did not produce sustained world movement");
                return finish();
            }
            advance(Stage.WAIT_IMPACT);
        }
        return null;
    }

    private static Integer waitForImpact() {
        Minecraft minecraft = Minecraft.getInstance();
        Entity target = minecraft.level.getEntity(targetId);
        Entity projectileEntity = minecraft.level.getEntity(projectileId);
        if (target instanceof LivingEntity living
                && projectileEntity instanceof ArenaProjectileEntity projectile
                && projectile.getImpactTargetId() == targetId
                && living.getHealth() < targetHealthBefore) {
            var impact = dev.capsulearena.vfx.ArenaEffectManager.getInstance()
                    .getEffect(projectile.getClientImpactEffectId());
            if (impact == null || !impact.def.sourcePath.endsWith("0045.zfx")) return null;
            advance(Stage.WAIT_REMOVAL);
        }
        return null;
    }

    private static Integer waitForRemoval() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level.getEntity(projectileId) == null) advance(Stage.COMPLETE);
        return null;
    }

    private static List<ArenaProjectileEntity> currentProjectiles() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity owner = currentMachine();
        if (owner == null) return List.of();
        return minecraft.level.getEntitiesOfClass(
                ArenaProjectileEntity.class, owner.getBoundingBox().inflate(128.0),
                projectile -> projectile.getSourceWeaponId() == 40006);
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalPhysicalProjectileTest] stage={}", next);
    }

    private static boolean customAttackMode() {
        return "runtime_input_custom_attack".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalPhysicalProjectileTest] {}", message);
    }

    private static Integer finish() {
        Minecraft.getInstance().options.keyUse.setDown(false);
        if (failures == 0) {
            CapsuleArena.LOGGER.info(customAttackMode()
                    ? "[ArenaBareMetalPhysicalProjectileTest] PASS key3 custom option 3663019 CEC+60: (SpeedRate60+60)*3/40=9.0 synchronized movement/impact/source VFX"
                    : "[ArenaBareMetalPhysicalProjectileTest] PASS key3 physical SpeedRate60*3/40=4.5 movement/impact/source VFX");
        }
        return failures;
    }

    private enum Stage {
        PREPARE, WAIT_SOURCE, WAIT_SLOT, ARM_INPUT, WAIT_PROJECTILE,
        SAMPLE_MOVEMENT, WAIT_IMPACT, WAIT_REMOVAL, COMPLETE
    }
}
