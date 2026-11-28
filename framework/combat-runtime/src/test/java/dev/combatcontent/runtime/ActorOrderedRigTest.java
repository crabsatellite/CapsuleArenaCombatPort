package dev.combatcontent.runtime;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ActorOrderedRigTest {
    private static FolderPack pack()throws Exception{return FolderPack.load(Path.of("../content-protocol/examples/workshop"));}
    private static ActorProgram single(FolderPack p,String id){return ActorProgram.single(ActorAssembly.standard(p,new ContentId("example:workshop_"+id)));}
    private static JsonObject withoutModels(ActorExecution.View view){var json=new Gson().toJsonTree(view).getAsJsonObject();json.remove("models");return json;}
    @Test void realPackUsesOneServerPoseForMuzzlesAndPureProjectionWhileOldGameplayStateRemainsExact()throws Exception{
        var p=pack();var program=single(p,"ordered_scout");var rigged=new ActorExecution(program);var old=new ActorExecution(single(p,"scout"));int deliveries=0;boolean changedMuzzle=false;
        for(int step=0;step<80;step++){
            var input=new ActorExecution.Input(step%8<4?1:-1,0,0,step%9<4,false,step%12<5,0);
            var legacy=old.advance(input,true);var current=rigged.advance(input,true);
            assertEquals(withoutModels(old.view()),withoutModels(rigged.view()));assertEquals(legacy.deliveries().size(),current.deliveries().size());
            assertEquals(1+3L*(step+1),rigged.view().models().get("").revision());
            for(int i=0;i<current.deliveries().size();i++){var d=current.deliveries().get(i);assertEquals(program.appearance(current.view(),0).sockets().get(d.binding().muzzle()),d.muzzle());assertEquals(legacy.deliveries().get(i).epoch(),d.epoch());assertEquals(legacy.deliveries().get(i).frame(),d.frame());changedMuzzle|=!d.muzzle().equals(legacy.deliveries().get(i).muzzle());deliveries++;}
            var before=rigged.checkpoint();for(double partial:new double[]{0,.17,.5,1}){var first=program.appearance(before,partial);assertEquals(first,program.appearance(before,partial));}assertEquals(before,rigged.view());
        }
        assertTrue(deliveries>3);assertTrue(changedMuzzle,"declared-order gun child must consume the committed parent history, not the old stateless socket");
    }
    @Test void checkpointsKeepParkedFormsAndResumeTheSameActionsWithoutReplayOrPartialBadRestore()throws Exception{
        var p=pack();var program=new ActorProgram(p,new ContentId("example:workshop_ordered_morph"));var actor=new ActorExecution(program);var idle=ActorExecution.Input.idle(0);
        for(int i=0;i<8;i++)actor.advance(new ActorExecution.Input(1,0,0,false,false,true,0),true);
        for(int i=0;i<40&&actor.view().action()!=null;i++)actor.advance(idle,true);assertNull(actor.view().action());
        var scout=actor.view().models().get("scout");assertTrue(actor.requestForm("toggle"));actor.advance(idle,true);assertEquals(scout,actor.view().models().get("scout"));
        var saved=new Gson().fromJson(new Gson().toJson(actor.checkpoint()),ActorExecution.View.class);var restored=new ActorExecution(program);restored.restore(saved);assertEquals(saved,restored.view());
        for(int i=0;i<15;i++){assertEquals(actor.advance(idle,true),restored.advance(idle,true));}
        assertEquals("siege",actor.view().forms().form());var oldSiege=actor.view().models().get("siege");assertTrue(actor.requestForm("toggle"));
        for(int i=0;i<30&&actor.transforming();i++)actor.advance(idle,true);
        assertEquals("scout",actor.view().forms().form());assertEquals(scout.revision()+3,actor.view().models().get("scout").revision());assertTrue(actor.view().models().get("siege").revision()>=oldSiege.revision());
        var before=actor.checkpoint();var invalid=new TreeMap<>(before.models());var s=invalid.get("scout");invalid.put("scout",new DeclaredModelPose.Snapshot(s.rig(),Long.MAX_VALUE,s.words()));
        var bad=new ActorExecution.View(before.step(),before.selected(),before.actionEpoch(),before.actionWeapon(),before.action(),before.locomotion(),before.locomotionStart(),before.gauge(),before.magazines(),before.velocity(),before.stopped(),before.forms(),before.combat(),invalid);
        assertThrows(IllegalArgumentException.class,()->actor.restore(bad));assertEquals(before,actor.view());
    }
}
