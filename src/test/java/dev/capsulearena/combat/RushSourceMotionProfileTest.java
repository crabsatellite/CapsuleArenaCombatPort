package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import dev.capsulearena.animation.obs.AnimEventType;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.client.animation.AnimationClip;
import dev.capsulearena.format.ZoaAniParser;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;

class RushSourceMotionProfileTest {
    private static final Path MODEL = Path.of(
            ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/2248.mod"));
    private static final Path ANIMATIONS = Path.of(
            ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations"));

    @Test
    void unit17029PresentationActionsDoNotOwnRushUnitMotion() throws Exception {
        byte[] bytes = Files.readAllBytes(MODEL);
        var model = ZoaModParser.parse(bytes, "2248.mod");
        var store = ObsDataStore.parse(bytes, model.getKudizOffset());
        List<MotionEvent> motion = new ArrayList<>();
        for (String action : new String[]{"atk0_stay01", "atk0_stay02"}) {
            var animation = store.getAnimation(action);
            assertNotNull(animation, action);
            animation.getEvents().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                    .forEach(entry -> entry.getValue().stream()
                            .filter(event -> {
                                AnimEventType type = event.resolvedType();
                                return type == AnimEventType.FORWARD
                                        || type == AnimEventType.RIGHT
                                        || type == AnimEventType.UP
                                        || type == AnimEventType.POSITION;
                            })
                            .forEach(event -> motion.add(new MotionEvent(
                                    action, entry.getKey(), event.resolvedType(),
                                    event.resourceIndex, event.paramX, event.paramY,
                                    event.paramZ))));
        }
        assertEquals(List.of(8, 32, 43, 53, 64, 76, 84, 91, 98, 116, 42),
                motion.stream().map(MotionEvent::frame).toList());
        assertTrue(motion.stream().allMatch(event ->
                event.type() == AnimEventType.POSITION
                        && event.x() == 0.0f && event.y() == 10.0f
                        && event.z() == 0.0f));
        assertEquals(List.of(1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 5),
                motion.stream().map(MotionEvent::resourceIndex).toList());
    }

    private record MotionEvent(String action, int frame, AnimEventType type,
                               int resourceIndex, float x, float y, float z) {}

    @Test
    void unit15018ExactRushCarrierOwnsFourteenByTwoHundredOneForwardTemplate()
            throws Exception {
        Path modelPath = Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/2216.mod"));
        byte[] bytes = Files.readAllBytes(modelPath);
        var model = ZoaModParser.parse(bytes, "2216.mod");
        var store = ObsDataStore.parse(bytes, model.getKudizOffset());
        var prepare = store.getAnimation("atk00_stay01");
        var rush = store.getAnimation("atk00_stay02");
        assertNotNull(prepare);
        assertNotNull(rush);
        long prepareForward = prepare.getEvents().values().stream().flatMap(List::stream)
                .filter(event -> event.resolvedType() == AnimEventType.FORWARD
                        && event.resourceIndex == -1).count();
        List<MotionEvent> forward = new ArrayList<>();
        rush.getEvents().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                .forEach(entry -> entry.getValue().stream()
                        .filter(event -> event.resolvedType() == AnimEventType.FORWARD
                                && event.resourceIndex == -1)
                        .forEach(event -> forward.add(new MotionEvent(
                                "atk00_stay02", entry.getKey(), event.resolvedType(),
                                event.resourceIndex, event.paramX, event.paramY,
                                event.paramZ))));
        assertEquals(0, prepareForward);
        assertEquals(201, forward.size());
        assertEquals(4, forward.getFirst().frame());
        assertEquals(204, forward.getLast().frame());
        assertTrue(forward.stream().allMatch(event -> event.x() == 14.0f));
    }

    @Test
    void unit17029PresentationAniHasNoOwnerRootMotion() throws Exception {
        for (String id : new String[]{"12530", "12531"}) {
            var clip = new AnimationClip(ZoaAniParser.parse(
                    Files.readAllBytes(ANIMATIONS.resolve(id + ".ani")), id));
            for (int bone = 0; bone < clip.getBoneCount(); bone++) {
                if (clip.getParentIndex()[bone] >= 0) continue;
                float[] first = clip.getFramePosition(bone, 0);
                float[] last = clip.getFramePosition(bone, clip.getNumFrames());
                assertEquals(first[0], last[0], 0.0f,
                        id + ":" + clip.getBoneNames()[bone] + ":x");
                assertEquals(first[1], last[1], 0.0f,
                        id + ":" + clip.getBoneNames()[bone] + ":y");
                assertEquals(first[2], last[2], 0.0f,
                        id + ":" + clip.getBoneNames()[bone] + ":z");
                if ("NULL".equals(clip.getBoneNames()[bone])) {
                    assertEquals(0.0f, first[0], 0.0f);
                    assertEquals(0.0f, first[1], 0.0f);
                    assertEquals(0.0f, first[2], 0.0f);
                }
            }
        }
    }
}
