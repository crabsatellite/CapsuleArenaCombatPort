package dev.capsulearena.client.animation;

import dev.capsulearena.format.ZoaAniFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.BeforeEach;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link AnimationState} and {@link AnimationMixer}.
 * Verifies playback timing, looping vs clamping, and crossfade blending.
 */
class AnimationStateTest {

    /**
     * Build a minimal AnimationClip for testing (no real bone data needed,
     * just frame count).
     */
    static AnimationClip makeClip(String name, int numFrames, int boneCount) {
        var bones = new java.util.ArrayList<ZoaAniFile.AniBone>();
        for (int b = 0; b < boneCount; b++) {
            float[] localTM = AnimationSampler.identityCopy();
            float[] worldTM = AnimationSampler.identityCopy();
            float[] scale = {1, 1, 1};
            float[] quat = {0, 0, 0, 1};
            float[] pos = {0, (float) b, 0}; // different position per bone for hierarchy
            // Set world position for non-root bones
            worldTM[13] = (float) b;

            List<ZoaAniFile.AniKeyframe> scaleKeys = List.of(
                    new ZoaAniFile.AniKeyframe(0, numFrames, new float[]{1, 1, 1}));
            List<ZoaAniFile.AniKeyframe> rotKeys = new java.util.ArrayList<>();
            // Create per-frame rotation keys for animated bones (bone 1+)
            if (b > 0 && numFrames > 0) {
                for (int f = 0; f <= numFrames; f++) {
                    float angle = (float) (f * Math.PI / (2 * numFrames)); // 0 to 90°
                    float sinA = (float) Math.sin(angle / 2);
                    float cosA = (float) Math.cos(angle / 2);
                    rotKeys.add(new ZoaAniFile.AniKeyframe(f, f,
                            new float[]{0, sinA, 0, cosA})); // rotate around Y
                }
            } else {
                rotKeys.add(new ZoaAniFile.AniKeyframe(0, numFrames,
                        new float[]{0, 0, 0, 1}));
            }
            List<ZoaAniFile.AniKeyframe> posKeys = List.of(
                    new ZoaAniFile.AniKeyframe(0, numFrames, pos.clone()));

            bones.add(new ZoaAniFile.AniBone(b, "Bone" + b,
                    localTM, worldTM, scale, quat, pos,
                    scaleKeys, rotKeys, posKeys));
        }
        return new AnimationClip(new ZoaAniFile(3, numFrames, bones, name));
    }

    // =========================================================================
    // AnimationState tests
    // =========================================================================

    @Nested
    @DisplayName("AnimationState")
    class StateTests {

        AnimationState state;
        AnimationClip clip;

        @BeforeEach
        void setUp() {
            state = new AnimationState();
            clip = makeClip("test", 30, 2); // 31 frames, ~1 second at 30fps
        }

        @Test
        @DisplayName("Initial state is inactive")
        void initialInactive() {
            assertFalse(state.isActive());
            assertNull(state.getClip());
            assertEquals(0.0f, state.getCurrentFrame());
        }

        @Test
        @DisplayName("play() activates and resets time")
        void playActivates() {
            state.play(clip, true, 1.0f);
            assertTrue(state.isActive());
            assertSame(clip, state.getClip());
            assertEquals(0.0f, state.getCurrentFrame());
            assertFalse(state.isFinished());
        }

        @Test
        @DisplayName("Looping animation wraps around")
        void loopingWraps() {
            state.play(clip, true, 1.0f);
            // Advance 1 second = 20 MC ticks = 30 original frames
            state.update(20.0f);
            float frame = state.getCurrentFrame();
            assertEquals(0f, frame, "native loops reset at last-frame index30, not storage count31");
        }

        @Test
        @DisplayName("Looping animation loops past total frames")
        void loopingPastEnd() {
            state.play(clip, true, 1.0f);
            // Advance 2 seconds = 40 MC ticks = 60 original frames
            state.update(40.0f);
            float frame = state.getCurrentFrame();
            assertEquals(0f, frame, "native drops the entire loop overshoot rather than preserving modulo remainder");
        }

        @Test
        @DisplayName("One-shot animation clamps at last frame")
        void oneShotClamps() {
            state.play(clip, false, 1.0f);
            // Advance well past the end
            state.update(60.0f); // 3 seconds
            float frame = state.getCurrentFrame();
            assertEquals(clip.getFrameCount() - 1, frame, 0.01f,
                    "One-shot should clamp to last frame");
            assertTrue(state.isFinished());
        }

