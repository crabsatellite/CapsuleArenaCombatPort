package dev.capsulearena.test;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.WeaponHitType;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

/** Physical weapon-key/mouse trace for action carriers and runtime-contact melee. */
public final class ArenaBareMetalActionCarrierTest {
    private static final String[] UNIT_15030_ANIMATIONS = {
            "10237", "10238", "10239", "10240"
    };
    /** Unit 20014 plays its own historical body tw20120113_3174 (model-carrier recovery). */
    private static final String[] UNIT_20014_MELEE_ANIMATIONS = {"tw20120113_18105", "tw20120113_18106"};
    /** 0621.scp strike ANIs. Unit 20016's model has no key-4 preparation action (0xBF2980 returns
     * handle 0), so the special melee state holds and none of these may play. */
    private static final String[] UNIT_20016_SPECIAL_ANIMATIONS = {
            "33151", "33152", "33153", "33154", "33155", "33156"
    };
    /** Ticks the key-4 hold must last before the stage moves on. */
    private static final int UNIT_20016_HOLD_TICKS = 40;
    private static final String[] EDGE_SPECIAL_UNITS = {
            "20014", "21005", "22031", "10205", "10206"
    };
    private static final int[] EDGE_SPECIAL_WEAPONS = {
            43353, 43311, 43415, 43953, 43953
    };
    private static final String[] EDGE_SPECIAL_TAIL_ANIMATIONS = {
            "tw20120113_18129", "35756", "23281", "45046", "45046"
    };
    private static Stage stage = Stage.PREPARE_UNIT_15030;
    private static int stageTicks;
    private static int failures;
    private static int comboStep;
    private static boolean currentAnimationObserved;
    /** Unit 15030's chain reached MELEE_ATTACK since it was armed. */
    private static boolean unit15030ChainStarted;
    /** Chains restarted because the combo ended before this test could press again. */
    private static int unit15030ChainRestarts;
    private static final int CHAIN_RESTART_LIMIT = 2;
    private static float rareTargetHealthBefore = -1.0f;
    private static int rareTargetReactionBefore = -1;
    private static int rareTargetId = -1;
    private static boolean rareDamageObserved;
    private static int unit20016HoldTicks;
    private static int edgeSpecialIndex;
    private static int unit11127Step;
    private static int lastObservedActionSequence = -1;
    /** Animations drawn while the synced attack state is MELEE_ATTACK, for the timeout report. */
    private static final java.util.Set<String> meleeAttackAnimations = new java.util.LinkedHashSet<>();

