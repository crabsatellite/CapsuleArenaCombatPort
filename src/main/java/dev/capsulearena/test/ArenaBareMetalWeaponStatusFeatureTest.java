package dev.capsulearena.test;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.SourceStealthRuntime;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

/** Actual-client key/network regression for current combo-zero weapon status producers. */
public final class ArenaBareMetalWeaponStatusFeatureTest {
    public static final String SCENARIO = "runtime_input_weapon_status_features";

    private static Stage stage = Stage.PREPARE_BOOSTER;
    private static int stageTicks;
    private static int failures;
    private static int attackBefore;
    private static int defenseBefore;
    private static int soundSequenceBefore;
    private static String expectedAnimationId = "";
    private static boolean renderedExpectedAnimation;
    private static int maximumProjectileCount;

    private ArenaBareMetalWeaponStatusFeatureTest() {}

    public static void resetForBatch() {
        stage = Stage.PREPARE_BOOSTER;
        stageTicks = 0;
        failures = 0;
        attackBefore = 0;
        defenseBefore = 0;
        soundSequenceBefore = 0;
        expectedAnimationId = "";
        renderedExpectedAnimation = false;
        maximumProjectileCount = 0;
    }

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;
        UnitEntity owner = currentMachine();
        if (owner != null) {
            maximumProjectileCount = Math.max(maximumProjectileCount,
                    owner.level().getEntitiesOfClass(
                            ArenaProjectileEntity.class,
                            owner.getBoundingBox().inflate(80.0),
                            projectile -> projectile.getOwner() == owner).size());
            var rendered = UnitMeshRenderer.lastRenderedAnimation(owner.getId());
            renderedExpectedAnimation |= rendered != null
                    && !expectedAnimationId.isBlank()
                    && rendered.getPath().endsWith(expectedAnimationId + ".ani");
        }
        if (stageTicks > 300) {
            fail("stage timed out: " + stage);
            return finish();
        }
        return switch (stage) {
            case PREPARE_BOOSTER -> prepare("10212", Stage.WAIT_BOOSTER);
            case WAIT_BOOSTER -> waitForUnit("10212", 28894, 59036, Stage.FIRE_BOOSTER);
            case FIRE_BOOSTER -> fireCurrent();
            case VERIFY_BOOSTER -> verifyBooster();
            case PREPARE_UMBRELLA -> prepare("24430", Stage.WAIT_UMBRELLA);
            case WAIT_UMBRELLA -> waitForUnit("24430", 29176, 59039, Stage.FIRE_UMBRELLA);
            case FIRE_UMBRELLA -> fireCurrent();
            case VERIFY_UMBRELLA -> verifyUmbrella();
            case COMPLETE -> finish();
        };
    }

    private static Integer prepare(String unitId, Stage next) {
        Minecraft.getInstance().options.keyAttack.setDown(false);
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload(unitId, "weapon_status_feature"));
        advance(next);
        return null;
    }

    private static Integer waitForUnit(
            String unitId, int weaponId, int statusId, Stage next) {
        UnitEntity owner = currentMachine();
        if (owner == null || !unitId.equals(owner.getUnitId()) || stageTicks < 20) return null;
        ArenaKeyboardFixture.tapSlot(2);
        if (owner.getWeaponSlot() != 2) return null;
        var slot = owner.getAttackFSM().getWeaponSlot(2);
        if (slot == null || slot.getSourceWeaponId() != weaponId
                || slot.getDeliveryKind() != WeaponDeliveryKind.WEAPON_STATUS_FEATURE
                || slot.getSourceProfile().specialFeatureId() != statusId) {
            fail("source weapon-status binding mismatch unit=" + unitId
                    + " weapon=" + (slot != null ? slot.getSourceWeaponId() : -1)
                    + " status=" + (slot != null
                    ? slot.getSourceProfile().specialFeatureId() : -1));
            return finish();
        }
        if (slot.getAmmoCurrent() != 1 || slot.getAmmoMax() != 1) {
            fail("weapon status fixture did not start with literal 1/1 ammo");
            return finish();
        }
        attackBefore = owner.getUnitAttack();
        defenseBefore = owner.getUnitDefense();
        soundSequenceBefore = owner.getWeaponSoundSequence();
        expectedAnimationId = java.util.Objects.toString(
                slot.getAnimationId("range_fire"), "");
        renderedExpectedAnimation = false;
        advance(next);
        return null;
    }

    private static Integer fireCurrent() {
        if (stageTicks < 4) return null;
        ArenaRuntimeTests.pressPrimaryAttack();
        advance(stage == Stage.FIRE_BOOSTER
                ? Stage.VERIFY_BOOSTER : Stage.VERIFY_UMBRELLA);
        return null;
    }

    private static Integer verifyBooster() {
        UnitEntity owner = currentMachine();
        if (owner == null || !owner.getSourceCombatItemStatusIds().equals(
                java.util.List.of(59036))) return null;
        if (!renderedExpectedAnimation && stageTicks < 80) return null;
        if (!renderedExpectedAnimation) {
            fail("28894 literal attack animation was never rendered");
            return finish();
        }
        if (owner.getSourceCombatItemStatusTicks() <= 0
                || owner.getSourceCombatItemStatusTicks() > 140) {
            fail("59036 synchronized duration escaped 1..140 ticks: "
                    + owner.getSourceCombatItemStatusTicks());
            return finish();
        }
        if (!verifySharedResult(owner, 28894)) return finish();
        var profile = dev.capsulearena.combat.SourceCombatItemRegistry.getStatusProfile(59036);
        if (profile == null || profile.moveLevelDelta() != 10
                || profile.dashLevelDelta() != 10
                || profile.quickStepLevelDelta() != 10
                || profile.motiveLevelDelta() != 10
                || Float.floatToRawIntBits(profile.boostIncreaseRateRaw())
                != Float.floatToRawIntBits(2.0f)
                || profile.boostPowerRaw() != 100) {
            fail("59036 live client registry lost its literal movement/boost profile");
            return finish();
        }
        advance(Stage.PREPARE_UMBRELLA);
        return null;
    }

    private static Integer verifyUmbrella() {
        UnitEntity owner = currentMachine();
        if (owner == null || !owner.getSourceCombatItemStatusIds().equals(
                java.util.List.of(59039))) return null;
        if (!renderedExpectedAnimation && stageTicks < 80) return null;
        if (!renderedExpectedAnimation) {
            fail("29176 literal attack animation was never rendered");
            return finish();
        }
        if (!verifySharedResult(owner, 29176)) return finish();
        if (owner.getUnitAttack() != attackBefore + 10
                || owner.getUnitDefense() != defenseBefore - 20) {
            fail("59039 did not reach live attack/defense calculation: "
                    + attackBefore + "->" + owner.getUnitAttack() + "/"
                    + defenseBefore + "->" + owner.getUnitDefense());
            return finish();
        }
        var stealth = owner.getSourceStealthState();
        if (!stealth.active() || !stealth.blocksAutoLock()
                || !stealth.alternateRadarMarker()
                || stealth.producer() != SourceStealthRuntime.Producer.ITEM_FEATURE_19) {
            fail("59039 Feature 19 did not reach lock/radar stealth consumers");
            return finish();
        }
        advance(Stage.COMPLETE);
        return null;
    }

    private static boolean verifySharedResult(UnitEntity owner, int weaponId) {
        var slot = owner.getAttackFSM().getWeaponSlot(2);
        if (owner.getSyncedWeaponHudAmmoCurrent(2) != 0
                || owner.getSyncedWeaponHudAmmoMax(2) != 1) {
            fail("accepted status weapon " + weaponId
                    + " did not synchronize HUD ammo as 0/1; actual="
                    + owner.getSyncedWeaponHudAmmoCurrent(2) + "/"
                    + owner.getSyncedWeaponHudAmmoMax(2));
            return false;
        }
        if (owner.getWeaponSoundSequence() <= soundSequenceBefore
                || owner.getLastWeaponSoundId().isBlank()) {
            fail("accepted status weapon " + weaponId + " did not publish source audio");
            return false;
        }
        return true;
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null
                && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalWeaponStatusFeatureTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalWeaponStatusFeatureTest] {}", message);
    }

    private static Integer finish() {
        Minecraft.getInstance().options.keyAttack.setDown(false);
        if (failures == 0 && !renderedExpectedAnimation) {
            fail("literal weapon-status attack animation was never rendered");
        }
        if (failures == 0 && maximumProjectileCount != 0) {
            fail("weapon-status scenario manufactured " + maximumProjectileCount
                    + " projectile(s)");
        }
        if (failures == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalWeaponStatusFeatureTest] PASS actual key/network path "
                            + "28894->59036 and 29176->59039; projectiles=0");
        }
        return failures;
    }

    private enum Stage {
        PREPARE_BOOSTER,
        WAIT_BOOSTER,
        FIRE_BOOSTER,
        VERIFY_BOOSTER,
        PREPARE_UMBRELLA,
        WAIT_UMBRELLA,
        FIRE_UMBRELLA,
        VERIFY_UMBRELLA,
        COMPLETE
    }
}