        @Test
        @DisplayName("One-shot animation does not advance after finished")
        void oneShotStaysFinished() {
            state.play(clip, false, 1.0f);
            state.update(60.0f);
            assertTrue(state.isFinished());

            float frameBefore = state.getCurrentFrame();
            state.update(10.0f); // try to advance more
            assertEquals(frameBefore, state.getCurrentFrame(), 0.01f,
                    "Should not advance after finished");
        }

        @Test
        @DisplayName("Speed multiplier scales frame rate")
        void speedMultiplier() {
            state.play(clip, true, 2.0f);
            // 0.5 seconds at 2x speed = same as 1 second normal
            state.update(5.0f); // 0.25 seconds
            float frame = state.getCurrentFrame();
            assertEquals(15.0f, frame, 0.0001f, "2x advances fifteen frames in a quarter second");
            state.update(5.0f);
            assertEquals(0.0f, state.getCurrentFrame(), "the second quarter second reaches native terminal30 and wraps to zero");
        }

        @Test
        @DisplayName("Changing speed integrates from the current frame without retiming history")
        void speedChangeIsNotRetroactive() {
            state.play(clip, false, 1.0f);
            state.update(10.0f);
            assertEquals(15.0f, state.getCurrentFrame(), 0.001f);
            state.setSpeed(2.0f);
            state.update(1.0f);
            assertEquals(18.0f, state.getCurrentFrame(), 0.001f,
                    "one 20 TPS tick at 2x adds three source frames");
        }

        @Test
        @DisplayName("Unit 15018 Rush PLAYRATE segments cross 205 then finish at 240")
        void unit15018RushDynamicPlayback() {
            AnimationClip rush = makeClip("unit15018_rush_combo", 240, 1);
            state.play(rush, false, 1.0738255f);
            state.setSpeedSchedule(List.of(
                    new AnimationState.SpeedSegment(0, 205, 1.0f),
                    new AnimationState.SpeedSegment(205, 240, 2.0f)));
            state.update(205.0f / AnimationState.FRAME_RATE_RATIO);
            assertEquals(205.0f, state.getCurrentFrame(), 0.001f);
            assertEquals(2.0f, state.getSpeed(), 0.0f);
            state.update(35.0f / (AnimationState.FRAME_RATE_RATIO * 2.0f));
            assertEquals(240.0f, state.getCurrentFrame(), 0.001f);
            assertTrue(state.isFinished());
        }

        @Test
        @DisplayName("Unit 22055 Rush crosses both 1x to 8x to 1x segments in one update")
        void unit22055RushDynamicPlayback() {
            AnimationClip rush = makeClip("unit22055_rush_combo", 240, 1);
            state.play(rush, false, 1.0958904f);
            state.setSpeedSchedule(List.of(
                    new AnimationState.SpeedSegment(0, 205, 1.0f),
                    new AnimationState.SpeedSegment(205, 230, 8.0f),
                    new AnimationState.SpeedSegment(230, 240, 1.0f)));
            float exactTicks = (205.0f + 25.0f / 8.0f + 10.0f)
                    / AnimationState.FRAME_RATE_RATIO;
            state.update(exactTicks);
            assertEquals(240.0f, state.getCurrentFrame(), 0.002f);
            assertTrue(state.isFinished());
        }

        @Test
        @DisplayName("play(null) clears state")
        void playNullClears() {
            state.play(clip, true, 1.0f);
            state.play(null, false, 1.0f);
            assertFalse(state.isActive());
        }

        @Test
        @DisplayName("Weight defaults to 1.0")
        void defaultWeight() {
            state.play(clip, true, 1.0f);
            assertEquals(1.0f, state.getWeight());
        }

        @Test
        @DisplayName("setWeight updates weight")
        void setWeightWorks() {
            state.play(clip, true, 1.0f);
            state.setWeight(0.5f);
            assertEquals(0.5f, state.getWeight());
        }
    }

    // =========================================================================
    // AnimationMixer tests
    // =========================================================================

    @Nested
    @DisplayName("AnimationMixer")
    class MixerTests {

        AnimationMixer mixer;
        AnimationClip clipA;
        AnimationClip clipB;

        @BeforeEach
        void setUp() {
            mixer = new AnimationMixer();
            clipA = makeClip("clipA", 30, 2);
            clipB = makeClip("clipB", 20, 2);
        }

        @Test
        @DisplayName("playImmediate sets primary with no transition")
        void playImmediateNoTransition() {
            mixer.playImmediate(clipA, true, 1.0f);
            assertFalse(mixer.isTransitioning());
            assertSame(clipA, mixer.getPrimary().getClip());
            assertEquals(1.0f, mixer.getPrimary().getWeight());
        }

