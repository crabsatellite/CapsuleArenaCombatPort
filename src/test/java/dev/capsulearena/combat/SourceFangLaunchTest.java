package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceFangLaunchTest {
    @Test void unit22093ModelSelectionUsesItsOwnSlotNotOnlyActorFirstModel() {
        assertEquals("mdrs\\5444.mod",SourceFangLaunch.modelPath(45419,0));
        assertEquals("mdrs\\5443.mod",SourceFangLaunch.modelPath(45419,1));
        assertEquals("mdrs\\5444.mod",SourceFangLaunch.modelPath(45419,2));
        assertEquals("mdrs\\5170.mod",SourceFangLaunch.modelPath(42957,2));
    }
    @Test void packetIdUsesTheConsumedCounterAndOriginalByteArithmetic() {
        assertEquals(0,SourceFangLaunch.packetFangId(3,2));assertEquals(1,SourceFangLaunch.packetFangId(3,1));
        assertEquals(2,SourceFangLaunch.packetFangId(3,0));assertEquals(255,SourceFangLaunch.packetFangId(3,3));
        assertEquals(0,SourceFangLaunch.packetFangId(259,258));
    }
    @Test void literalLuaBranchesChooseOneNodeNotTheWholeStaticQueryList() {
        var session=new SourceRangedScriptSession();
        for(String node:List.of("missile01","missile02","missile03")) {
            var result=session.invoke(OriginalNames.rangedScriptFunction(14026,42957),SourceRangedScriptSessionTest.SCENE);
            assertEquals(1,result.requests().size());assertEquals("CreateFang",result.requests().getFirst().api());
            assertEquals(node,result.requests().getFirst().node());assertNull(result.requests().getFirst().ray());
        }
        assertTrue(session.invoke(OriginalNames.rangedScriptFunction(14026,42957),SourceRangedScriptSessionTest.SCENE).requests().isEmpty());
        session.beginAction();assertEquals("missile01",session.invoke(OriginalNames.rangedScriptFunction(14026,42957),SourceRangedScriptSessionTest.SCENE).requests().getFirst().node());
    }
    @Test void nineProgramsTenSlotBindingsKeepFangSeparateFromMultiAndMissiles() {
        assertEquals(9,SourceRangedScriptPrograms.all().values().stream().filter(SourceRangedScriptPrograms.Program::fangFactoryOnly).count());
        assertEquals(10,SourceRangedScriptPrograms.slots().stream().filter(s->SourceRangedScriptPrograms.get(s.function()).fangFactoryOnly()).count());
        assertTrue(SourceRangedScriptPrograms.get(OriginalNames.rangedScriptFunction(21034,29168)).namedNodes().contains("F_fire01;"));
        assertFalse(SourceRangedScriptPrograms.get(OriginalNames.rangedScriptFunction(10007,40018)).fangFactoryOnly());
    }
    @Test void selectedFangModelsKeepTheirOwnDeclaredDefaultAnimationAssets() throws Exception {
        var root=java.nio.file.Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
        var map=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(root.resolve("runtime/fang_launch.json"))).getAsJsonObject();
        var models=new java.util.TreeSet<String>();
        for(var element:map.getAsJsonObject("profiles").asMap().values())
            for(var path:element.getAsJsonObject().getAsJsonArray("modelPaths"))
                if(!path.getAsString().isBlank())models.add(path.getAsString().replace('\\','/').substring(5));
        assertEquals(20,models.size());
        int declared=0;
        for(var filename:models) {
            var bytes=java.nio.file.Files.readAllBytes(root.resolve("models/"+filename));
            var parsed=dev.capsulearena.format.ZoaModParser.parse(bytes,filename);
            var store=dev.capsulearena.animation.obs.ObsDataStore.parse(bytes,parsed.getKudizOffset());
            var action=store.getAnimation("default");
            assertEquals(action==null?"":action.getAnimationPath().replace('\\','/'),
                    SourceFangLaunch.modelDefaultAnimationPath(filename).replace('\\','/'));
            System.out.println("FANG_LITERAL_DEFAULT "+filename+" path="+(action==null?"absent":action.getAnimationPath())
                    +" events="+(action==null?0:action.getEvents().size()));
            if(action==null||action.getAnimationPath().isBlank())continue; // Native failed ChangeAni is not an invented clip.
            declared++;
            var name=action.getAnimationPath().replace('\\','/');
            assertTrue(java.nio.file.Files.isRegularFile(root.resolve("animations/"+name.substring(name.lastIndexOf('/')+1))));
        }
        assertEquals(15,declared,"only the fifteen models with source declarations request an ANI");
    }
    @Test void staticFangGlobalUsesItsOwnLoadedModelNodesWithoutInventingAnAnimation() throws Exception {
        var root=java.nio.file.Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models"));
        var missing=new java.util.TreeSet<String>();
        for(String file:List.of("3975.mod","5101.mod","6552.mod","6753.mod","6863.mod")) {
            var bytes=java.nio.file.Files.readAllBytes(root.resolve(file));
            var parsed=dev.capsulearena.format.ZoaModParser.parse(bytes,file);
            var store=dev.capsulearena.animation.obs.ObsDataStore.parse(bytes,parsed.getKudizOffset());
            assertNull(store.getAnimation("default"));assertNotNull(store.getGlobalScript());
            var model=new dev.capsulearena.client.model.BakedArenaModel(parsed,store);
            var pose=dev.capsulearena.client.animation.AnimationBinding.sourceModelLoadedPose(model);
            int attached=0;
            for(var group:store.getGlobalScript().getEvents().values())for(var event:group)
                if(event.rawEventType==5||event.rawEventType==6) {
                    if(pose.getSourceNodeWorldTMExact(event.boneName)==null)missing.add(file+":"+event.boneName);
                    assertNotNull(store.getGlobalScript().getResourcePath(event.effectSlotIndex()));attached++;
                }
            assertTrue(attached>0,file+" static Global still owns live child effects");
        }
        System.out.println("FANG_LITERAL_GLOBAL_EXACT_MISSES "+missing);
        assertTrue(missing.contains("6753.mod:sword01"),"the real source lookup miss must not become a borrowed node");
    }
}
