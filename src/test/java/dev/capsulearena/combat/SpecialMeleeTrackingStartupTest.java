package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

final class SpecialMeleeTrackingStartupTest {
    private static boolean hasContentIdentity() {
        try {
            dev.capsulearena.content.ContentIdentity.get();
            return true;
        } catch (IllegalStateException ignored) {
            return false;
        }
    }

    @Test
    void nonThrowingActionFrameLookupReturnsZeroWhenUnregistered() {
        Assumptions.assumeTrue(hasContentIdentity(), "Requires content-identity.json");
        assertEquals(0, SourceActionControlRegistry.tryInclusiveAnimationFrames(null));
        assertEquals(0, SourceActionControlRegistry.tryInclusiveAnimationFrames(""));
        assertEquals(0, SourceActionControlRegistry.tryInclusiveAnimationFrames("nonexistent_999999"));
    }

    @Test
    void weaponSlotPreservesBoundTrackingActionFramesIndependentlyOfCooldown() {
        WeaponSourceProfile profile = new WeaponSourceProfile(
                2, 1, 0, 800, 0, 0,
                "atk0_dash01", "atk0_dash02", 0.0f, 1.0f,
                0, 0, 300, 1, 0, 0, 0, 0, 1,
                0.0f, 0.0f, 0.0f, "", "", "", "", "", "", "",
                0, "", "", Map.of(), "", 1.0f, "", "", "",
                0.0f, 0, 0, 0, "", 0.0f,
                List.of(), "not-applicable", ProjectileSubWeaponProfile.UNRESOLVED,
                "source-literal-runtime-adapter-open");
        WeaponSlot specialWithTracking = new WeaponSlot(
                WeaponType.MELEE, WeaponRank.C, 240.0f, 20.0f,
                1, 100, 4, Map.of("lock_on", "0630", "dash02", "0631"),
                WeaponHitType.SPECIAL_OR_STATUS, WeaponDeliveryKind.SPECIAL_MELEE,
                SpecialAttackFamily.SPECIAL_MELEE, 43500, profile, 0)
                .withSourceAnimationFrames(Map.of("lock_on", 11, "dash02", 11));

        assertEquals(11, specialWithTracking.getSourceAnimationFrames("lock_on"));
        assertEquals(11, specialWithTracking.getSourceAnimationFrames("dash02"));
        assertEquals(0, specialWithTracking.getSourceAnimationFrames("missing"));
    }

    @Test
    void lockOnDoesNotFallBackToCooldownTicksAndEntityRendererBindTrackingActions() throws Exception {
        String fsm = Files.readString(Path.of("src/main/java/dev/capsulearena/combat/AttackFSM.java"));
        assertTrue(fsm.contains("if (state == AttackState.LOCK_ON) {"));
        assertTrue(fsm.contains("return 1;") || fsm.contains("return lockOnDuration;"));

        String entity = Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(entity.contains("bindSpecialTrackingAction(\"lock_on\""));
        assertTrue(entity.contains("bindSpecialTrackingAction(\"dash02\""));

        String renderer = Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("resolveTrackingSlot(entity, true)"));
        assertTrue(renderer.contains("resolveTrackingSlot(entity, false)"));
        assertTrue(renderer.contains("AnimationSlot.ATK0_DASH01"));
        assertTrue(renderer.contains("AnimationSlot.ATK0_DASH02"));
        assertTrue(renderer.contains("AnimationSlot.ATK01_DASH01"));
        assertTrue(renderer.contains("AnimationSlot.ATK01_DASH02"));
        assertFalse(Files.readString(Path.of("src/main/java/dev/capsulearena/data/UnitDefinition.java"))
                .contains("bindSpecialTrackingAction"));
    }
}
