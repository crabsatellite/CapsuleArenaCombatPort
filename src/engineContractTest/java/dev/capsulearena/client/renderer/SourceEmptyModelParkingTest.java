package dev.capsulearena.client.renderer;

import dev.capsulearena.content.ContentIdentity;

import java.nio.file.Files;
import java.nio.file.Path;
import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.animation.AnimationClip;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaAniParser;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Real MC-typed retained state, no world/GL/device. The live same-asset return
 * scenario remains required; this supplied empty playback is not native startup. */
class SourceEmptyModelParkingTest {
    @Test void emptyLoadedBindingIsNotAPlaybackAndPairedReturnWithoutSnapshotRemainsEmpty() throws Exception {
        var root=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
        var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(root.resolve("models/0209.mod")),"0209"));
        var state=new SourceLiveUnitModelState(1,new SourceLiveModelAssetEpoch(1,1,1));
        var a=state.formAppearance.resolve("a",model,model::getSourceMaterials);
        var b=state.formAppearance.resolve("b",model,model::getSourceMaterials);
        var loaded=AnimationBinding.sourceModelLoadedPose(model);
        a.nodes().seedLoadedPose(loaded.copyCurrentWorldPose(),loaded.copyCurrentSourceSqtPose());
        assertNotNull(loaded);assertNull(state.mixer.getPrimary().getClip());
        assertFalse(state.restoreModelPlayback(a,model));assertFalse(state.restoreModelPlayback(b,model));
        assertTrue(state.parkedPlayback.isEmpty());assertNull(state.mixer.getPrimary().getClip());
        var clip=new AnimationClip(ZoaAniParser.parse(Files.readAllBytes(root.resolve("animations/0661.ani")),"0661"));
        state.mixer.playImmediate(clip,true,1);state.mixer.update(1);
        state.parkedPlayback.put(a,state.captureModelPlayback());
        float frame=state.mixer.getPrimary().getCurrentFrame();state.mixer.clearSlot(0);
        assertTrue(state.restoreModelPlayback(a,model));assertEquals(frame,state.mixer.getPrimary().getCurrentFrame());
        assertNotNull(state.lastPlaybackRestore);assertFalse(state.parkedPlayback.containsKey(b));
    }
}
