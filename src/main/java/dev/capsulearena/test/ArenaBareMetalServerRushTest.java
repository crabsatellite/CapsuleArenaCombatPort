package dev.capsulearena.test;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.animation.obs.ObsEventProcessor;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.RushRuntime;
import dev.capsulearena.combat.SpecialAttackPhase;
import dev.capsulearena.combat.WeaponSlot;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

/**
 * One-client/server/world Rush regression. The fixture payload clears the
 * preceding owned arena entities before each case, so all source carrier
 * variants run serially without launching another Minecraft process.
 */
public final class ArenaBareMetalServerRushTest {
    private static final RushCase[] CASES = {
            new RushCase("unit17029-unmatched-fallback", "17029",
                    "server-rush-17029-46032", 46032,
                    "", "", 0, 0, 0.0f, -1, false),
            new RushCase("unit15018-exact-union-carrier", "15018",
                    "server-rush-15018-46042", 46042,
                    "11863", "11864", 5, 149, 2.0f, -1, true),
            new RushCase("unit22055-reciprocal-id-alias", "22055",
                    "server-rush-22055-46054", 46054,
                    "46450", "46451", 5, 146, 8.0f, 230, true)
    };

    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static int caseIndex;
    private static int targetId = -1;
    private static float targetHealthBefore;
    private static double startZ;
    private static boolean approachObserved;
    private static boolean impactObserved;
    private static boolean sourcePrepareObserved;
    private static boolean sourceComboObserved;
    private static boolean dynamicFastRateObserved;
    private static boolean dynamicReturnRateObserved;
    private static boolean obsEffectsObserved;
    private static boolean obsSoundObserved;
    private static boolean obsDuplicateEffectsObserved;
    private static int obsSoundSequenceBefore;

    private ArenaBareMetalServerRushTest() {}

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;
        if (stageTicks > 320) {
            fail(currentCase().label() + " stage timed out: " + stage);
            return nextCase();
        }
        return switch (stage) {
            case PREPARE -> {
                resetCaseObservations();
                PacketDistributor.sendToServer(
                        new BareMetalCombatFixturePayload(currentCase().unitId(), "server_rush"));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> waitForSource();
            case WAIT_SLOT -> waitForSlot();
            case ARM_INPUT -> armInput();
            case WAIT_IMPACT -> waitForImpact();
            case WAIT_RECOVERY -> waitForRecovery();
            case COMPLETE -> finish();
        };
    }

    private static Integer waitForSource() {
        RushCase testCase = currentCase();
        UnitEntity owner = currentMachine();
        if (owner == null || !testCase.unitId().equals(owner.getUnitId())
                || !owner.getActiveCombatProfileId().equals(testCase.profileId())
                || owner.getSourceSp() != 30_000) return null;
        WeaponSlot rush = owner.getAttackFSM().getWeaponSlot(3);
        if (rush.getSourceWeaponId() != testCase.weaponId()) {
            fail(testCase.label() + " expected source weapon " + testCase.weaponId()
                    + " but got " + rush.getSourceWeaponId());
            return nextCase();
        }
        if (!validatePresentation(owner, rush, testCase)) return nextCase();
        UnitEntity target = owner.level().getEntitiesOfClass(
                        UnitEntity.class, owner.getBoundingBox().inflate(20.0),
                        entity -> entity != owner && entity.isAlive())
                .stream().findFirst().orElse(null);
        if (target == null) return null;
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.player.setYRot(0.0f);
        minecraft.player.setXRot(0.0f);
        owner.setYRot(0.0f);
        owner.setXRot(0.0f);
        targetId = target.getId();
        targetHealthBefore = target.getHealth();
        startZ = owner.getZ();
        obsSoundSequenceBefore = ObsEventProcessor.soundSequence(owner.getId());
        KeyMapping key4 = minecraft.options.keyHotbarSlots[3];
        if (key4.getKey().getValue() != GLFW.GLFW_KEY_4) {
            fail(testCase.label() + " server Rush profile lost physical key 4");
            return nextCase();
        }
        KeyMapping.click(key4.getKey());
        advance(Stage.WAIT_SLOT);
        return null;
    }

