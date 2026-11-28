package dev.capsulearena.client.renderer;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.client.animation.*;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.render.SourceModelAppearanceBank;
import dev.capsulearena.format.*;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class ModelPlaybackParkingTest {
    @Test void realClipFrameAndEventCursorSurvivePairedReturnButNewAssetCannotBorrowThem() throws Exception {
        var assets=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
        var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(assets.resolve("models/0209.mod")),"0209"));
        var clip=new AnimationClip(ZoaAniParser.parse(Files.readAllBytes(assets.resolve("animations/0661.ani")),"0661"));
        var bank=new SourceModelAppearanceBank();var owner=bank.resolve("a",model,List::of);
        var clock=new AnimationState();clock.play(clip,true,1.25f);clock.update(7.5f);
        var saved=clock.snapshot();assertTrue(saved.currentFrame()>0);
        var snapshots=new java.util.HashMap<SourceModelAppearanceBank.Entry,AnimationState.Snapshot>();snapshots.put(owner,saved);
        clock.play(clip,true,3);clock.update(1);clock.restore(snapshots.get(bank.resolve("a",model,List::of)));
        assertEquals(saved,clock.snapshot());assertEquals(14.0625f,clock.getCurrentFrame());
        assertNull(snapshots.get(bank.resolve("a",new Object(),List::of)));
        // The JVM lane deliberately excludes Minecraft classes. Check the
        // renderer wiring here; its actual cursor/clock is checked in-client.
        var source=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(source.contains("pairedModelActivation&&animState.restoreModelPlayback(playbackModel, model)"));
        assertTrue(source.contains("parkedPlayback.put(playbackModel,animState.captureModelPlayback())"));
        var state=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/SourceLiveUnitModelState.java"));
        assertTrue(state.contains("mixer.getPrimary().restore(s.primary())"));
        assertTrue(state.contains("obsPlaybackEpoch=s.obsEpoch()"));
        assertTrue(state.contains("if(!retainEntityEvents)"));
    }
    @Test void sameAssetDifferentModelsNeverShareAnimationState() throws Exception {
        var bank=new SourceModelAppearanceBank();var asset=new Object();
        var a=bank.resolve("a",asset,List::of);var b=bank.resolve("b",asset,List::of);
        var snapshots=new java.util.HashMap<SourceModelAppearanceBank.Entry,AnimationState.Snapshot>();
        var clock=new AnimationState();clock.play(AnimationClip.sourceModelRestOnly(),true,1);snapshots.put(a,clock.snapshot());
        assertFalse(snapshots.containsKey(b));assertNotEquals(a.id(),b.id());
    }
}
