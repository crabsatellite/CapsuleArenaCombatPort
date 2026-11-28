package dev.capsulearena.animation.obs;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.List;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ObsAnimationDataPathTest {

    @Test
    void storesResolvedAnimationPathFromKudizMetadata() {
        ObsAnimationData data = new ObsAnimationData("run_forward", "anrs/0618.ani", 0, Map.of());

        assertEquals("run_forward", data.getAnimationName());
        assertEquals("anrs/0618.ani", data.getAnimationPath());
        assertTrue(data.toString().contains("anrs/0618.ani"));
    }

    @Test
    void legacyConstructorKeepsEmptyPathForCallersWithoutKudizMetadata() {
        ObsAnimationData data = new ObsAnimationData("Global_Script", 0, Map.of());

        assertEquals("", data.getAnimationPath());
        assertTrue(data.isGlobalScript());
    }

    @Test
    void renderCatchupDoesNotLoseEventsBeyondSixteenFramesOrDuplicateTheEndpoint() {
        AnimEventDef first = event(1), second = event(2), late = event(3), global = event(4);
        var data = new ObsAnimationData("attack", 0, Map.of(
                -1, List.of(global), 0, List.of(first), 17, List.of(second, second),
                200_000, List.of(late)));
        assertEquals(List.of(first, second, second, late),
                data.getEventsBetweenFrames(-1, Integer.MAX_VALUE));
        assertEquals(List.of(second, second), data.getEventsBetweenFrames(0, 17));
        assertEquals(List.of(late), data.getEventsBetweenFrames(17, Integer.MAX_VALUE));
        assertEquals(List.of(), data.getEventsBetweenFrames(17, 17));
        assertEquals(List.of(), data.getEventsBetweenFrames(17, 2));
        assertEquals(List.of(), data.getEventsBetweenFrames(-2, -1));
    }

    private static AnimEventDef event(int resource) {
        var bytes = ByteBuffer.allocate(0xAC).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0, resource);
        return AnimEventDef.parse(bytes, 0);
    }
}
