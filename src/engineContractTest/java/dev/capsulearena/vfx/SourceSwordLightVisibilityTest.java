package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import java.lang.reflect.*;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.data.SourceSwordLightProfile;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Ordinary CUnit geometry/queue visibility without a world/GL. Controls use
 * its actual occurrence cursor and updateGeometry entry. The former reflection
 * fallback to the removed CFunnel render-owned updater is deliberately retired;
 * funnel logical ownership has its own focused tests and actual-client scene. */
class SourceSwordLightVisibilityTest {
    private static final class ActualTrail {
        final Object trail;final Constructor<?> sample;final Method update,renderable;
        final SourceSwordLightGeometry geometry;
        final dev.capsulearena.combat.SourceSwordLightPlayback controls=new dev.capsulearena.combat.SourceSwordLightPlayback();
        final SourceSwordLightControlCursor cursor=new SourceSwordLightControlCursor();
        ActualTrail()throws Exception{
            this(new SourceSwordLightProfile(45,10,-1,-1,"Txrs\\3159.txr",.85f,7));
        }
        ActualTrail(SourceSwordLightProfile profile)throws Exception{
            var type=Class.forName("dev.capsulearena.vfx.ArenaSwordLightRuntime$Trail");
            var point=Class.forName("dev.capsulearena.vfx.ArenaSwordLightRuntime$BoneSample");
            var constructor=type.getDeclaredConstructor(SourceSwordLightProfile.class);constructor.setAccessible(true);
            trail=constructor.newInstance(profile);
            sample=point.getDeclaredConstructor(Vec3.class,Vec3.class);sample.setAccessible(true);
            update=type.getDeclaredMethod("updateGeometry",long.class,point,boolean.class);update.setAccessible(true);
            var field=type.getDeclaredField("geometry");field.setAccessible(true);geometry=(SourceSwordLightGeometry)field.get(trail);
            cursor.consume(controls.snapshot(),geometry);
            renderable=type.getDeclaredMethod("renderable");renderable.setAccessible(true);
        }
        void step(long frame,boolean playing,boolean visible)throws Exception{
            Object p=sample.newInstance(new Vec3(frame*.5,0,0),new Vec3(frame*.5,1.125,0));
            if(playing!=controls.isPlaying()){if(playing)controls.play(3);else controls.stop();}
            cursor.consume(controls.snapshot(),geometry);
            update.invoke(trail,frame,p,visible);
        }
        void warm()throws Exception{for(int i=1;i<=7;i++)step(i,true,true);assertTrue(geometry.renderable());}
        boolean submitted()throws Exception{return (Boolean)renderable.invoke(trail);}
    }
    @Test void hidingDoesNotStopOrRestartAPlayingLight()throws Exception{
        var runtime=new ActualTrail();runtime.warm();int pairs=runtime.geometry.pairCount();
        runtime.step(8,true,false);
        assertTrue(runtime.geometry.active(),"hidden node stopped a still-playing native light");
        assertEquals(pairs,runtime.geometry.pairCount(),"hide must not reset the native vertex buffer");
        runtime.step(9,true,true);
        assertTrue(runtime.geometry.active());
        assertTrue(runtime.geometry.pairCount()>=pairs,"show unexpectedly called Play and discarded the tail");
        assertTrue(runtime.submitted());
    }
    @Test void hiddenStoppedTailAgesButDoesNotEnterTheSceneQueue()throws Exception{
        var runtime=new ActualTrail();runtime.warm();int alpha=runtime.geometry.pair(0).edgeColor()>>>24;
        runtime.step(8,false,false);
        assertFalse(runtime.geometry.active());
        assertTrue(runtime.geometry.pairCount()>0,"Stop preserves existing vertices");
        assertTrue((runtime.geometry.pair(0).edgeColor()>>>24)<alpha,"hidden Update must still decay its tail");
        assertFalse(runtime.submitted(),"hidden tail incorrectly entered the scene queue");
        runtime.step(9,false,true);
        assertFalse(runtime.geometry.active(),"show cannot Play a stopped light");
        assertTrue(runtime.submitted(),"visible stopped tail must remain eligible until native alpha expiry");
    }
    @Test void duplicateWorldFrameDoesNotAgeOrPushAgain()throws Exception{
        var runtime=new ActualTrail();runtime.warm();int pairs=runtime.geometry.pairCount();
        var first=runtime.geometry.pair(0);
        runtime.step(7,true,true);
        assertEquals(pairs,runtime.geometry.pairCount());assertEquals(first,runtime.geometry.pair(0));
    }
    @SuppressWarnings("unchecked")
    @Test void renderOnlyHideAndShowRefreshQueueWithoutLogicalMutation()throws Exception{
        var root=java.nio.file.Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
        var definition=dev.capsulearena.data.UnitDefinition.fromJson("16052",java.nio.file.Files.readString(root.resolve("units/16052.json")));
        byte[] bytes=java.nio.file.Files.readAllBytes(root.resolve("models/"+definition.getModelId()+".mod"));
        var parsed=dev.capsulearena.format.ZoaModParser.parse(bytes,definition.getModelId());
        var model=new dev.capsulearena.client.model.BakedArenaModel(parsed,dev.capsulearena.animation.obs.ObsDataStore.parse(bytes,parsed.getKudizOffset()));
        var candidate=SourceSwordLightConstruction.resolve(definition.getSourceSwordLightProfile().widthRaw(),
                definition.getSourceSwordLightConstructorNodes(),model::hasSourceNodeExact).stream().filter(SourceSwordLightConstruction.Candidate::attachedToModel).findFirst().orElseThrow();
        var runtime=new ActualTrail(definition.getSourceSwordLightProfile());runtime.warm();
        int pairs=runtime.geometry.pairCount(),controls=runtime.geometry.controlCount();var first=runtime.geometry.pair(0);
        var field=ArenaSwordLightRuntime.class.getDeclaredField("TRAILS");field.setAccessible(true);
        var registry=(java.util.Map<Integer,java.util.Map<String,Object>>)field.get(null);int id=-21260017;
        assertFalse(registry.containsKey(id));registry.put(id,new java.util.LinkedHashMap<>(java.util.Map.of(candidate.identity(),runtime.trail)));
        try{
            int index=model.sourceIndex(model.getSourceNodeByExactName(candidate.nodeName()));
            ArenaSwordLightRuntime.updateRenderVisibility(id,definition,model,new SourceWeaponVisibility.Mask(java.util.Set.of(index),java.util.Set.of(index)));
            assertFalse(runtime.submitted());assertTrue(runtime.geometry.active());
            assertEquals(pairs,runtime.geometry.pairCount());assertEquals(controls,runtime.geometry.controlCount());assertEquals(first,runtime.geometry.pair(0));
            ArenaSwordLightRuntime.updateRenderVisibility(id,definition,model,new SourceWeaponVisibility.Mask(java.util.Set.of(),java.util.Set.of()));
            assertTrue(runtime.submitted());assertTrue(runtime.geometry.active());assertEquals(first,runtime.geometry.pair(0));
        }finally{registry.remove(id);}
    }

