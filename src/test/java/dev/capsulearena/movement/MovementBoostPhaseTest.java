package dev.capsulearena.movement;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MovementBoostPhaseTest {
    @Test void startUsesLiteralAniEndNotFiveMinecraftTicks() {
        SourceMovementPhaseClock clock = new SourceMovementPhaseClock();
        clock.reset(15);
        for (int frame = 0; frame < 29; frame++) assertFalse(clock.advance(1));
        assertEquals(14.5, clock.frame());
        assertTrue(clock.advance(1));
    }

    @Test void liveRateChangesIntegrateWithoutRetimingAlreadyPlayedFrames() {
        SourceMovementPhaseClock clock = new SourceMovementPhaseClock();
        clock.reset(15);
        for (int frame = 0; frame < 12; frame++) assertFalse(clock.advance(1));
        for (int frame = 0; frame < 35; frame++) assertFalse(clock.advance(.5f));
        assertEquals(14.75, clock.frame());
        assertTrue(clock.advance(.5f));
    }

    @Test void endWiresFrictionAndAniCompletionNotLockedEntryAccelerationOrSpeedEpsilon() throws Exception {
        String source = Files.readString(Path.of("src/main/java/dev/capsulearena/movement/MovementFSM.java"));
        String end = source.substring(source.indexOf("public void boostEndUpdate("), source.indexOf("private void beginBoostAnimation("));
        assertTrue(end.contains("velocity = velocity.scale(terrainFriction)"));
        assertTrue(end.contains("advanceBoostAnimation(timingProfile.boostEndTicks())"));
        assertFalse(end.contains("desiredDirection"));
        assertFalse(end.contains("velocityMagnitude()"));
    }

    @Test void aniHeaderIsInclusiveAndMalformedHeadersAreRejected() throws Exception {
        byte[] header = Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/0644.ani")));
        assertEquals(15, SourceMovementPhaseClock.terminalFrame(header));
        assertThrows(IllegalArgumentException.class, () -> SourceMovementPhaseClock.terminalFrame(new byte[5]));
        header[0] = 'X';
        assertThrows(IllegalArgumentException.class, () -> SourceMovementPhaseClock.terminalFrame(header));
    }

    @Test void productionRendererAndRemotePublicationPreserveAllThreePhases() throws Exception {
        String renderer = Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("case BOOST_START, THRUST_START -> 1"));
        assertTrue(renderer.contains("case BOOST_END, THRUST_END -> 3"));
        assertTrue(renderer.contains("entity.getVisualBoostDirection()"));
        String entity = Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(entity.replaceAll("\\s+", "").contains("entityData.set(MOVEMENT_FSM_STATE,movementFSM.getCurrentState().getStateId())"));
        assertTrue(entity.contains("definition.getAnimationLocation(dev.capsulearena.data.AnimationSlot.fromId(action))"));
    }

    @Test void everyPackagedFormHasAllEightSourceStartAndEndAniDomains() throws Exception {
        Path root = Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
        int forms = 0, actions = 0;
        try (var files = Files.list(root.resolve("units"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                var animations = com.google.gson.JsonParser.parseString(Files.readString(file))
                        .getAsJsonObject().getAsJsonObject("animations");
                forms++;
                for (String axis : new String[]{"forward", "backward", "left", "right"}) {
                    for (String phase : new String[]{"01", "03"}) {
                        String action = "boost_" + axis + "_" + phase;
                        assertTrue(animations.has(action), file + ": " + action);
                        try (var input = Files.newInputStream(root.resolve("animations")
                                .resolve(animations.get(action).getAsString() + ".ani"))) {
                            assertTrue(SourceMovementPhaseClock.terminalFrame(input.readNBytes(13)) > 0,
                                    file + ": " + action);
                        }
                        actions++;
                    }
                }
            }
        }
        assertEquals(1111, forms);
        assertEquals(8888, actions);
    }
}
