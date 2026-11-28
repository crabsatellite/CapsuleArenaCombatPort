package dev.capsulearena.test;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

/**
 * Integrated-client proof that Shield=0 remains capacity state rather than a
 * synthesized guard-break stun. Uses the physical source right-mouse Guard.
 */
public final class ArenaBareMetalGuardDepletionTest {
    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static float healthBefore;
    private static boolean guardReactObserved;
    private static int type3TargetId = -1;
    private static float type3HealthBefore;
    private static float type3ShieldBefore;
    /** The type-3 shots aim the actual camera at the grounded target, as a player does. */
    private static final ArenaCameraAimFixture AIM = new ArenaCameraAimFixture();
    private static SourceMouseProfile mouse;

    private ArenaBareMetalGuardDepletionTest() {}

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;
        if (stageTicks > 160) {
            releaseGuard();
            UnitEntity machine = currentMachine();
            fail("stage timed out: " + stage
                    + " state=" + (machine != null
                    ? machine.getSyncedAttackFsmState() : null)
                    + " shield=" + (machine != null
                    ? machine.getSyncedSourceShieldCurrent() : Float.NaN)
                    + " health=" + (machine != null ? machine.getHealth() : Float.NaN)
                    + " healthBefore=" + healthBefore
                    + " guardReactObserved=" + guardReactObserved);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                PacketDistributor.sendToServer(
                        new BareMetalCombatFixturePayload("10001", "guard_depletion"));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> waitForSource();
            case HOLD_GUARD -> waitForGuard();
            case WAIT_INTEGER_REACTION -> waitForIntegerReaction();
            case WAIT_INTEGER_RETURN -> waitForIntegerReturn();
            case WAIT_REACTION -> waitForReaction();
            case WAIT_RETURN -> waitForGuardReturn();
            case WAIT_IDLE -> waitForIdle();
            case WAIT_TYPE3_SOURCE -> waitForType3Source();
            case WAIT_TYPE3_SLOT -> waitForType3Slot();
            case WAIT_TYPE3_HIT -> waitForType3Hit();
            case WAIT_CUSTOM_TYPE3_SOURCE -> waitForCustomType3Source();
            case WAIT_CUSTOM_TYPE3_SLOT -> waitForCustomType3Slot();
            case WAIT_CUSTOM_TYPE3_HIT -> waitForCustomType3Hit();
            case COMPLETE -> finish();
        };
    }

    private static Integer waitForSource() {
        UnitEntity machine = currentMachine();
        if (machine == null || !"10001".equals(machine.getUnitId())
                || Math.abs(machine.getSyncedSourceShieldMax() - 80.0f) > 0.001f
                || Math.abs(machine.getSyncedSourceShieldCurrent() - 80.0f) > 0.001f) {
            return null;
        }
        dev.capsulearena.client.ClientSetup.setExplicitGuardForTest(true);
        advance(Stage.HOLD_GUARD);
        return null;
    }

    private static Integer waitForGuard() {
        UnitEntity machine = currentMachine();
        if (machine != null && machine.isOriginalGuardInputHeld()
                && machine.getSyncedAttackFsmState() == AttackState.GUARDING) {
            healthBefore = machine.getHealth();
            PacketDistributor.sendToServer(
                    new BareMetalCombatFixturePayload("10001", "guard_integer_hit"));
            advance(Stage.WAIT_INTEGER_REACTION);
        }
        return null;
    }

    private static Integer waitForIntegerReaction() {
        UnitEntity machine = currentMachine();
        if (machine == null) return null;
        if (machine.getSyncedAttackFsmState() == AttackState.STUNNED) {
            fail("integer Shield split incorrectly entered STUNNED");
            return finish();
        }
        if (machine.getSyncedAttackFsmState() == AttackState.GUARD_REACT
                && Math.abs(machine.getSyncedSourceShieldCurrent() - 78.0f) < 0.001f
                && Math.abs(machine.getHealth() - (healthBefore - 2.0f)) < 0.01f) {
            healthBefore = machine.getHealth();
            advance(Stage.WAIT_INTEGER_RETURN);
        }
        return null;
    }

    private static Integer waitForIntegerReturn() {
        UnitEntity machine = currentMachine();
        if (machine != null && machine.isOriginalGuardInputHeld()
                && machine.getSyncedAttackFsmState() == AttackState.GUARDING
                && Math.abs(machine.getSyncedSourceShieldCurrent() - 78.0f) < 0.001f) {
            PacketDistributor.sendToServer(
                    new BareMetalCombatFixturePayload("10001", "guard_depletion_hit"));
            advance(Stage.WAIT_REACTION);
        }
        return null;
    }

    private static Integer waitForReaction() {
        UnitEntity machine = currentMachine();
        if (machine == null) return null;
        if (machine.getSyncedAttackFsmState() == AttackState.STUNNED) {
            fail("Shield depletion incorrectly entered STUNNED");
            return finish();
        }
        if (machine.getSyncedAttackFsmState() == AttackState.GUARD_REACT) {
            guardReactObserved = true;
        }
        if (guardReactObserved
                && machine.getSyncedSourceShieldCurrent() <= 0.001f
                && machine.getHealth() <= healthBefore - 121.9f) {
            advance(Stage.WAIT_RETURN);
        }
        return null;
    }

    private static Integer waitForGuardReturn() {
        UnitEntity machine = currentMachine();
        if (machine == null) return null;
        if (machine.getSyncedAttackFsmState() == AttackState.STUNNED) {
            fail("depleted Shield synthesized a delayed STUNNED state");
            return finish();
        }
        if (machine.isOriginalGuardInputHeld()
                && machine.getSyncedAttackFsmState() == AttackState.GUARDING
                && machine.getSyncedSourceShieldCurrent() <= 0.001f) {
            releaseGuard();
            advance(Stage.WAIT_IDLE);
        }
        return null;
    }

    private static Integer waitForIdle() {
        UnitEntity machine = currentMachine();
        if (machine != null && !machine.isOriginalGuardInputHeld()
                && machine.getSyncedAttackFsmState() == AttackState.IDLE) {
            PacketDistributor.sendToServer(
                    new BareMetalCombatFixturePayload("14020", "type3_shield"));
            advance(Stage.WAIT_TYPE3_SOURCE);
        }
        return null;
    }

    private static Integer waitForType3Source() {
        UnitEntity owner = currentMachine();
        if (owner == null || !"14020".equals(owner.getUnitId())) return null;
        LivingEntity target = owner.level().getEntitiesOfClass(
                        LivingEntity.class, owner.getBoundingBox().inflate(32.0),
                        candidate -> candidate instanceof UnitEntity
                                && candidate != owner && candidate.isAlive()
                                && "14020".equals(((UnitEntity)candidate).getUnitId())
                                && ((UnitEntity)candidate).hasAppliedUnitDefinition())
                .stream().findFirst().orElse(null);
        if (!(target instanceof UnitEntity targetMachine)
                || !"14020".equals(targetMachine.getUnitId())
                || targetMachine.getSyncedSourceShieldCurrent() < 199.9f
                || targetMachine.getHealth() < targetMachine.getMaxHealth()) {
            return null;
        }
        Minecraft minecraft = Minecraft.getInstance();
        KeyMapping key2 = minecraft.options.keyHotbarSlots[1];
        if (key2.getKey().getValue() != GLFW.GLFW_KEY_2
                || minecraft.options.keyAttack.getKey().getValue()
                != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            fail("type-3 source weapon is not physical key 2 + left mouse");
            return finish();
        }
        beginAim();
        type3TargetId = targetMachine.getId();
        type3HealthBefore = targetMachine.getHealth();
        type3ShieldBefore = targetMachine.getSyncedSourceShieldCurrent();
        KeyMapping.click(key2.getKey());
        advance(Stage.WAIT_TYPE3_SLOT);
        return null;
    }

    private static Integer waitForType3Slot() {
        return aimAndFire(Stage.WAIT_TYPE3_HIT);
    }

    private static void beginAim() {
        if (mouse == null) mouse = SourceMouseProfile.load();
        ArenaMouseInputController.beginDeterministicTest(mouse);
        AIM.reset();
    }

    /** Key 2 selected: aim the actual camera at the target's combat origin, then press. */
    private static Integer aimAndFire(Stage next) {
        UnitEntity owner = currentMachine();
        if (owner == null || owner.getWeaponSlot() != 1 || stageTicks < 10) return null;
        if (!(Minecraft.getInstance().level.getEntity(type3TargetId) instanceof UnitEntity target)) return null;
        if (!AIM.step(owner, target.getSourceCombatOrigin(), mouse)) return null;
        ArenaRuntimeTests.pressPrimaryAttack();
        advance(next);
        return null;
    }

    private static Integer waitForType3Hit() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!(minecraft.level.getEntity(type3TargetId) instanceof UnitEntity target)) {
            return null;
        }
        float shieldDamage = type3ShieldBefore - target.getSyncedSourceShieldCurrent();
        float healthDamage = type3HealthBefore - target.getHealth();
        if (shieldDamage <= 0.001f || healthDamage <= 0.001f) return null;
        ArenaRuntimeTests.releasePrimaryAttack();
        float ratio = healthDamage / shieldDamage;
        if (ratio < 0.68f || ratio > 0.70f) {
            fail("active ShieldRate65/PierceRate20 type-3 branch expected HP/Shield ratio 55/80 but got "
                    + ratio + " hp=" + healthDamage + " shield=" + shieldDamage);
            return finish();
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalGuardDepletionTest] physical key2 weapon 45357 "
                        + "type3 ShieldRate65/PierceRate20 hpDamage={} shieldDamage={} ratio={}",
                healthDamage, shieldDamage, ratio);
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload("10058", "type3_shield_custom"));
        advance(Stage.WAIT_CUSTOM_TYPE3_SOURCE);
        return null;
    }

    private static Integer waitForCustomType3Source() {
        UnitEntity owner = currentMachine();
        if (owner == null || !"10058".equals(owner.getUnitId())) return null;
        UnitEntity target = owner.level().getEntitiesOfClass(
                        UnitEntity.class, owner.getBoundingBox().inflate(32.0),
                        candidate -> candidate != owner && candidate.isAlive()
                                && "10058".equals(candidate.getUnitId()))
                .stream().findFirst().orElse(null);
        if (target == null || target.getSourceTargetRangeType3BonusRaw() != -100
                || !target.areSourceShieldRoutingInputsResolved()
                || target.getSyncedSourceShieldCurrent() < 39_999.0f
                || target.getHealth() < target.getMaxHealth()) {
            return null;
        }
        Minecraft minecraft = Minecraft.getInstance();
        beginAim();
        type3TargetId = target.getId();
        type3HealthBefore = target.getHealth();
        type3ShieldBefore = target.getSyncedSourceShieldCurrent();
        KeyMapping.click(minecraft.options.keyHotbarSlots[1].getKey());
        advance(Stage.WAIT_CUSTOM_TYPE3_SLOT);
        return null;
    }

    private static Integer waitForCustomType3Slot() {
        return aimAndFire(Stage.WAIT_CUSTOM_TYPE3_HIT);
    }

    private static Integer waitForCustomType3Hit() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!(minecraft.level.getEntity(type3TargetId) instanceof UnitEntity target)) {
            return null;
        }
        float shieldDamage = type3ShieldBefore - target.getSyncedSourceShieldCurrent();
        float healthDamage = type3HealthBefore - target.getHealth();
        if (shieldDamage <= 0.001f || healthDamage <= 0.001f) return null;
        ArenaRuntimeTests.releasePrimaryAttack();
        float ratio = healthDamage / shieldDamage;
        if (ratio < 0.54f || ratio > 0.57f) {
            fail("30413 type-3 branch expected HP/Shield ratio 5/9 but got "
                    + ratio + " hp=" + healthDamage + " shield=" + shieldDamage);
            return finish();
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalGuardDepletionTest] physical key2 weapon 45135 "
                        + "target custom30413 Range3=-100 hpDamage={} shieldDamage={} ratio={}",
                healthDamage, shieldDamage, ratio);
        advance(Stage.COMPLETE);
        return null;
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null
                && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void releaseGuard() {
        dev.capsulearena.client.ClientSetup.setExplicitGuardForTest(false);
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalGuardDepletionTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalGuardDepletionTest] {}", message);
    }

    private static Integer finish() {
        releaseGuard();
        ArenaRuntimeTests.releasePrimaryAttack();
        ArenaMouseInputController.endDeterministicTest();
        if (failures == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalGuardDepletionTest] PASS physical right-mouse Guard + "
                            + "current-server 101 -> 50/50 integer split + Shield=0 -> "
                            + "GuardReact -> Guarding, never Stunned + physical key2 "
                            + "default Range2 and custom30413 Range3 type3 branches");
        }
        return failures;
    }

    private enum Stage {
        PREPARE, WAIT_SOURCE, HOLD_GUARD, WAIT_INTEGER_REACTION,
        WAIT_INTEGER_RETURN, WAIT_REACTION, WAIT_RETURN, WAIT_IDLE,
        WAIT_TYPE3_SOURCE, WAIT_TYPE3_SLOT, WAIT_TYPE3_HIT,
        WAIT_CUSTOM_TYPE3_SOURCE, WAIT_CUSTOM_TYPE3_SLOT,
        WAIT_CUSTOM_TYPE3_HIT, COMPLETE
    }
}