        @Test
        @DisplayName("play() with fade starts crossfade transition")
        void playWithFade() {
            mixer.playImmediate(clipA, true, 1.0f);
            mixer.play(clipB, true, 1.0f, 0.2f);
            assertTrue(mixer.isTransitioning());
            assertSame(clipB, mixer.getPrimary().getClip());
            assertSame(clipA, mixer.getOutgoing().getClip());
        }

        @Test
        @DisplayName("Crossfade weights interpolate correctly")
        void crossfadeWeights() {
            mixer.playImmediate(clipA, true, 1.0f);
            mixer.play(clipB, true, 1.0f, 1.0f); // 1 second fade

            // At midpoint of 1-second fade
            mixer.update(10.0f); // 0.5 seconds in MC ticks
            float primaryWeight = mixer.getPrimary().getWeight();
            float outgoingWeight = mixer.getOutgoing().getWeight();
            assertTrue(primaryWeight > 0.4f && primaryWeight < 0.6f,
                    "Primary weight at 0.5s should be ~0.5, was " + primaryWeight);
            assertTrue(outgoingWeight > 0.4f && outgoingWeight < 0.6f,
                    "Outgoing weight at 0.5s should be ~0.5, was " + outgoingWeight);
            assertEquals(1.0f, primaryWeight + outgoingWeight, 0.01f,
                    "Weights should sum to 1.0");
        }

        @Test
        @DisplayName("Crossfade completes and clears outgoing")
        void crossfadeCompletes() {
            mixer.playImmediate(clipA, true, 1.0f);
            mixer.play(clipB, true, 1.0f, 0.5f); // 0.5 second fade

            // Advance well past the fade duration
            mixer.update(20.0f); // 1 second
            assertFalse(mixer.isTransitioning());
            assertEquals(1.0f, mixer.getPrimary().getWeight());
            assertNull(mixer.getOutgoing().getClip());
        }

        @Test
        @DisplayName("play() on inactive mixer does immediate (no fade)")
        void firstPlayIsImmediate() {
            mixer.play(clipA, true, 1.0f, 0.5f);
            assertFalse(mixer.isTransitioning(),
                    "First animation should start immediately, no crossfade");
        }

        @Test
        @DisplayName("play() with 0 fade duration is immediate")
        void zeroFadeIsImmediate() {
            mixer.playImmediate(clipA, true, 1.0f);
            mixer.play(clipB, true, 1.0f, 0.0f);
            assertFalse(mixer.isTransitioning());
            assertSame(clipB, mixer.getPrimary().getClip());
        }

        @Test
        @DisplayName("isFinished reflects primary animation state")
        void isFinishedReflectsPrimary() {
            mixer.playImmediate(clipA, false, 1.0f); // one-shot
            assertFalse(mixer.isFinished());
            mixer.update(60.0f); // 3 seconds, way past 1-second animation
            assertTrue(mixer.isFinished());
        }

        @Test
        @DisplayName("sample() produces valid pose from single animation")
        void sampleSingleAnimation() {
            mixer.playImmediate(clipA, true, 1.0f);
            mixer.update(5.0f); // advance a bit

            SkeletonPose pose = new SkeletonPose(clipA.getBoneCount());
            mixer.sample(pose);

            // The pose should have valid world TMs (not all zeros)
            float[] worldTM = pose.getWorldTM(0);
            assertNotNull(worldTM);
            // Root bone should have some non-zero content
            boolean hasNonZero = false;
            for (float v : worldTM) {
                if (Math.abs(v) > EPSILON) {
                    hasNonZero = true;
                    break;
                }
            }
            assertTrue(hasNonZero, "Root bone world TM should not be all zeros");
        }

        @Test
        @DisplayName("sample() during crossfade produces blended pose")
        void sampleDuringCrossfade() {
            mixer.playImmediate(clipA, true, 1.0f);
            mixer.update(5.0f); // let A play a bit

            mixer.play(clipB, true, 1.0f, 1.0f); // start 1s crossfade
            mixer.update(10.0f); // 0.5s into fade

            // Need a pose big enough for both clips
            int maxBones = Math.max(clipA.getBoneCount(), clipB.getBoneCount());
            SkeletonPose pose = new SkeletonPose(maxBones);
            mixer.sample(pose);

            // Should not throw and should produce non-zero world TMs
            float[] worldTM = pose.getWorldTM(0);
            assertNotNull(worldTM);
            boolean hasNonZero = false;
            for (float v : worldTM) {
                if (Math.abs(v) > EPSILON) {
                    hasNonZero = true;
                    break;
                }
            }
            assertTrue(hasNonZero, "Blended pose should not be all zeros");
        }
    }

    private static final float EPSILON = 1e-4f;
}
