package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;
import static org.junit.jupiter.api.Assertions.*;
class SourceModelNodeSqtHistoryTest {
    @Test void loadedSeedPreservesBitsWithoutInventingAnAnimationOrFirstPlayBlend() {
        var h=new SourceModelNodeHistory();var clip=new Object();
        float[][] world={new float[16]};float[][] sqt={new float[10]};
        world[0][0]=Float.intBitsToFloat(0x7fc01234);world[0][12]=-0f;
        sqt[0][3]=Float.intBitsToFloat(0x7fc05678);sqt[0][7]=-0f;
        h.seedLoadedPose(world,sqt);
        assertEquals(SourceModelNodeHistory.Origin.SERIALIZED_MODEL_LOAD,h.origin());
        assertEquals(1,h.revisions());assertTrue(h.present());
        assertEquals(0x7fc01234,Float.floatToRawIntBits(h.copyWorld()[0][0]));
        assertEquals(0x80000000,Float.floatToRawIntBits(h.copyWorld()[0][12]));
        assertEquals(0x7fc05678,Float.floatToRawIntBits(h.copySourceSqt()[0][3]));
        assertEquals(0x80000000,Float.floatToRawIntBits(h.copySourceSqt()[0][7]));
        world[0][12]=99;sqt[0][7]=99;
        assertEquals(0x80000000,Float.floatToRawIntBits(h.copyWorld()[0][12]));
        assertEquals(0x80000000,Float.floatToRawIntBits(h.copySourceSqt()[0][7]));
        assertNull(h.snapshotForAnimationPlay(clip,false),"load is not an occupied raw animation slot");
        h.capturePose(new float[][]{new float[16]},new float[][]{new float[10]},clip);
        assertEquals(SourceModelNodeHistory.Origin.ANIMATION_EVALUATION,h.origin());
        assertNull(h.snapshotForAnimationPlay(clip,true));
        assertNotNull(h.snapshotForAnimationPlay(clip,false));
        assertThrows(IllegalStateException.class,()->h.seedLoadedPose(world,sqt));
        assertEquals(2,h.revisions());
    }
    @Test void rejectedLoadAndMismatchedNodeVectorsDoNotPartiallyPublishHistory() {
        var h=new SourceModelNodeHistory();float[][] world={new float[16]};float[][] sqt={new float[10]};
        assertThrows(IllegalArgumentException.class,()->h.seedLoadedPose(world,new float[][]{new float[9]}));
        assertFalse(h.present());assertNull(h.origin());assertEquals(0,h.revisions());
        assertThrows(IllegalArgumentException.class,()->h.seedLoadedPose(new float[][]{new float[15]},sqt));
        assertFalse(h.present());assertEquals(0,h.revisions());
        h.seedLoadedPose(world,sqt);
        assertThrows(IllegalArgumentException.class,()->h.capturePose(new float[0][],new float[0][],new Object()));
        assertEquals(1,h.revisions());assertEquals(SourceModelNodeHistory.Origin.SERIALIZED_MODEL_LOAD,h.origin());
        h.captureWorld(world);
        assertNull(h.copySourceSqt(),"world-only capture cannot retain an older paired SQT");
        assertEquals(SourceModelNodeHistory.Origin.WORLD_ONLY,h.origin());
        assertThrows(IllegalStateException.class,()->h.seedLoadedPose(world,sqt));
    }
    @Test void firstSecondaryAfterPrimaryEvaluationUsesSelectedSlotOccupancyNotNodeHistory() {
        var h=new SourceModelNodeHistory();var primary=new Object();var secondary=new Object();var next=new Object();
        float[][] world={new float[16]};float[][] sqt={{1,1,1,0,0,0,1,2,3,4}};
        h.seedLoadedPose(world,sqt);
        assertNull(h.snapshotForAnimationPlay(secondary,false,null));
        h.capturePose(world,sqt,primary); // first primary evaluation while secondary remains empty
        assertNotNull(h.snapshotForAnimationPlay(secondary,false)); // model-history-only is insufficient
        assertNull(h.snapshotForAnimationPlay(secondary,false,null),"first secondary has zero blend even after primary drew");
        assertNotNull(h.snapshotForAnimationPlay(next,false,secondary));
        assertNull(h.snapshotForAnimationPlay(secondary,true,secondary),"same-slot control1 compares its own clip, not primary");
        assertNotNull(h.snapshotForAnimationPlay(secondary,false,secondary));
        assertNotNull(h.snapshotForAnimationPlay(secondary,true,primary));
    }
    @Test void actualModelLoadSeedSurvivesParkingAndKeepsSameAssetFormsIndependent() throws Exception {
        var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/2218.mod"))),"2218"));
        var loaded=AnimationBinding.sourceModelLoadedPose(model);var bank=new SourceModelAppearanceBank();
        var a=bank.resolve("a",model,model::getSourceMaterials);var b=bank.resolve("b",model,model::getSourceMaterials);
        a.nodes().seedLoadedPose(loaded.copyCurrentWorldPose(),loaded.copyCurrentSourceSqtPose());
        assertFalse(b.nodes().present());
        assertSame(a,bank.resolve("a",model,model::getSourceMaterials));
        var matrices=a.nodes().copyWorld();var sqt=a.nodes().copySourceSqt();
        assertEquals(model.getAllBones().size(),matrices.length);
        for(int i=0;i<matrices.length;i++) {
            var bone=model.getAllBones().get(i);
            for(int j=0;j<16;j++)assertEquals(Float.floatToRawIntBits(bone.restWorldTM[j]),Float.floatToRawIntBits(matrices[i][j]));
            float[] literal={bone.restScale[0],bone.restScale[1],bone.restScale[2],bone.restQuaternion[0],
                    bone.restQuaternion[1],bone.restQuaternion[2],bone.restQuaternion[3],
                    bone.restPosition[0],bone.restPosition[1],bone.restPosition[2]};
            for(int j=0;j<10;j++)assertEquals(Float.floatToRawIntBits(literal[j]),Float.floatToRawIntBits(sqt[i][j]));
        }
        assertNull(a.nodes().snapshotForAnimationPlay(new Object(),false));
        assertFalse(bank.resolve("a",new Object(),List::of).nodes().present());
    }
    @Test void actualLoadPathSeedsTheFormBeforeGlobalWithoutEvaluatingAnAnimation() throws Exception {
        var renderer=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        var init=renderer.substring(renderer.indexOf("public static void initializeSourceFormModel("),
                renderer.indexOf("/** Actual renderer history for one synchronized action"));
        assertTrue(init.indexOf("entry.nodes().seedLoadedPose(")>init.indexOf("AnimationBinding.sourceModelLoadedPose(model)"));
        assertTrue(init.indexOf("entry.nodes().seedLoadedPose(")<init.indexOf("processGlobalScript("));
        assertTrue(init.indexOf("entry.initialize(() ->")<init.indexOf("prepareResources("));
        assertTrue(init.indexOf("prepareResources(")<init.indexOf("entry.nodes().seedLoadedPose("));
        assertTrue(init.contains("retireFailedObsModel("));
        assertTrue(init.contains("releaseModelResources("));
        assertFalse(init.contains("applyToModel("));assertFalse(init.contains("capturePose("));
        var movement=renderer.substring(renderer.indexOf("private static void updateSourceMovementLayer("),
                renderer.indexOf("static AnimationSlot resolveSlot("));
        assertTrue(movement.contains(".nodes().snapshotForAnimationPlay(clip,false,state.sourceMovementClock.getClip())"));
        assertFalse(movement.contains(".nodes().copySourceSqt()"),"secondary first play must also reject a serialized-load blend");
    }
    @Test void perInstanceSqtIsOwnedAndEmptyRetainedForcedPlayAdmissionIsLiteral() {
        var bank=new SourceModelAppearanceBank();var asset=new Object();var clip=new Object();var next=new Object();
        var a=bank.resolve("a",asset,List::of);var b=bank.resolve("b",asset,List::of);
        assertNull(a.nodes().snapshotForAnimationPlay(clip,false));
        float[][] sqt={{1,1,1,0,0,0,1,2,3,4}};float[][] world={new float[16]};
        a.nodes().capturePose(world,sqt,clip);sqt[0][7]=99;
        assertEquals(2,a.nodes().copySourceSqt()[0][7]);assertNull(b.nodes().copySourceSqt());
        assertNull(a.nodes().snapshotForAnimationPlay(clip,true));
        assertEquals(2,a.nodes().snapshotForAnimationPlay(clip,false)[0][7]);
        assertEquals(2,a.nodes().snapshotForAnimationPlay(next,true)[0][7]);
        var copy=a.nodes().copySourceSqt();copy[0][7]=-1;assertEquals(2,a.nodes().copySourceSqt()[0][7]);
        b.nodes().capturePose(world,new float[][]{{1,1,1,0,0,0,1,8,9,10}},clip);
        assertSame(a,bank.resolve("a",asset,List::of));assertEquals(2,a.nodes().copySourceSqt()[0][7]);
        assertNull(bank.resolve("a",new Object(),List::of).nodes().copySourceSqt());
    }
    @Test void malformedCaptureDoesNotReplaceTheLastValidModelState() {
        var h=new SourceModelNodeHistory();var clip=new Object();
        h.capturePose(new float[][]{new float[16]},new float[][]{new float[10]},clip);
        assertThrows(IllegalArgumentException.class,()->h.capturePose(new float[][]{new float[16]},new float[][]{new float[9]},clip));
        assertEquals(1,h.revisions());assertEquals(10,h.copySourceSqt()[0].length);
    }
    @Test void rendererUsesPersistentMutableSqtForEveryNodeConsumer() throws Exception {
        var renderer=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("snapshotForAnimationPlay(clip, !animState.needsInit,animState.mixer.getPrimary().getClip())"));
        assertTrue(renderer.contains("binding.restoreCurrentSourceSqtPose(previousSqt);"));
        assertTrue(renderer.contains("animState.sourceTransitionSqtSnapshot = previousSqt;"));
        assertTrue(renderer.contains("animState.sourceMovementSnapshot = previousSqt;"));
        assertTrue(renderer.contains("playbackModel.nodes().capturePose("));
        assertFalse(renderer.contains("boolean sameModelSnapshot = animState.binding != null"));
    }
}
