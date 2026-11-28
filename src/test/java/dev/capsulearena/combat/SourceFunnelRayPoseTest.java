package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.animation.AnimationClip;
import dev.capsulearena.client.animation.AnimationSampler;
import dev.capsulearena.client.animation.SkeletonPose;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaAniParser;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SourceFunnelRayPoseTest {
    private static final Path RESOURCE_ROOT = Path.of("content/original");
    private static final Path ORIGINAL_ROOT =
            RESOURCE_ROOT.resolve(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));

    private static SourceFunnelRayPose.PackagedAssets assets() {
        return SourceFunnelRayPose.PackagedAssets.fromDirectory(RESOURCE_ROOT);
    }

    @Test
    void anActuallyAbsentPackagedNodeReturnsOnlyTheActorScenePositionDisposition()
            throws Exception {
        SourceFunnelRayPose sampler =
                SourceFunnelRayPose.openPackaged("mdrs\\2082.mod", assets());
        assertFalse(sampler.hasNamedAnchor());
        var fallback = assertInstanceOf(
                SourceFunnelRayPose.ActorSceneFallback.class, sampler.currentPose());
        assertEquals(
                SourceFunnelRayPose.OriginSource.ACTOR_SCENE_POSITION,
                fallback.originSource());
        assertEquals(
                SourceFunnelRayPose.DirectionSource.ACTOR_SCENE_FORWARD,
                fallback.directionSource());
        assertEquals(
                SourceFunnelRayPose.PoseSource.NOT_REQUIRED_NODE_ABSENT,
                fallback.poseSource());
        assertEquals(-1, sampler.anchorNodeIndex());
        assertEquals(-1, sampler.anchorParentIndex());
        assertSame(fallback, sampler.sample("pose-is-not-required-for-absent-node", 10.0f));
    }

    @Test
    void currentPoseStartsAtTheLiteralLoadedMatrixWithoutAnInventedAniUpdate()
            throws Exception {
        String modelPath = "mdrs\\2445.mod";
        byte[] bytes = Files.readAllBytes(ORIGINAL_ROOT.resolve("models/2445.mod"));
        var source = ZoaModParser.parse(bytes, "2445.mod");
        var sourceAnchor = source.getBones().stream()
                .filter(bone -> bone.getName().equals(SourceFunnelRayPose.ANCHOR_NODE))
                .findFirst().orElseThrow();

        SourceFunnelRayPose sampler =
                SourceFunnelRayPose.openPackaged(modelPath, assets());
        var loaded = assertInstanceOf(
                SourceFunnelRayPose.NamedAnchor.class, sampler.currentPose());

        assertEquals(-1, loaded.parentIndex());
        assertTrue(Float.isNaN(loaded.sourceFrame()));
        assertEquals("", loaded.action());
        assertEquals("", loaded.animationAssetPath());
        assertArrayEquals(sourceAnchor.getLocalTM(), loaded.localMatrix().copy(), 0.0f);
        assertArrayEquals(sourceAnchor.getWorldTM(), loaded.modelMatrix().copy(), 0.0f);
        assertEquals(0.0f, loaded.modelPoint().x(), 0.0f);
        assertEquals(2.224f, loaded.modelPoint().y(), 0.0f);
        assertEquals(0.0f, loaded.modelPoint().z(), 0.0f);
    }

    @Test
    void successiveActionFramesUseTheExactLiveModelParentChainForANonRootAnchor()
            throws Exception {
        String sourceModelPath = "mdrs\\2193.mod";
        byte[] modelBytes = Files.readAllBytes(ORIGINAL_ROOT.resolve("models/2193.mod"));
        var parsed = ZoaModParser.parse(modelBytes, "2193.mod");
        ObsDataStore obs = ObsDataStore.parse(modelBytes, parsed.getKudizOffset());
        BakedArenaModel model = new BakedArenaModel(parsed, obs);
        int anchorIndex = model.sourceIndex(
                model.getSourceNodeByExactName(SourceFunnelRayPose.ANCHOR_NODE));
        int parentIndex = model.getAllBones().get(anchorIndex).parentIdx;
        assertEquals(3, anchorIndex);
        assertEquals(2, parentIndex);

        var actionData = obs.getAnimation("funnel_atk");
        assertNotNull(actionData);
        assertNotNull(obs.getAnimation("funnel_wait"));
        assertEquals(
                actionData.getAnimationPath(),
                obs.getAnimation("funnel_wait").getAnimationPath());
        String animationFile = actionData.getAnimationPath().replace('\\', '/');
        animationFile = animationFile.substring(animationFile.lastIndexOf('/') + 1);
        AnimationClip clip = new AnimationClip(ZoaAniParser.parse(
                Files.readAllBytes(ORIGINAL_ROOT.resolve("animations").resolve(animationFile)),
                animationFile));

        AnimationBinding expectedLoaded = AnimationBinding.sourceModelLoadedPose(model);
        float[][] expectedWorld = expectedLoaded.copyCurrentWorldPose();
        float[][] expectedSqt = expectedLoaded.copyCurrentSourceSqtPose();

        SourceFunnelRayPose sampler =
                SourceFunnelRayPose.openPackaged(sourceModelPath, assets());
        SourceFunnelRayPose parked =
                SourceFunnelRayPose.openPackaged(sourceModelPath, assets());
        float[] parkedLoadedMatrix = ((SourceFunnelRayPose.NamedAnchor) parked.currentPose())
                .modelMatrix().copy();

        List<String> actions = List.of("funnel_wait", "funnel_atk", "funnel_atk");
        List<Float> frames = List.of(0.0f, 10.0f, 17.5f);
        for (int update = 0; update < frames.size(); update++) {
            float frame = frames.get(update);
            SkeletonPose expectedPose = new SkeletonPose(clip.getBoneCount());
            expectedPose.computeFromClip(clip, frame);
            AnimationBinding expected = new AnimationBinding(clip, model);
            expected.restoreCurrentSourceSqtPose(expectedSqt);
            expected.applyToModel(expectedPose, expectedWorld);

            var actual = assertInstanceOf(
                    SourceFunnelRayPose.NamedAnchor.class,
                    sampler.sample(actions.get(update), frame));
            assertEquals(SourceFunnelRayPose.PoseSource.ACTION_FRAME, actual.poseSource());
            assertEquals(actions.get(update), actual.action());
            assertEquals(frame, actual.sourceFrame(), 0.0f);
            assertArrayEquals(
                    expected.copyCurrentLocalPose()[anchorIndex],
                    actual.localMatrix().copy(), 0.0f);
            assertArrayEquals(
                    expected.getSourceNodeWorldTMExact(SourceFunnelRayPose.ANCHOR_NODE),
                    actual.modelMatrix().copy(), 0.0f);

            float[] parentComposed = AnimationSampler.mulMat4(
                    actual.localMatrix().copy(),
                    expected.getCorrectedWorldTM(parentIndex));
            assertArrayEquals(parentComposed, actual.modelMatrix().copy(), 0.0f);
            assertEquals(actual.modelMatrix().translation(), actual.modelPoint());

            expectedWorld = expected.copyCurrentWorldPose();
            expectedSqt = expected.copyCurrentSourceSqtPose();
        }

        assertArrayEquals(
                parkedLoadedMatrix,
                ((SourceFunnelRayPose.NamedAnchor) parked.currentPose())
                        .modelMatrix().copy(),
                0.0f,
                "pose history must remain owned by one sampler instance");
    }

    @Test
    void aSavedLivePoseRestoresThePrecedingParentBuffersInsteadOfResampling() throws Exception {
        var source=SourceFunnelRayPose.openPackaged("mdrs\\2193.mod",assets());
        source.sample("funnel_wait",4);source.sample("funnel_atk",7);
        var snapshot=source.snapshot();
        var restored=SourceFunnelRayPose.openPackaged("mdrs\\2193.mod",assets());restored.restore(snapshot);
        assertEquals(((SourceFunnelRayPose.NamedAnchor)source.currentPose()).modelMatrix(),
                ((SourceFunnelRayPose.NamedAnchor)restored.currentPose()).modelMatrix());
        var expected=(SourceFunnelRayPose.NamedAnchor)source.sample("funnel_atk",10);
        var actual=(SourceFunnelRayPose.NamedAnchor)restored.sample("funnel_atk",10);
        assertEquals(expected.modelMatrix(),actual.modelMatrix());
        var changed=snapshot.world();changed[0][12]+=100;
        assertNotEquals(changed[0][12],snapshot.world()[0][12]);
        var other=SourceFunnelRayPose.openPackaged("mdrs\\2445.mod",assets());
        assertThrows(IllegalArgumentException.class,()->other.restore(snapshot));
        var broken=snapshot.world();broken[0][0]=Float.NaN;
        assertThrows(IllegalArgumentException.class,()->restored.restore(new SourceFunnelRayPose.State(snapshot.modelAssetPath(),broken,snapshot.local(),snapshot.sqt())));
    }

    @Test
    void missingLivePoseDataNeverTurnsARealNamedNodeIntoActorPositionFallback()
            throws Exception {
        SourceFunnelRayPose.PackagedAssets directory = assets();
        SourceFunnelRayPose.PackagedAssets modelOnly = packagedPath ->
                packagedPath.endsWith(".ani") ? null : directory.open(packagedPath);
        SourceFunnelRayPose sampler =
                SourceFunnelRayPose.openPackaged("mdrs\\2193.mod", modelOnly);
        float[] before = ((SourceFunnelRayPose.NamedAnchor) sampler.currentPose())
                .modelMatrix().copy();

        var missingAction = assertThrows(
                SourceFunnelRayPose.PoseUnavailableException.class,
                () -> sampler.sample("not_a_source_action", 0.0f));
        assertEquals(
                SourceFunnelRayPose.UnavailableReason.ACTION_NOT_FOUND,
                missingAction.reason());
        assertInstanceOf(SourceFunnelRayPose.NamedAnchor.class, sampler.currentPose());

        var missingAni = assertThrows(
                SourceFunnelRayPose.PoseUnavailableException.class,
                () -> sampler.sample("funnel_atk", 10.0f));
        assertEquals(
                SourceFunnelRayPose.UnavailableReason.ANIMATION_ASSET_MISSING,
                missingAni.reason());
        assertInstanceOf(SourceFunnelRayPose.NamedAnchor.class, sampler.currentPose());
        assertArrayEquals(
                before,
                ((SourceFunnelRayPose.NamedAnchor) sampler.currentPose())
                        .modelMatrix().copy(),
                0.0f);

        var missingModel = assertThrows(
                SourceFunnelRayPose.PoseUnavailableException.class,
                () -> SourceFunnelRayPose.openPackaged(
                        "mdrs\\definitely_missing.mod", directory));
        assertEquals(
                SourceFunnelRayPose.UnavailableReason.MODEL_ASSET_MISSING,
                missingModel.reason());
    }
}
