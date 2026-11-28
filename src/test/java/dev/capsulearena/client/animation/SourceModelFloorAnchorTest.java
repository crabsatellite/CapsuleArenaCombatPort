package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaAniParser;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelFloorAnchorTest {
    private static final Path ASSETS=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
    private static AnimationClip clip(String path)throws Exception {
        String name=path.substring(path.lastIndexOf('/')+1);
        return new AnimationClip(ZoaAniParser.parse(Files.readAllBytes(ASSETS.resolve("animations/"+name)),name));
    }
    private static float minimum(BakedArenaModel model,AnimationClip clip,float frame) {
        var pose=new SkeletonPose(clip.getBoneCount());pose.computeFromClip(clip,frame);
        var binding=new AnimationBinding(clip,model);binding.applyToModel(pose);
        float minimum=Float.MAX_VALUE;
        for(var bone:model.getMeshBones()){
            var tm=binding.getCorrectedWorldTM(model.sourceIndex(bone));
            for(var group:bone.meshGroups)for(int i=0;i<group.positions.length;i+=3){
                float y=group.positions[i]*tm[1]+group.positions[i+1]*tm[5]+group.positions[i+2]*tm[9]+tm[13];
                minimum=Math.min(minimum,y);
            }
        }
        return minimum;
    }
    @Test void originalPoseBytesExposeFirstActionDependentMinecraftOrigin()throws Exception {
        int shifted=0;float maximum=0;
        for(String unit:List.of("10001","10014","17025","24011","24012","20006","20007","22093")){
            var data=JsonParser.parseString(Files.readString(ASSETS.resolve("units/"+unit+".json"))).getAsJsonObject();
            var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(ASSETS.resolve("models/"+data.get("model").getAsString()+".mod")),unit));
            var actions=data.getAsJsonObject("runtimeResources").getAsJsonObject("animations");
            var idle=clip(actions.get("wait_01").getAsString());float expected=minimum(model,idle,0);
            for(String name:List.of("jump_01","jump_02","change_ma","change_ms","atk0_stay01","atk0_stay03")){
                if(!actions.has(name))continue;var action=clip(actions.get(name).getAsString());
                for(float frame:new float[]{0,action.getFrameCount()*.5f,action.getFrameCount()}){
                    float actual=minimum(model,action,frame),delta=Math.abs(actual-expected);
                    if(delta>.01f){shifted++;maximum=Math.max(maximum,delta);
                        System.out.println("floorFirstPose,"+unit+","+name+","+frame+",idle="+expected+",first="+actual+",deltaRaw="+delta);}
                }
            }
        }
        assertTrue(shifted>0,"source fixtures must actually distinguish idle from first visible action");
        System.out.println("floorFirstPoseSummary,shifted="+shifted+",maximumRaw="+maximum);
    }
    @Test void actualRendererCannotFreezeAnArbitraryFirstActionIntoItsIdleOrigin()throws Exception {
        String source=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertFalse(source.contains("animState.idleFloorMinY = SourceHardpointTransform.animatedFloorMinY("),
                "first rendered attack/jump/transform is not the declared idle anchor");
        assertTrue(source.contains("originDefinition.getAnimationLocation(AnimationSlot.WAIT_01)"));
        assertTrue(source.contains("SourceModelFloorAnchor.resolve(originModel,idleReference)"));
        assertTrue(source.contains("animState.floorAnchorModel!=originModel||animState.floorAnchorClip!=idleReference"),
                "resource reload must not retain a reference from previous asset objects");
        assertTrue(source.contains("entity.getModelOriginFormId()"),"R must retain the initial feet-to-world conversion reference");
    }
    @Test void sourcePlacementPutsTheModelOriginOnTheUnitPositionAndDoesNotMutateLiveAction()throws Exception {
        // 17025's hidden drg meshes reach 8.9 units below its feet; 10001's lowest
        // vertex is a foot. Both stand on the model origin, as 0x6D5BB0 places them.
        for(String unit:List.of("10001","17025","24011","24012","20006","20007")){
            var data=JsonParser.parseString(Files.readString(ASSETS.resolve("units/"+unit+".json"))).getAsJsonObject();
            var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(ASSETS.resolve("models/"+data.get("model").getAsString()+".mod")),unit));
            var actions=data.getAsJsonObject("runtimeResources").getAsJsonObject("animations");
            var idle=clip(actions.get("wait_01").getAsString());var action=clip(actions.get("jump_01").getAsString());
            var live=new AnimationBinding(action,model);var pose=new SkeletonPose(action.getBoneCount());
            pose.computeFromClip(action,action.getFrameCount()*.5f);live.applyToModel(pose);var before=live.copyCurrentWorldPose();
            var reference=SourceModelFloorAnchor.resolve(model,idle);
            assertEquals(0f,reference.minimumY(),0,unit+" model origin on the unit position");
            assertEquals(idle.getFilename(),reference.animation());assertEquals("source-model-origin-on-unit-position",reference.policy());
            for(int i=0;i<before.length;i++)assertArrayEquals(before[i],live.getCorrectedWorldTM(i),0,"placement cannot touch live action");
        }
    }
    @Test void missingIdleStillPlacesTheModelOriginOnTheUnitPosition()throws Exception {
        var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(ASSETS.resolve("models/3177.mod")),"3177"));
        var reference=SourceModelFloorAnchor.resolve(model,null);
        assertEquals(0f,reference.minimumY());assertEquals("",reference.animation());
        assertEquals("source-model-origin-on-unit-position",reference.policy());
    }
    @Test void actualPairedFormsExposeTheExtraWorldRootTranslationOnReanchoring()throws Exception {
        float[] floors=new float[2];int k=0;
        for(String unit:List.of("22073","22074")) {
            var data=JsonParser.parseString(Files.readString(ASSETS.resolve("units/"+unit+".json"))).getAsJsonObject();
            String modelId=data.get("model").getAsString();
            var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(ASSETS.resolve("models/"+modelId+".mod")),modelId));
            var idle=clip(data.getAsJsonObject("runtimeResources").getAsJsonObject("animations").get("wait_01").getAsString());
            floors[k++]=SourceModelFloorAnchor.resolve(model,idle).minimumY();
            System.out.printf("PAIRED_FLOOR_REFERENCE unit=%s model=%s idle=%s floor=%g scale=%g%n",unit,modelId,idle.getFilename(),floors[k-1],data.get("scale").getAsFloat());
        }
        // This is a measured data diagnostic, not native model execution.
        System.out.printf("PAIRED_FLOOR_REFERENCE rawDelta=%g minecraftDelta=%g%n",floors[1]-floors[0],(floors[1]-floors[0])*.15f);
        assertTrue(Float.isFinite(floors[0])&&Float.isFinite(floors[1]));
    }
    @Test void unit24748OriginalIdleAndShotDistinguishReferenceFloorRenderedFacesAndTargetNode()throws Exception {
        var data=JsonParser.parseString(Files.readString(ASSETS.resolve("units/24748.json"))).getAsJsonObject();
        var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(ASSETS.resolve("models/4476.mod")),"4476.mod"));
        var idle=clip(data.getAsJsonObject("runtimeResources").getAsJsonObject("animations").get("wait_01").getAsString());
        var reference=SourceModelFloorAnchor.resolve(model,idle);
        var shot=clip("27138.ani");var binding=new AnimationBinding(shot,model);var pose=new SkeletonPose(shot.getBoneCount());
        pose.computeFromClip(shot,7.6799927f);binding.applyToModel(pose);
        float lo=Float.MAX_VALUE,hi=-Float.MAX_VALUE;
        for(var bone:model.getMeshBones())for(var group:bone.meshGroups){var tm=binding.getCorrectedWorldTM(model.sourceIndex(bone));for(short index:group.indices){int i=Short.toUnsignedInt(index)*3;float y=group.positions[i]*tm[1]+group.positions[i+1]*tm[5]+group.positions[i+2]*tm[9]+tm[13];lo=Math.min(lo,y);hi=Math.max(hi,y);}}
        var socket=binding.getSourceNodeWorldTMExact("T_node_01");assertNotNull(socket);assertTrue(Float.isFinite(lo)&&Float.isFinite(hi)&&lo<hi);
        System.out.printf("UNIT_24748_SOURCE_FRAMING idleFloor=%g restFloor=%g shotRenderedMin=%g shotRenderedMax=%g socketY=%g meshOffsetBlocks=%g%n",reference.minimumY(),model.getMinY(),lo,hi,socket[13],-reference.minimumY()*.15f);
    }
}
