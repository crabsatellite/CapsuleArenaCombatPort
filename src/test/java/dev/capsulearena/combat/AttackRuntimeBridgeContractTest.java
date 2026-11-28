package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class AttackRuntimeBridgeContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test void entityCommitPublishesCurrentBridgeWithoutAnotherFsmTick()throws IOException {
        String source=Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(source.contains("tickSourceControllers(serverFirstSourceMovementInput,serverInput,practiceBot,"));
        assertTrue(source.contains("attackFSM.publishCommittedState();\n            setAttackState"));
        assertTrue(source.contains("attackFSM.tick(currentTick);\n            attackFSM.publishCommittedState();\n            syncAttackFsmSnapshot();"));
        assertTrue(source.contains("&&(isOrdinarySpSlot(sourceSlot)||isActorDamageSpSlot(sourceSlot))"));
        int sound=source.indexOf("if(confirmationBeforeWord)presentationOwner.publishSourceHitConfirmationSound");
        int word=source.indexOf("presentationOwner.publishOrdinarySourceHitWord(target,sourceSlot,itemWeapon,feedback,multiPacket,contactKey,contactGuard)");
        assertTrue(sound>=0&&word>sound,"literal current contact sound precedes optional hit word");
        int guard=source.indexOf("boolean contactGuard = !cinematicFinal&&sourceContactShieldFlag(target, sourceSlot, multiPacket);");
        int damage=source.indexOf("if (senderAdmitted && target instanceof UnitEntity");
        assertTrue(guard>=0&&damage>guard&&word>damage,
                "the word's contact shield byte must be captured before any target damage/state commit");
    }

    @Test
    void attackFsmHasNoRuntimeTodoPlaceholders() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/combat/AttackFSM.java"));

        assertFalse(source.contains("TODO:"));
        assertTrue(source.contains("RuntimeBridge"));
        assertTrue(source.contains("runMeleeHitScan"));
        assertTrue(source.contains("spawnProjectile"));
        assertTrue(source.contains("projectileSpawnQueued = true"));
        assertTrue(source.contains("runtimeBridge.spawnProjectile"));
        assertTrue(source.contains("queuedProjectileReleaseTicks"));
        assertTrue(source.contains("queuedProjectileReleaseTicks = activeReleaseTick"));
        assertTrue(source.contains("animationEventFrameToMinecraftTicks"));
        assertTrue(source.contains("resolveAttackPlaybackRate"));
        assertTrue(source.contains("syncAnimation"));
        assertTrue(source.contains("syncMovementLock"));
        assertFalse(source.contains("setStaggerThreshold"));
        assertFalse(source.contains("healthDamage >= staggerThreshold"));
        assertTrue(source.contains("SourceUnitHurtState resolvedHurtState"));
        assertTrue(source.contains("resolvedHurtState.isKnockdown()"));
        assertFalse(source.contains("damage >= 20.0f"));
        assertTrue(source.contains("ArenaDamageFormula.compute"));
        assertFalse(source.contains("100.0f / (100.0f + defenseStat)"));
        assertTrue(source.contains("KnockbackHandler NOOP"));
        assertTrue(source.contains("knockbackHandler.apply(knockbackDir, knockbackSpeed, isKnockdown)"));
        assertTrue(source.contains("handler != null ? handler : KnockbackHandler.NOOP"));
        assertFalse(source.contains("Fallback: direct deltaMovement"));
        assertFalse(source.contains("owner.setDeltaMovement(knockbackVelocity)"));
        assertFalse(source.contains("no MovementFSM wired"));
    }

}
