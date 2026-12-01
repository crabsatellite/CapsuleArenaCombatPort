package dev.capsulearena.entity;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LocalMeleeStartTokenTest {
    @Test
    void localMeleeStartCarriesAndConsumesSelectedToken() throws Exception {
        String entity = Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(entity.contains("LivingEntity target, String token, String animation, float playbackRate"));
        assertTrue(entity.contains("localMeleeStart = new LocalMeleeStart(pilot, getUnitId(), slot, getCombatActionSequence(), target,\n                animKey,")
                || entity.contains("animKey, animation, weapon.getSourceAnimationPlaybackRate(animKey)"));
        String renderer = Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("String meleeToken = meleeStart.token();"));
        assertTrue(renderer.contains(": meleeStart != null ? meleeStart.token()"));
        assertTrue(renderer.contains("\"dash02\".equals(localMeleeStart.token())"));
        assertTrue(renderer.contains("case UnitEntity.STATE_HOVER,UnitEntity.STATE_FLIGHT,UnitEntity.STATE_AIRBORNE -> AnimationSlot.JUMP_02;"));
    }
}