    @SuppressWarnings("unchecked")
    @Test void nextWorldFrameWithoutParentDrawDoesNotSubmitPreviousQueue()throws Exception{
        var runtime=new ActualTrail();runtime.warm();
        int pairs=runtime.geometry.pairCount();var first=runtime.geometry.pair(0);
        var field=ArenaSwordLightRuntime.class.getDeclaredField("TRAILS");field.setAccessible(true);
        var registry=(java.util.Map<Integer,java.util.Map<String,Object>>)field.get(null);int id=-21260018;
        registry.put(id,new java.util.LinkedHashMap<>(java.util.Map.of("0:fixture",runtime.trail)));
        try{
            assertTrue(runtime.submitted());ArenaSwordLightRuntime.beginWorldRenderAdmission();
            assertFalse(runtime.submitted(),"an undrawn/cull/early-return parent cannot reuse last frame's queue entry");
            assertTrue(runtime.geometry.active());assertEquals(pairs,runtime.geometry.pairCount());assertEquals(first,runtime.geometry.pair(0));
        }finally{registry.remove(id);}
    }

    @Test void unitAttachmentRequiresTheActuallyParsedAssetDigestNotJustFormAndNodeNames()throws Exception{
        var root=java.nio.file.Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
        var definition=dev.capsulearena.data.UnitDefinition.fromJson("16052",java.nio.file.Files.readString(root.resolve("units/16052.json")));
        byte[] bytes=java.nio.file.Files.readAllBytes(root.resolve("models/"+definition.getModelId()+".mod"));
        var parsed=dev.capsulearena.format.ZoaModParser.parse(bytes,definition.getModelId()+".mod");
        var obs=dev.capsulearena.animation.obs.ObsDataStore.parse(bytes,parsed.getKudizOffset());
        String resource=(ContentIdentity.namespace()+":"+ContentIdentity.root()+"/models/")+definition.getModelId()+".mod";
        var identity=dev.capsulearena.data.SourceAssetIdentity.parsedBytes(resource,bytes,0);
        var constructor=dev.capsulearena.client.model.BakedArenaModel.class.getDeclaredConstructor(
                dev.capsulearena.format.ZoaModFile.class,dev.capsulearena.animation.obs.ObsDataStore.class,dev.capsulearena.data.SourceAssetIdentity.class);
        constructor.setAccessible(true);
        var slot=new dev.capsulearena.combat.SourceSwordLightSlots.Slot(0,1,"16052",definition.getModelId(),identity.sha256(),
                definition.getSourceSwordLightConstructorNodes().get(0),definition.getSourceSwordLightProfile(),
                new dev.capsulearena.combat.SourceSwordLightPlayback.Snapshot(0,0,false));
        var matches=ArenaSwordLightRuntime.class.getDeclaredMethod("modelMatches",slot.getClass(),dev.capsulearena.data.UnitDefinition.class,
                dev.capsulearena.client.model.BakedArenaModel.class);matches.setAccessible(true);
        assertEquals(true,matches.invoke(null,slot,definition,constructor.newInstance(parsed,obs,identity)));
        assertEquals(false,matches.invoke(null,slot,definition,constructor.newInstance(parsed,obs,null)));
        assertEquals(false,matches.invoke(null,slot,definition,constructor.newInstance(parsed,obs,
                new dev.capsulearena.data.SourceAssetIdentity(resource,"0".repeat(64),0))));
    }
}