    private static Integer waitForSlot() {
        RushCase testCase = currentCase();
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getWeaponSlot() == 3
                && owner.getActiveCombatProfileId().equals(testCase.profileId())) {
            advance(Stage.ARM_INPUT);
        }
        return null;
    }

    private static Integer armInput() {
        if (stageTicks < 20) return null;
        ArenaRuntimeTests.pressPrimaryAttack();
        advance(Stage.WAIT_IMPACT);
        return null;
    }

    private static Integer waitForImpact() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity owner = currentMachine();
        LivingEntity target = minecraft.level.getEntity(targetId) instanceof LivingEntity living
                ? living : null;
        if (owner == null) return null;
        observeDynamicPlayback(owner);
        observeSourcePresentation(owner);
        sourcePrepareObserved |= owner.getSpecialAttackPhase() == SpecialAttackPhase.RUSH_PREPARE
                && Math.abs(owner.getZ() - startZ) < 1.0E-6;
        sourceComboObserved |= owner.getSyncedAttackFsmState() == AttackState.SPECIAL_RUSH_COMBO;
        approachObserved |= owner.getZ() > startZ + 1.0;
        boolean damageOrRecordedImpact = (target != null && target.getHealth() < targetHealthBefore)
                || owner.getSpecialAffectedTargetCount() > 0;
        impactObserved |= damageOrRecordedImpact
                && owner.getLastSpecialSpBefore() == 30_000
                && owner.getLastSpecialSpAfter() == 20_000
                && owner.getSpecialSpConsumeSequence() == 1
                && owner.getRushTargetId() == targetId
                && owner.getRushPhase() == RushRuntime.Phase.IMPACT
                && owner.getSpecialAttackPhase() == SpecialAttackPhase.RUSH_IMPACT
                && owner.getSpecialControlledTargetCount() == 0
                && target instanceof UnitEntity targetMachine
                && targetMachine.getLastUnitHurtState()
                        == dev.capsulearena.combat.SourceUnitHurtState.KNOCKDOWN
                && targetMachine.getSyncedAttackFsmState() == AttackState.KNOCKDOWN;
        if (stageTicks % 20 == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalServerRushTest] sample state={} phase={} target={} targetHurt={} targetFsm={} health={}/{} pos={} startZ={}",
                    owner.getSyncedAttackFsmState(), owner.getRushPhase(), owner.getRushTargetId(),
                    target instanceof UnitEntity targetMachine
                            ? targetMachine.getLastUnitHurtState() : null,
                    target instanceof UnitEntity targetMachine
                            ? targetMachine.getSyncedAttackFsmState() : null,
                    target != null ? target.getHealth() : -1.0f,
                    targetHealthBefore, owner.position(), startZ);
        }
        if (approachObserved && impactObserved) {
            RushCase testCase = currentCase();
            if (!testCase.attributedClientCarrier()) {
                if (!owner.getLastWeaponSoundId().isBlank()) {
                    fail(testCase.label()
                            + " server snapshot lacks a sound path but runtime fabricated one");
                    return nextCase();
                }
                boolean fakeImpact = target != null && !owner.level().getEntitiesOfClass(
                        ArenaProjectileEntity.class, target.getBoundingBox().inflate(4.0),
                        projectile -> projectile.isImpactOnly()
                                && projectile.getSourceWeaponId() == testCase.weaponId()).isEmpty();
                if (fakeImpact) {
                    fail(testCase.label()
                            + " server snapshot lacks impact ZFX but runtime fabricated one");
                    return nextCase();
                }
            } else if (!sourcePrepareObserved || !sourceComboObserved) {
                fail(testCase.label()
                        + " did not expose stationary RUSH_PREPARE followed by SPECIAL_RUSH_COMBO");
                return nextCase();
            }
            advance(Stage.WAIT_RECOVERY);
        }
        return null;
    }

    private static Integer waitForRecovery() {
        UnitEntity owner = currentMachine();
        if (owner != null) {
            observeDynamicPlayback(owner);
            observeSourcePresentation(owner);
        }
        if (owner != null && owner.getSyncedAttackFsmState() == AttackState.IDLE
                && owner.getRushPhase() == RushRuntime.Phase.IDLE) {
            RushCase testCase = currentCase();
            if (testCase.attributedClientCarrier()
                    && !ArenaBareMetalCursorFeedbackCapture.captured("rush-release-visible")) return null;
            if (testCase.attributedClientCarrier() && !dynamicFastRateObserved) {
                fail(testCase.label() + " renderer never consumed its literal late PLAYRATE");
            }
            if (testCase.returnRateFrame() >= 0 && !dynamicReturnRateObserved) {
                fail(testCase.label() + " renderer never returned to 1x at source frame "
                        + testCase.returnRateFrame());
            }
            if (testCase.attributedClientCarrier() && !obsEffectsObserved) {
                fail(testCase.label() + " renderer never attached its source OBS effects");
            }
            if (testCase.attributedClientCarrier() && !obsSoundObserved) {
                fail(testCase.label() + " renderer never played its source OBS sound events");
            }
            if (obsDuplicateEffectsObserved) {
                fail(testCase.label() + " created duplicate source OBS effect keys");
            }
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalServerRushTest] case PASS label={} unit={} profile={} weapon={}",
                    currentCase().label(), currentCase().unitId(),
                    currentCase().profileId(), currentCase().weaponId());
            return nextCase();
        }
        return null;
    }

    private static void observeDynamicPlayback(UnitEntity owner) {
        RushCase testCase = currentCase();
        if (!testCase.attributedClientCarrier()
                || owner.getSyncedAttackFsmState() != AttackState.SPECIAL_RUSH_COMBO) return;
        float frame = UnitMeshRenderer.lastRenderedAnimationFrame(owner.getId());
        float rate = UnitMeshRenderer.lastRenderedAnimationRate(owner.getId());
        dynamicFastRateObserved |= frame >= 205.0f
                && Math.abs(rate - testCase.fastRate()) <= 1.0E-4f;
        dynamicReturnRateObserved |= testCase.returnRateFrame() >= 0
                && frame >= testCase.returnRateFrame()
                && Math.abs(rate - 1.0f) <= 1.0E-4f;
    }

    private static void observeSourcePresentation(UnitEntity owner) {
        if (!currentCase().attributedClientCarrier()) return;
        obsEffectsObserved |= MechVfx.activeObsEffectCount(owner.getId()) > 0;
        obsDuplicateEffectsObserved |= MechVfx.hasDuplicateObsEffectKeys(owner.getId());
        obsSoundObserved |= ObsEventProcessor.soundSequence(owner.getId())
                > obsSoundSequenceBefore
                && !ObsEventProcessor.lastSoundId(owner.getId()).isBlank();
    }

    private static boolean validatePresentation(
            UnitEntity owner, WeaponSlot rush, RushCase testCase) {
        if (!testCase.attributedClientCarrier()) {
            if (!rush.getSourceProfile().soundPath().isBlank()
                    || !rush.getSourceProfile().muzzleEffectPath().isBlank()
                    || !rush.getSourceProfile().impactEffectPath().isBlank()) {
                fail(testCase.label() + " fabricated a presentation carrier for an absent client match");
                return false;
            }
            return true;
        }
        if (!rush.getSourceProfile().claimStatus().equals(
                "server-snapshot-with-attributed-union-client-rush-presentation")
                || !testCase.prepareAction().equals(rush.getAnimations().get("sp_rush"))
                || !testCase.comboAction().equals(rush.getAnimations().get("sp_rush_combo"))
                || rush.getSourceAnimationTicks("sp_rush") != testCase.prepareTicks()
                || rush.getSourceAnimationTicks("sp_rush_combo") != testCase.comboTicks()
                || !"Fxrs\\0455.zfx".equals(rush.getSourceProfile().muzzleEffectPath())
                || !"Fxrs\\0334.zfx".equals(rush.getSourceProfile().impactEffectPath())) {
            fail(testCase.label() + " lost its attributed third-party action/timing/VFX carrier");
            return false;
        }
        UnitDefinition definition = owner.getUnitDefinition();
        UnitDefinition.ClientRushPresentation presentation = definition == null
                || definition.getServerRushProfile() == null
                ? null : definition.getServerRushProfile().clientPresentation();
        if (presentation == null
                || !"sdrs\\0158.zsd".equals(presentation.secondarySoundPath())) {
            fail(testCase.label() + " lost the literal secondary sound carrier");
            return false;
        }
        return true;
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalServerRushTest] case={}/{} label={} stage={}",
                caseIndex + 1, CASES.length, currentCase().label(), next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalServerRushTest] {}", message);
    }

    private static Integer finish() {
        if (failures == 0 && (!ArenaBareMetalCursorFeedbackCapture.captured("rush-combo-hidden")
                || !ArenaBareMetalCursorFeedbackCapture.captured("rush-release-visible")
                || ArenaBareMetalCursorFeedbackCapture.failures() != 0))
            fail("rush combo cursor suppression/release was not rendered correctly");
        if (failures == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalServerRushTest] PASS one-client/world cases={} physical-key4 fullSP30000->20000 lock/prepare/combo/move/hit/state2-knockdown/no-cinematic-control/recover",
                    CASES.length);
        }
        return failures;
    }

    private static Integer nextCase() {
        caseIndex++;
        if (caseIndex >= CASES.length) {
            stage = Stage.COMPLETE;
            stageTicks = 0;
            return finish();
        }
        advance(Stage.PREPARE);
        return null;
    }

    private static RushCase currentCase() {
        return CASES[Math.min(caseIndex, CASES.length - 1)];
    }

    private static void resetCaseObservations() {
        targetId = -1;
        targetHealthBefore = 0.0f;
        startZ = 0.0;
        approachObserved = false;
        impactObserved = false;
        sourcePrepareObserved = false;
        sourceComboObserved = false;
        dynamicFastRateObserved = false;
        dynamicReturnRateObserved = false;
        obsEffectsObserved = false;
        obsSoundObserved = false;
        obsDuplicateEffectsObserved = false;
        obsSoundSequenceBefore = 0;
    }

    private record RushCase(
            String label,
            String unitId,
            String profileId,
            int weaponId,
            String prepareAction,
            String comboAction,
            int prepareTicks,
            int comboTicks,
            float fastRate,
            int returnRateFrame,
            boolean attributedClientCarrier) {}

    private enum Stage {
        PREPARE, WAIT_SOURCE, WAIT_SLOT, ARM_INPUT, WAIT_IMPACT, WAIT_RECOVERY, COMPLETE
    }
}
