package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;

import dev.capsulearena.client.animation.*;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaAniParser;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelNodeHistoryTest {
    @org.junit.jupiter.api.AfterEach void releaseBoundedPreparationAssetCache(){
        dev.capsulearena.combat.SourceRangedPreparationPose.clearCachedAssets();
    }
    @Test void worldPoseIsDeepOwnedAndSameAssetFormsRemainDistinct() {
        var bank=new SourceModelAppearanceBank();var asset=new Object();
        var normal=bank.resolve("normal",asset,List::of);var alternate=bank.resolve("alternate",asset,List::of);
        float[][] pose={identity(7)};normal.nodes().captureWorld(pose);pose[0][12]=99;
        assertEquals(7,normal.nodes().copyWorld()[0][12]);assertFalse(alternate.nodes().present());
        var observed=normal.nodes().copyWorld();observed[0][12]=-1;assertEquals(7,normal.nodes().copyWorld()[0][12]);
        assertSame(normal,bank.resolve("normal",asset,List::of));assertEquals(1,normal.nodes().revisions());
        assertFalse(bank.resolve("normal",new Object(),List::of).nodes().present());
    }
    @Test void actualLiteralTransformModelsExposePreviousParentStateLoss()throws Exception {
        int forward=0,changed=0;
        for(String modelId:List.of("3173","3177",OriginalNames.modelId(11126))){
            var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/")+modelId+".mod")),modelId));
            var clip=AnimationClip.sourceModelRestOnly();var pose=new SkeletonPose(0);var active=new AnimationBinding(clip,model);
            // A node state from multiple actual updates, then another CModel
            // becomes active. The first model's matrices must remain as parked.
            active.applyToModel(pose);active.applyToModel(pose);active.applyToModel(pose);
            var history=new SourceModelNodeHistory();history.captureWorld(active.copyCurrentWorldPose());
            var restored=new AnimationBinding(clip,model);restored.applyToModel(pose,history.copyWorld());
            var reset=new AnimationBinding(clip,model);reset.applyToModel(pose,null);
            for(int i=0;i<model.getAllBones().size();i++)if(model.getAllBones().get(i).parentIdx>i){
                forward++;if(!java.util.Arrays.equals(restored.getCorrectedWorldTM(i),reset.getCorrectedWorldTM(i)))changed++;
            }
        }
        System.out.println("PARKED_NODE_HISTORY forward="+forward+" resetDisagrees="+changed);
        assertTrue(forward>0&&changed>0,"fixtures must expose a real serialized forward-parent reset error");
    }
    @Test void rendererConsumesTheInstanceBankInsteadOfResettingToLoadPose()throws Exception{
        String renderer=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("float[][] previousWorld = playbackModel.nodes().copyWorld();"));
        assertTrue(renderer.contains("playbackModel.nodes().capturePose(binding.copyCurrentWorldPose(),binding.copyCurrentSourceSqtPose(),activeClip);"));
    }
    @Test void unit10002PreparationLiteralMuzzleExistsAndFitsThePoseTransportDomain()throws Exception{
        var root=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
        var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(root.resolve("models/0155.mod")),"0155"));
        var clip=new AnimationClip(ZoaAniParser.parse(Files.readAllBytes(root.resolve("animations/3401.ani")),"3401"));
        var binding=new AnimationBinding(clip,model);var pose=new SkeletonPose(clip.getBoneCount());
        var rest=new AnimationBinding(AnimationClip.sourceModelRestOnly(),model);rest.applyToModel(new SkeletonPose(0));
        float floor=SourceModelFloorAnchor.measure(model,rest);
        float[][] previous=null;
        for(int frame=0;frame<=50;frame++){
            pose.computeFromClip(clip,frame);binding.applyToModel(pose,previous);previous=binding.copyCurrentWorldPose();
            var tm=binding.getSourceNodeWorldTMExact("mega beam_01");assertNotNull(tm,"source0155 exact node at frame"+frame);
            var forward=dev.capsulearena.combat.SourceRangedAimRuntime.namedNodeDirection(tm,0);
            var secondary=dev.capsulearena.combat.SourceRangedAimRuntime.namedNodeSecondary(tm,0);
            var sample=new dev.capsulearena.combat.SourceHardpointSnapshot(3,"10002",3,-1,
                    tm[12]*.15,(tm[13]-floor)*.15,-tm[14]*.15,
                    true,forward.x(),forward.y(),forward.z(),true,secondary.x(),secondary.y(),secondary.z());
            assertTrue(sample.matches(3,"10002",3,-1),"actual source pose rejected at frame"+frame+": "+sample);
            if(frame==0||frame==30||frame==50)System.out.println("FA_LITERAL_MUZZLE frame="+frame+" sample="+sample);
        }
    }
    @Test void censusAllPackagedTransformModelsForForwardParentRetention()throws Exception{
        record Unit(String model,String target){}
        var root=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));var units=new java.util.TreeMap<String,Unit>();
        // Keep only literal model/edge identities. Retaining1111 full combat
        // JSON trees exhausts the deliberately bounded pure-JVM test heap.
        try(var files=Files.list(root.resolve("units"))){for(var path:files.filter(p->p.toString().endsWith(".json")).toList()){
            var d=com.google.gson.JsonParser.parseString(Files.readString(path)).getAsJsonObject();var t=d.getAsJsonObject("transformation");
            units.put(path.getFileName().toString().replace(".json",""),new Unit(d.get("model").getAsString(),t==null||!t.has("targetUnitId")?"":t.get("targetUnitId").getAsString()));}}
        var models=new java.util.TreeSet<String>();var modelForms=new java.util.TreeMap<String,java.util.List<String>>();
        for(var e:units.entrySet()){
            String target=e.getValue().target();if(!units.containsKey(target))continue;
            for(String form:List.of(e.getKey(),target)){String model=units.get(form).model();models.add(model);var forms=modelForms.computeIfAbsent(model,k->new java.util.ArrayList<>());if(!forms.contains(form))forms.add(form);}
        }
        int forward=0;var affected=new java.util.TreeMap<String,List<String>>();
        for(String id:models){var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(root.resolve("models/"+id+".mod")),id));
            for(int i=0;i<model.getAllBones().size();i++)if(model.getAllBones().get(i).parentIdx>i){forward++;affected.put(id,List.copyOf(modelForms.get(id)));}}
        assertEquals(1111,units.size());assertFalse(models.isEmpty());assertTrue(forward>0);
        System.out.println("PARKED_FORWARD_CORPUS models="+models.size()+" forwardNodes="+forward+" affected="+new com.google.gson.Gson().toJson(affected));
    }
    private static float[] identity(float x){float[] m=new float[16];m[0]=m[5]=m[10]=m[15]=1;m[12]=x;return m;}
    @Test void allRangedPreparationFactoryNodesHaveLiteralSourceUpdatePoses()throws Exception{
        int forms=0,members=0,absent=0;var root=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
        try(var paths=Files.list(root.resolve("units"))){for(var path:paths.filter(p->p.toString().endsWith(".json")).toList()){
            var u=com.google.gson.JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            var w=u.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");
            if(!w.get("sourceDeliveryKind").getAsString().equals("special_ranged"))continue;forms++;
            var t=w.getAsJsonObject("sourceActionTimeline").getAsJsonObject("sp_ranged_combo");
            var model=t.get("timelineId").getAsString().split(":",2)[0];assertEquals(u.get("model").getAsString(),model);
            var control=dev.capsulearena.combat.SourceActionControlRegistry.get(model,t.get("bindingObsAction").getAsString(),w.getAsJsonObject("animations").get("sp_ranged_combo").getAsString());
            int frames=w.getAsJsonObject("sourceAnimationFrames").get("sp_ranged_combo").getAsInt();
            String names=u.getAsJsonObject("vfxRuntime").getAsJsonArray("sourceWeaponAttachmentNodes").get(3).getAsString();
            for(String name:names.split(";")){if(name.isBlank())continue;members++;
                var sample=dev.capsulearena.combat.SourceRangedPreparationPose.sample(control,frames,name);
                if(sample.nodeAbsent())absent++;
                assertTrue(sample.sourceUpdate()>sample.precedingWorldLag(),path.toString());
                if(path.getFileName().toString().equals("10002.json")){
                    assertEquals(31,sample.sourceUpdate());assertEquals(30.5f,sample.sourceFrame());assertFalse(sample.nodeAbsent());
                    System.out.println("FA_RELEASE_SOURCE_POSE "+java.util.Arrays.toString(sample.modelWorld()));
                }
            }
        }}
        assertEquals(290,forms);assertEquals(289,members);
        System.out.println("RANGED_RELEASE_POSE_CORPUS forms="+forms+" members="+members+" literalNodeAbsent="+absent);
    }
}