    private ArenaBareMetalActionCarrierTest() {}

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;
        if (currentMachine() != null && currentMachine().getClientCombatOvertravelCount() != 0) {
            fail("scripted client combat displacement was applied more than once");
            return finish();
        }
        if (currentMachine() != null && (stageTicks % 20 == 0
                || currentMachine().getCombatActionSequence() != lastObservedActionSequence)) {
            UnitEntity observed = currentMachine();
            lastObservedActionSequence = observed.getCombatActionSequence();
            CapsuleArena.LOGGER.info("[ArenaBareMetalActionCarrierTest] observe stage={} state={} combo={} continuation={} rendered={} pos={} held={} actionSequence={}",
                    stage, observed.getSyncedAttackFsmState(), observed.getCombatComboIndex(),
                    observed.getSyncedMeleeContinuationTicks(),
                    UnitMeshRenderer.lastRenderedAnimation(observed.getId()), observed.position(),
                    observed.isOriginalPrimaryAttackInputHeld(), lastObservedActionSequence);
        }
        if (stageTicks > 300) {
            fail("stage timed out: " + stage + " comboStep=" + comboStep
                    + " animationObserved=" + currentAnimationObserved + " damageObserved=" + rareDamageObserved
                    + " meleeAttackAnimations=" + meleeAttackAnimations + " target=" + rareTargetReport());
            return finish();
        }
        return switch (stage) {
            case PREPARE_UNIT_15030 -> prepare("15030", Stage.WAIT_UNIT_15030);
            case WAIT_UNIT_15030 -> waitForUnitAndSelect(
                    "15030", 0, Stage.ARM_UNIT_15030);
            case ARM_UNIT_15030 -> armAttack(Stage.WAIT_UNIT_15030_COMBO);
            case WAIT_UNIT_15030_COMBO -> waitForUnit15030Combo();
            case WAIT_UNIT_15030_IDLE -> waitForIdleThen(
                    () -> advance(Stage.PREPARE_UNIT_20016));
            case PREPARE_UNIT_20016 -> prepare("20016", Stage.WAIT_UNIT_20016);
            case WAIT_UNIT_20016 -> waitForUnitAndSelect(
                    "20016", 0, Stage.ARM_UNIT_20016);
            case ARM_UNIT_20016 -> armAttack(Stage.WAIT_UNIT_20016_ACTION);
            case WAIT_UNIT_20016_ACTION -> waitForUnit20016Action();
            case PREPARE_UNIT_20014 -> prepare("20014", Stage.WAIT_UNIT_20014);
            case WAIT_UNIT_20014 -> waitForUnitAndSelect(
                    "20014", 1, Stage.ARM_UNIT_20014_BEAM);
            case ARM_UNIT_20014_BEAM -> armAttack(Stage.WAIT_UNIT_20014_BEAM);
            case WAIT_UNIT_20014_BEAM -> waitForUnit20014Beam();
            case WAIT_UNIT_20014_IDLE -> waitForIdleThen(
                    () -> advance(Stage.SELECT_UNIT_20014_MELEE));
            case SELECT_UNIT_20014_MELEE -> selectUnit20014Melee();
            case APPROACH_UNIT_20014_MELEE -> approachUnit20014Melee();
            case ARM_UNIT_20014_MELEE -> armAttack(Stage.WAIT_UNIT_20014_MELEE);
            case WAIT_UNIT_20014_MELEE -> waitForUnit20014Melee();
            case PREPARE_RARE_UNIT_15020 -> prepare(
                    "15020", Stage.WAIT_RARE_UNIT_15020);
            case WAIT_RARE_UNIT_15020 -> waitForRareUnit15020();
            case ARM_RARE_UNIT_15020 -> armRareUnit15020();
            case WAIT_RARE_UNIT_15020_CONTACT -> waitForRareUnit15020Contact();
            case PREPARE_UNIT_20016_SPECIAL -> prepare(
                    "20016", Stage.WAIT_UNIT_20016_SPECIAL);
            case WAIT_UNIT_20016_SPECIAL -> waitForUnitAndSelect(
                    "20016", 3, Stage.ARM_UNIT_20016_SPECIAL);
            case ARM_UNIT_20016_SPECIAL -> armUnit20016Special();
            case WAIT_UNIT_20016_SPECIAL_ACTION -> waitForUnit20016SpecialAction();
            case PREPARE_EDGE_SPECIAL -> prepare(
                    EDGE_SPECIAL_UNITS[edgeSpecialIndex], Stage.WAIT_EDGE_SPECIAL);
            case WAIT_EDGE_SPECIAL -> waitForUnitAndSelect(
                    EDGE_SPECIAL_UNITS[edgeSpecialIndex], 3, Stage.ARM_EDGE_SPECIAL);
            case ARM_EDGE_SPECIAL -> armEdgeSpecial();
            case WAIT_EDGE_SPECIAL_RESULT -> waitForEdgeSpecialResult();
            case PREPARE_UNIT_10013 -> prepare("10013", Stage.WAIT_UNIT_10013);
            case WAIT_UNIT_10013 -> waitForUnitAndSelect(
                    "10013", 1, Stage.ARM_UNIT_10013);
            case ARM_UNIT_10013 -> armAttack(Stage.WAIT_UNIT_10013_ACTION);
            case WAIT_UNIT_10013_ACTION -> waitForUnit10013Action();
            case PREPARE_UNIT_11127 -> prepare("11127", Stage.WAIT_UNIT_11127);
            case WAIT_UNIT_11127 -> waitForUnitAndSelect(
                    "11127", 1, Stage.ARM_UNIT_11127);
            case ARM_UNIT_11127 -> armAttack(Stage.WAIT_UNIT_11127_ACTION);
            case WAIT_UNIT_11127_ACTION -> waitForUnit11127Action();
            case WAIT_UNIT_11127_IDLE -> waitForIdleThen(
                    () -> advance(Stage.SELECT_UNIT_11127_SECOND));
            case SELECT_UNIT_11127_SECOND -> selectUnit11127Second();
            case ARM_UNIT_11127_SECOND -> armAttack(Stage.WAIT_UNIT_11127_SECOND_ACTION);
            case WAIT_UNIT_11127_SECOND_ACTION -> waitForUnit11127Action();
            case COMPLETE -> finish();
        };
    }

    private static Integer prepare(String unitId, Stage next) {
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload(unitId, "action_carrier"));
        advance(next);
        return null;
    }

    private static Integer waitForUnitAndSelect(
            String unitId, int hotbarIndex, Stage next) {
        UnitEntity entity = currentMachine();
        if (entity == null || !unitId.equals(entity.getUnitId())) return null;
        Minecraft minecraft = Minecraft.getInstance();
        KeyMapping weaponKey = minecraft.options.keyHotbarSlots[hotbarIndex];
        if (weaponKey.getKey().getValue() != GLFW.GLFW_KEY_1 + hotbarIndex
                || minecraft.options.keyAttack.getKey().getValue()
                != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            fail("source weapon key or left-mouse attack mapping changed");
            return finish();
        }
        minecraft.player.setYRot(0.0f);
        minecraft.player.setXRot(0.0f);
        entity.setYRot(0.0f);
        entity.setXRot(0.0f);
        KeyMapping.click(weaponKey.getKey());
        if (entity.getWeaponSlot() == hotbarIndex) {
            comboStep = 0;
            currentAnimationObserved = false;
            advance(next);
        }
        return null;
    }

    private static Integer armAttack(Stage next) {
        if (stageTicks >= 20) {
            clickAttack();
            advance(next);
        }
        return null;
    }

    private static Integer waitForUnit15030Combo() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        if (entity.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK) unit15030ChainStarted = true;
        if (comboStep < 3 && unit15030ChainStarted && entity.getSyncedAttackFsmState() == AttackState.IDLE) {
            // The synced chain goes MELEE_ATTACK combo 0..3 and is IDLE only after the last step.
            // A client stall can outlast the server's continuation window, so the chain ends before
            // this test presses again. Restart the whole chain (bounded); every step must still pass
            // within one chain.
            if (++unit15030ChainRestarts > CHAIN_RESTART_LIMIT) {
                fail("unit 15030 combo chain ended at step " + comboStep + " in every attempt");
                return finish();
            }
            CapsuleArena.LOGGER.info("[ArenaBareMetalActionCarrierTest] unit 15030 combo chain ended at step {}; restart {}",
                    comboStep, unit15030ChainRestarts);
            comboStep = 0;
            currentAnimationObserved = false;
            unit15030ChainStarted = false;
            advance(Stage.ARM_UNIT_15030);
            return null;
        }
        if (entity.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK
                && entity.getCombatComboIndex() == comboStep) {
            ResourceLocation rendered = UnitMeshRenderer.lastRenderedAnimation(
                    entity.getId());
            currentAnimationObserved |= rendered != null
                    && rendered.getPath().endsWith(
                    "/" + UNIT_15030_ANIMATIONS[comboStep] + ".ani");
        }
        if (comboStep == 3) {
            if (entity.getSyncedAttackFsmState() != AttackState.IDLE
                    || !currentAnimationObserved) return null;
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalActionCarrierTest] unit 15030 combo4 rendered source-action bridge ANI 10240 and final contact released directly");
            advance(Stage.WAIT_UNIT_15030_IDLE);
        } else {
            if (entity.getSyncedAttackFsmState() != AttackState.MELEE_ATTACK
                    || entity.getCombatComboIndex() != comboStep
                    || entity.getSyncedMeleeContinuationTicks() <= 0
                    || !currentAnimationObserved) return null;
            comboStep++;
            currentAnimationObserved = false;
            clickAttack();
            stageTicks = 0;
        }
        return null;
    }

    private static Integer waitForUnit20016Action() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSyncedAttackFsmState() != AttackState.MELEE_ATTACK) {
            return null;
        }
        ResourceLocation rendered = UnitMeshRenderer.lastRenderedAnimation(entity.getId());
        if (rendered != null && rendered.getPath().endsWith("/16714.ani")) {
            float renderedRate = UnitMeshRenderer.lastRenderedAnimationRate(entity.getId());
            if (Math.abs(renderedRate - 1.313f) > 0.00001f) {
                fail("unit 20016 ANI 16714 rendered at " + renderedRate
                        + " instead of active-effect-adjusted source rate 1.313");
            } else {
                CapsuleArena.LOGGER.info(
                        "[ArenaBareMetalActionCarrierTest] unit 20016 field form rendered bone-compatible ANI 16714 at source rate 1.313 (1.3 weapon x 1.01 active-effect floor)");
            }
            advance(Stage.PREPARE_UNIT_20014);
        }
        return null;
    }

    private static Integer waitForUnit20014Beam() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSyncedAttackFsmState() != AttackState.RANGE_ATTACK) {
            return null;
        }
        ResourceLocation rendered = UnitMeshRenderer.lastRenderedAnimation(entity.getId());
        if (rendered != null && rendered.getPath().endsWith("/tw20120113_18104.ani")) {
            if (!requireOwnModelDispatch(entity, rendered, "atk07_stay", 48)) {
                return finish();
            }
            float renderedRate = UnitMeshRenderer.lastRenderedAnimationRate(entity.getId());
            if (Math.abs(renderedRate - 1.717f) > 0.00001f) {
                fail("unit 20014 ANI 18104 rendered at " + renderedRate
                        + " instead of active-effect-adjusted source rate 1.717");
            } else {
                CapsuleArena.LOGGER.info(
                        "[ArenaBareMetalActionCarrierTest] unit 20014 key2 rendered its own ANI tw20120113_18104 at source rate 1.717 (1.7 weapon x 1.01 active-effect floor)");
            }
            advance(Stage.WAIT_UNIT_20014_IDLE);
        }
        return null;
    }

    private static Integer selectUnit20014Melee() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        KeyMapping key3 = Minecraft.getInstance().options.keyHotbarSlots[2];
        if (key3.getKey().getValue() != GLFW.GLFW_KEY_3) {
            fail("source key 3 mapping changed");
            return finish();
        }
        KeyMapping.click(key3.getKey());
        if (entity.getWeaponSlot() == 2) {
            comboStep = 0;
            currentAnimationObserved = false;
            advance(Stage.APPROACH_UNIT_20014_MELEE);
        }
        return null;
    }

    private static Integer approachUnit20014Melee() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity owner = currentMachine();
        if (owner == null || minecraft.level == null) return null;
        UnitEntity target = minecraft.level.getEntitiesOfClass(UnitEntity.class,
                        owner.getBoundingBox().inflate(24.0), candidate -> candidate != owner
                                && candidate.isAlive() && candidate.getUnitId().equals("10001"))
                .stream().min(java.util.Comparator.comparingDouble(owner::distanceToSqr)).orElse(null);
        if (target == null) return null;
        double distance = owner.position().distanceTo(target.position());
        // The preceding beam knocks the target away. Key 3 is a direct melee
        // action, so close the distance through the real W mapping before
        // expecting contact and the later source-receipt continuation window.
        minecraft.options.keyUp.setDown(distance > 2.5);
        if (distance <= 2.5) {
            CapsuleArena.LOGGER.info("[ArenaBareMetalActionCarrierTest] physical W closed unit 20014 melee range to {} blocks", distance);
            advance(Stage.ARM_UNIT_20014_MELEE);
        }
        return null;
    }

    private static Integer waitForUnit20014Melee() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        if (entity.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK
                && entity.getCombatComboIndex() == comboStep) {
            ResourceLocation rendered = UnitMeshRenderer.lastRenderedAnimation(
                    entity.getId());
            currentAnimationObserved |= rendered != null
                    && rendered.getPath().endsWith(
                    "/" + UNIT_20014_MELEE_ANIMATIONS[comboStep] + ".ani");
            if (currentAnimationObserved && !requireOwnModelDispatch(entity, rendered,
                    comboStep == 0 ? "atk08_stay01" : "atk08_stay02", 14)) {
                return finish();
            }
        }
        if (comboStep == 1) {
            if (entity.getSyncedAttackFsmState() != AttackState.IDLE
                    || !currentAnimationObserved) return null;
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalActionCarrierTest] unit 20014 key3 rendered third-party ANI 18105/18106 combo with direct final release");
            advance(Stage.PREPARE_RARE_UNIT_15020);
        } else {
            if (entity.getSyncedAttackFsmState() != AttackState.MELEE_ATTACK
                    || entity.getCombatComboIndex() != comboStep
                    || entity.getSyncedMeleeContinuationTicks() <= 0
                    || !currentAnimationObserved) return null;
            comboStep++;
            currentAnimationObserved = false;
            clickAttack();
            stageTicks = 0;
        }
        return null;
    }

    private static Integer waitForRareUnit15020() {
        return waitForUnitAndSelect("15020", 0, Stage.ARM_RARE_UNIT_15020);
    }

    private static Integer armRareUnit15020() {
        UnitEntity target = fixtureTarget();
        if (target == null) return null;
        if (rareTargetHealthBefore <= 0.0f) {
            rareTargetHealthBefore = target.getHealth();
            rareTargetReactionBefore = target.getHitReactionSequence();
            rareTargetId = target.getId();
            rareDamageObserved = false;
        }
        return armAttack(Stage.WAIT_RARE_UNIT_15020_CONTACT);
    }

    private static Integer waitForRareUnit15020Contact() {
        UnitEntity entity = currentMachine();
        UnitEntity target = selectedRareTarget();
        if (entity == null || target == null || rareTargetHealthBefore <= 0.0f) {
            return null;
        }
        if (entity.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK) {
            ResourceLocation rendered = UnitMeshRenderer.lastRenderedAnimation(
                    entity.getId());
            if (rendered != null) meleeAttackAnimations.add(rendered.getPath());
            currentAnimationObserved |= rendered != null
                    && rendered.getPath().endsWith("/7770.ani");
        }
        // 0x6B71C0 calls the hit routine only on a kind-1 model message when the weapon has a stay
        // action; 45010's atk01_dash03/atk01_stay01..03 carry none, so the swing lands no contact.
        rareDamageObserved |= target.getHitReactionSequence() > rareTargetReactionBefore
                || target.getLastHitWeaponId() == 45010;
        if (rareDamageObserved) {
            fail("rare unit 15020 unmarked swing hit its target: " + rareTargetReport());
            return finish();
        }
        if (currentAnimationObserved && entity.getSyncedAttackFsmState() == AttackState.IDLE) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalActionCarrierTest] rare unit 15020 physical key1 rendered ANI 7770 and its unmarked swing landed no contact");
            advance(Stage.PREPARE_UNIT_20016_SPECIAL);
        }
        return null;
    }

    private static Integer armUnit20016Special() {
        UnitEntity target = fixtureTarget();
        if (target == null) return null;
        if (rareTargetId != target.getId()) {
            rareTargetHealthBefore = target.getHealth();
            rareTargetReactionBefore = target.getHitReactionSequence();
            rareTargetId = target.getId();
            rareDamageObserved = false;
            unit20016HoldTicks = 0;
        }
        return armAttack(Stage.WAIT_UNIT_20016_SPECIAL_ACTION);
    }

    private static Integer waitForUnit20016SpecialAction() {
        UnitEntity entity = currentMachine();
        UnitEntity target = selectedRareTarget();
        if (entity == null || target == null) return null;
        ResourceLocation rendered = UnitMeshRenderer.lastRenderedAnimation(
                entity.getId());
        for (String strike : UNIT_20016_SPECIAL_ANIMATIONS) {
            if (rendered != null && rendered.getPath().endsWith("/" + strike + ".ani")) {
                fail("unit 20016 key4 played strike ANI " + strike + " without a preparation action");
                return finish();
            }
        }
        if (target.getHitReactionSequence() > rareTargetReactionBefore
                && target.getLastHitWeaponId() == 43357) {
            fail("unit 20016 key4 hit with weapon 43357 without a preparation action");
            return finish();
        }
        boolean held = entity.isSourceSpecialMeleeRawRetained();
        if (!held) {
            if (unit20016HoldTicks > 0) {
                fail("unit 20016 key4 hold released after " + unit20016HoldTicks + " ticks: "
                        + entity.getSyncedAttackFsmState());
                return finish();
            }
            return null;
        }
        if (++unit20016HoldTicks < UNIT_20016_HOLD_TICKS) return null;
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalActionCarrierTest] unit 20016 physical key4 held the special melee state {} ticks on ANI {} with no preparation action, strike or hit",
                unit20016HoldTicks, rendered);
        edgeSpecialIndex = 0;
        advance(Stage.PREPARE_EDGE_SPECIAL);
        return null;
    }

    private static Integer armEdgeSpecial() {
        UnitEntity target = fixtureTarget();
        if (target == null) return null;
        if (rareTargetId != target.getId()) {
            rareTargetReactionBefore = target.getHitReactionSequence();
            rareTargetId = target.getId();
            rareDamageObserved = false;
            currentAnimationObserved = false;
        }
        return armAttack(Stage.WAIT_EDGE_SPECIAL_RESULT);
    }

    private static Integer waitForEdgeSpecialResult() {
        UnitEntity entity = currentMachine();
        UnitEntity target = selectedRareTarget();
        if (entity == null || target == null) return null;
        ResourceLocation rendered = UnitMeshRenderer.lastRenderedAnimation(
                entity.getId());
        currentAnimationObserved |= rendered != null
                && rendered.getPath().endsWith("/"
                + EDGE_SPECIAL_TAIL_ANIMATIONS[edgeSpecialIndex] + ".ani");
        if (rendered != null && rendered.getPath().endsWith("/"
                + EDGE_SPECIAL_TAIL_ANIMATIONS[edgeSpecialIndex] + ".ani")) {
            if (edgeSpecialIndex == 0 && !requireOwnModelDispatch(
                    entity, rendered, "atk0_stay09", 88)) return finish();
            if (edgeSpecialIndex >= 3 && !requireThirdPartyDispatch(
                    entity, rendered, "59012", "atk0_stay09", 49)) return finish();
        }
        rareDamageObserved |= target.getHitReactionSequence() > rareTargetReactionBefore
                && target.getLastHitWeaponId() == EDGE_SPECIAL_WEAPONS[edgeSpecialIndex]
                && target.getLastHitType() == WeaponHitType.SPECIAL_OR_STATUS;
        if (currentAnimationObserved && rareDamageObserved) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalActionCarrierTest] edge special unit {} rendered tail ANI {} and weapon {} cinematic hit",
                    EDGE_SPECIAL_UNITS[edgeSpecialIndex],
                    EDGE_SPECIAL_TAIL_ANIMATIONS[edgeSpecialIndex],
                    EDGE_SPECIAL_WEAPONS[edgeSpecialIndex]);
            edgeSpecialIndex++;
            advance(edgeSpecialIndex < EDGE_SPECIAL_UNITS.length
                    ? Stage.PREPARE_EDGE_SPECIAL : Stage.PREPARE_UNIT_10013);
        }
        return null;
    }

    private static Integer waitForUnit10013Action() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSyncedAttackFsmState() != AttackState.RANGE_ATTACK) {
            return null;
        }
        ResourceLocation rendered = UnitMeshRenderer.lastRenderedAnimation(entity.getId());
        if (rendered == null || !rendered.getPath().endsWith("/0830.ani")) return null;
        float renderedRate = UnitMeshRenderer.lastRenderedAnimationRate(entity.getId());
        if (Math.abs(renderedRate - 1.6f) > 0.00001f
                || Math.abs(entity.getSourceCombatAnimationPlaybackRate() - 1.6f) > 0.00001f
                || entity.getHealth() > entity.getMaxHealth() * 0.5f) {
            fail("unit 10013 HP-threshold mode physical key2 rate mismatch: rendered="
                    + renderedRate + " synced="
                    + entity.getSourceCombatAnimationPlaybackRate()
                    + " health=" + entity.getHealth() + "/" + entity.getMaxHealth());
        } else {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalActionCarrierTest] unit 10013 physical key2 rendered ANI 0830 at HP<=50 source-capped rate 1.6");
        }
        unit11127Step = 0;
        advance(Stage.PREPARE_UNIT_11127);
        return null;
    }

    private static Integer waitForUnit11127Action() {
        UnitEntity entity = currentMachine();
        if (entity == null
                || entity.getSyncedAttackFsmState() != AttackState.RANGE_ATTACK) {
            return null;
        }
        String expectedSha256 = unit11127Step == 0 ? "4f41c48fa64f85099b0dc3e047010f1a1181e768a0e8c2c7dafc990aa45d0d02" : "2cbfdbeab88da81a89b8b34ba9bc8d9b357f2361de4bb54ebae6f94b2a789e16";
        float baseRate = unit11127Step == 0 ? 2.653125047683716f : 3.03125f;
        // Unit 11127's source records carry the named ANI's literal AttackSpeed;
        // the current client then applies the same RangeType playback
        // multiplier consumed by ordinary shots.  Read that producer from
        // the live source slot instead of freezing an unadjusted fixture
        // constant (the action-carrier setup currently resolves 1.01).
        var weapon = entity.getAttackFSM().getWeaponSlot(1);
        float expectedRate = entity.getSourceAttackSkillModifiers(1)
                .effectiveOrdinaryPlaybackRate(
                        baseRate,
                        entity.getSourceCustomAttackPlaybackMultiplier(
                                weapon.getSourceProfile().rangeTypeRaw()));
        ResourceLocation rendered = UnitMeshRenderer.lastRenderedAnimation(
                entity.getId());
        if (rendered == null
                || !expectedSha256.equals(ArenaOriginalNames.fileStemSha256(rendered.getPath(), ".ani"))) {
            return null;
        }
        float renderedRate = UnitMeshRenderer.lastRenderedAnimationRate(
                entity.getId());
        if (Float.floatToRawIntBits(renderedRate)
                != Float.floatToRawIntBits(expectedRate)
                || Float.floatToRawIntBits(
                entity.getSourceCombatAnimationPlaybackRate())
                != Float.floatToRawIntBits(expectedRate)) {
            fail("unit 11127 named ANI rate mismatch step=" + unit11127Step
                    + " rendered=" + renderedRate + " expected=" + expectedRate);
            return finish();
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalActionCarrierTest] unit 11127 physical key{} rendered {}.ani at literal rate {}",
                unit11127Step == 0 ? 2 : 3, ArenaOriginalNames.fileStem(rendered.getPath(), ".ani"), expectedRate);
        if (unit11127Step == 0) {
            unit11127Step = 1;
            advance(Stage.WAIT_UNIT_11127_IDLE);
        } else {
            advance(Stage.COMPLETE);
        }
        return null;
    }

    private static Integer selectUnit11127Second() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        ArenaKeyboardFixture.tapSlot(2);
        if (entity.getWeaponSlot() == 2) {
            advance(Stage.ARM_UNIT_11127_SECOND);
        }
        return null;
    }

    private static Integer waitForIdleThen(Runnable action) {
        UnitEntity entity = currentMachine();
        if (entity != null && entity.getSyncedAttackFsmState() == AttackState.IDLE) {
            action.run();
        }
        return null;
    }

    private static void clickAttack() {
        ArenaRuntimeTests.pressPrimaryAttack();
    }

    /** A unit on its own body: the OBS carrier is its own model, with the literal action, event
     * count and the action's own ANI (native anrs name mapped into the model's namespace). */
    private static boolean requireOwnModelDispatch(UnitEntity entity,
            ResourceLocation rendered, String action, int eventCount) {
        var probe = UnitMeshRenderer.lastObsDispatch(entity);
        String model = entity.getUnitDefinition().getModelId();
        int observedCount = probe == null || probe.data() == null ? -1
                : probe.data().getEvents().values().stream().mapToInt(java.util.List::size).sum();
        String actionPath = "";
        try {
            if (probe != null && probe.data() != null)
                actionPath = dev.capsulearena.data.SourceAssetNamespace.animationPath(model, probe.data().getAnimationPath());
        } catch (IllegalArgumentException unadmitted) {
            actionPath = "";
        }
        if (probe == null || !model.equals(probe.carrier())
                || !action.equals(probe.action()) || !rendered.equals(probe.animation())
                || observedCount != eventCount || actionPath.isEmpty()
                || !rendered.getPath().endsWith("/" + actionPath)) {
            fail("actual renderer lost the unit's own OBS binding: unit=" + entity.getUnitId()
                    + " expected=" + model + ":" + action + " ANI=" + rendered
                    + " observed=" + probe + " events=" + observedCount + " path=" + actionPath);
            return false;
        }
        CapsuleArena.LOGGER.info("[ArenaBareMetalActionCarrierTest] actual OBS carrier={} action={} ANI={} events={}",
                probe.carrier(), probe.action(), rendered, observedCount);
        return true;
    }

    private static boolean requireThirdPartyDispatch(UnitEntity entity,
            ResourceLocation rendered, String block, String action, int eventCount) {
        var probe = UnitMeshRenderer.lastObsDispatch(entity);
        int observedCount = probe == null || probe.data() == null ? -1
                : probe.data().getEvents().values().stream().mapToInt(java.util.List::size).sum();
        if (probe == null || !("union-atad-" + block).equals(probe.carrier())
                || !action.equals(probe.action()) || !rendered.equals(probe.animation())
                || observedCount <= 0 || (eventCount >= 0 && eventCount != observedCount)
                || !probe.data().getAnimationPath().replace('\\', '/').toLowerCase()
                .endsWith("/" + rendered.getPath().substring(rendered.getPath().lastIndexOf('/') + 1))) {
            fail("actual renderer lost third-party OBS binding: unit=" + entity.getUnitId()
                    + " expected=" + block + ":" + action + " ANI=" + rendered
                    + " observed=" + probe + " events=" + observedCount);
            return false;
        }
        CapsuleArena.LOGGER.info("[ArenaBareMetalActionCarrierTest] actual OBS carrier={} action={} ANI={} events={}",
                probe.carrier(), probe.action(), rendered, observedCount);
        return true;
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null
                && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static UnitEntity fixtureTarget() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity owner = currentMachine();
        if (minecraft.level == null || owner == null) return null;
        return minecraft.level.getEntitiesOfClass(
                        UnitEntity.class,
                        owner.getBoundingBox().inflate(16.0),
                        candidate -> candidate != owner
                                && candidate.isAlive()
                                && "10001".equals(candidate.getUnitId()))
                .stream().max((left, right) -> Integer.compare(
                        left.getId(), right.getId())).orElse(null);
    }

    private static String rareTargetReport() {
        UnitEntity target = selectedRareTarget();
        return target == null ? "none id=" + rareTargetId
                : target.getId() + " health=" + target.getHealth() + "/" + rareTargetHealthBefore
                + " reactions=" + target.getHitReactionSequence() + "/" + rareTargetReactionBefore
                + " lastHitWeapon=" + target.getLastHitWeaponId() + " lastHitType=" + target.getLastHitType();
    }

    private static UnitEntity selectedRareTarget() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || rareTargetId < 0) return null;
        return minecraft.level.getEntity(rareTargetId) instanceof UnitEntity target
                ? target : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        meleeAttackAnimations.clear();
        CapsuleArena.LOGGER.info("[ArenaBareMetalActionCarrierTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalActionCarrierTest] {}", message);
    }

    private static Integer finish() {
        Minecraft.getInstance().options.keyUp.setDown(false);
        if (failures == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalActionCarrierTest] PASS physical keys 1/2/3/4 + left mouse -> unit 15030 10240 + unit 20016 16714 at adjusted rate 1.313/key4 held without a preparation action + unit 20014 18104 at adjusted rate 1.717/18105/18106/18129 + unit 21005 35756 + unit 22031 23281 + units 10205/10206 third-party OBS 59012/45046 + rare unit 15020 ANI 7770 with no contact + unit 10013 HP-threshold mode ANI 0830 at HP<=50 capped rate 1.6 + unit 11127 named ANIs of weapons 29404/29400; source message2/terminal receipt uses 7-tick continuation window and final terminal has no fixed recovery");
        }
        return failures;
    }

    private enum Stage {
        PREPARE_UNIT_15030,
        WAIT_UNIT_15030,
        ARM_UNIT_15030,
        WAIT_UNIT_15030_COMBO,
        WAIT_UNIT_15030_IDLE,
        PREPARE_UNIT_20016,
        WAIT_UNIT_20016,
        ARM_UNIT_20016,
        WAIT_UNIT_20016_ACTION,
        PREPARE_UNIT_20014,
        WAIT_UNIT_20014,
        ARM_UNIT_20014_BEAM,
        WAIT_UNIT_20014_BEAM,
        WAIT_UNIT_20014_IDLE,
        SELECT_UNIT_20014_MELEE,
        APPROACH_UNIT_20014_MELEE,
        ARM_UNIT_20014_MELEE,
        WAIT_UNIT_20014_MELEE,
        PREPARE_RARE_UNIT_15020,
        WAIT_RARE_UNIT_15020,
        ARM_RARE_UNIT_15020,
        WAIT_RARE_UNIT_15020_CONTACT,
        PREPARE_UNIT_20016_SPECIAL,
        WAIT_UNIT_20016_SPECIAL,
        ARM_UNIT_20016_SPECIAL,
        WAIT_UNIT_20016_SPECIAL_ACTION,
        PREPARE_EDGE_SPECIAL,
        WAIT_EDGE_SPECIAL,
        ARM_EDGE_SPECIAL,
        WAIT_EDGE_SPECIAL_RESULT,
        PREPARE_UNIT_10013,
        WAIT_UNIT_10013,
        ARM_UNIT_10013,
        WAIT_UNIT_10013_ACTION,
        PREPARE_UNIT_11127,
        WAIT_UNIT_11127,
        ARM_UNIT_11127,
        WAIT_UNIT_11127_ACTION,
        WAIT_UNIT_11127_IDLE,
        SELECT_UNIT_11127_SECOND,
        ARM_UNIT_11127_SECOND,
        WAIT_UNIT_11127_SECOND_ACTION,
        COMPLETE
    }
}
