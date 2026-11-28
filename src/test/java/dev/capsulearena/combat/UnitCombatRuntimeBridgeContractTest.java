package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class UnitCombatRuntimeBridgeContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void logicalAdmissionRateAndLiveObsRateHaveSeparateReplicationFields() throws IOException {
        String source = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        String logical = source.substring(source.indexOf("public float getSourceCombatAnimationPlaybackRate()"),
                source.indexOf("public float getSourceCombatPlaybackRate()"));
        assertTrue(logical.contains("attackFSM.getActivePlaybackRate()"));
        assertTrue(logical.contains("entityData.get(ATTACK_LOGICAL_RATE_BITS)"));
        assertFalse(logical.contains("entityData.get(ATTACK_PLAYBACK_RATE_BITS)"));
        assertTrue(source.contains("builder.define(ATTACK_LOGICAL_RATE_BITS, Float.floatToRawIntBits(1.0f))"));
        assertTrue(source.contains("entityData.set(ATTACK_LOGICAL_RATE_BITS,"));
    }

    @Test
    void machineEntityWiresAttackRuntimeBridgeIntoWorldBehavior() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));

        assertTrue(source.contains("attackFSM.setRuntimeBridge(new UnitAttackRuntimeBridge(attackFSM))"));
        assertTrue(source.contains("class UnitAttackRuntimeBridge implements AttackFSM.RuntimeBridge"));
        assertTrue(source.contains("runMeleeHitScan"));
        assertTrue(source.contains("runRangedHitScan"));
        assertTrue(source.contains("applyCombatHit"));
        assertTrue(source.contains("targetMachine.getAttackFSM().handleHit"));
        assertTrue(source.contains("target.hurt(level().damageSources().mobAttack(this), damage)"));
        assertTrue(source.contains("attackFSM.setKnockbackHandler((dir, speed, isKnockdown) ->"));
        assertTrue(source.contains("movementFSM.requestHitReaction(dir,speed,isKnockdown)"));
        assertTrue(source.contains("attackFSM.commitSourceMovementReaction(clock.knockdown())"));
        assertFalse(source.contains("movementFSM.hurtInit(dir, speed)"),"a contact requests MOVE, never immediately enters its victim action");
        assertTrue(source.contains("createWeaponSlot(def, 0"));
        assertTrue(source.contains("UnitDefinition.CombatWeapon"));
        assertFalse(source.contains("attackFSM.setStaggerThreshold"));
        assertTrue(source.contains("reaction.unitHurtState()"));
        assertTrue(source.contains("int sourcePacketDamage = ArenaStatAdapter.toSourceDamage(packetDamage)"));
        assertTrue(source.contains("SourceEquipmentSkillRegistry.resolveAttackPacketDamage("));
        assertTrue(source.contains("packetDamage, getUnitAttack(), defense, typeMultiplier"));
        assertTrue(source.contains("SourceUnitAffinity.runtimeTypeForActiveLoadout("));
        assertTrue(source.contains("originalOwner.calculateSourceActorDamagePacket(this,bank,origin,target"));
        assertFalse(source.contains("getUnitType().getDamageMultiplier"));
        assertTrue(source.contains("generated per-unit weapon slots"));
        assertFalse(source.contains("unitAttack / 100.0f"));
        assertFalse(source.contains("placeholder weapon stats"));
        assertFalse(source.contains("These are placeholder values"));
        assertFalse(source.contains("AttackFSM.RuntimeBridge.NOOP"));
    }

    @Test
    void attackMovementLockIsReplicatedToControllingClient() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));

        assertTrue(source.contains("ATTACK_MOVEMENT_LOCKED"));
        assertTrue(source.contains("builder.define(ATTACK_MOVEMENT_LOCKED, false)"));
        assertTrue(source.contains("setAttackMovementLocked(movementLocked)"));
        assertTrue(source.contains("isAttackMovementLocked()"));
        assertTrue(source.contains("getAttackState() != ATTACK_NONE"));
    }

    @Test
    void completeReplicationTupleAdmitsJumpBeforeOffscreenInterruptionDiscard()
            throws IOException {
        String entity = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        String callback = entity.substring(
                entity.indexOf("public void onSyncedDataUpdated(List<"),
                entity.indexOf("public void onSyncedDataUpdated(EntityDataAccessor"));
        int committed = callback.indexOf("super.onSyncedDataUpdated(values);");
        int admitted = callback.indexOf("getAuthoritativeSourceJumpSnapshot();");
        int discarded = callback.indexOf(
                "if(isSourceJumpPresentationInterrupted())discardSourceJumpTerminalPresentation();");
        assertTrue(committed >= 0 && committed < admitted,
                "the complete native tuple must be committed before authority admission");
        assertTrue(admitted < discarded,
                "a terminal in the same packet must be admitted before interruption closes it");

        String interruption = entity.substring(
                entity.indexOf("public boolean isSourceJumpPresentationInterrupted()"),
                entity.indexOf("public int getSourceJumpActionState()"));
        assertTrue(interruption.contains("!isAlive()"));
        assertTrue(interruption.contains("isSourceRespawning()"));
        assertTrue(interruption.contains("isSourceReactionMovementLocked()"));
        assertTrue(interruption.contains("getMovementState()==STATE_TRANSFORM"));
        assertTrue(interruption.contains("isSourceCombatItemActionActive()"));
        assertTrue(interruption.contains(
                "getSyncedAttackFsmState()!=AttackState.IDLE&&!isSourceRangedRawRetained()"));

        String renderer = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        String jumpSelection = renderer.substring(
                renderer.indexOf("entity.getAuthoritativeSourceJumpSnapshot();"),
                renderer.indexOf("var jumpAuthority=entity.getSourceJumpPresentationSnapshot(partialTick);"));
        assertTrue(jumpSelection.contains("entity.isSourceJumpPresentationInterrupted()"),
                "visible draws and offscreen replication must share one interruption policy");
    }

    @Test
    void emptyRangedSpecialReplyDoesNotStartCinematicOrMeleeAcquisition() throws IOException {
        String entity = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        String ranged = entity.substring(entity.indexOf("private void runSpecialRangedImpact("),
                entity.indexOf("private void updateSourceFakeFunnelSpecial"));
        assertTrue(ranged.contains("p.configureMoving(this,slot,start,ray.endpoint().subtract(start)"));
        assertTrue(ranged.contains("p.setSourceRangedSpecialControl(member==nodes.size()-1)"));
        assertTrue(ranged.contains("projectile.getId()!=sourceRangedSpecialProjectileId"));
        assertTrue(ranged.contains("if(!collision){finishSourceRangedMiss(tickCount)"));
        assertTrue(ranged.contains("if (specialAttackSession.getAffectedTargetCount() == 0)"));
        assertFalse(ranged.contains("spawnDeliveryEnvelope(slot, ray, false)"),"ranged-special contact cannot be adjudicated at release");
        assertTrue(ranged.contains("setWeaponSlot(bank.defaultSlot())"));
        String fsm = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/combat/AttackFSM.java"));
        String miss = fsm.substring(fsm.indexOf("public void finishSourceRangedMiss("),
                fsm.indexOf("public void finishExternalSpecialHurt("));
        assertTrue(miss.contains("currentState != AttackState.SPECIAL_RANGED_ATTACK"));
        assertTrue(miss.contains("doEnterState(AttackState.IDLE, currentTick)"));
        assertFalse(miss.contains("doEnterState(AttackState.LOCK_ON"));
        assertTrue(fsm.contains("!runtimeBridge.sourceRangedSpecialFeedbackPending(owner)"));
        assertTrue(fsm.contains("source-ranged-special-preparation-ATTACK_POINT"));
        assertTrue(fsm.contains("for(int substep=0;substep<3;substep++)"));
        assertTrue(fsm.contains("rangedPreparationSourceUpdate+1"));
        String renderer=Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("getSourceRangedPreparationTiming(entity.getCombatAnimationToken()"));
    }
}
