package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AnimationProtocolTest {
    @TempDir Path temporary;
    private static Path example(){return Path.of("examples/articulated-probe");}
    private static ModelDocument model()throws Exception{return ModelCodec.decode(Files.readAllBytes(example().resolve("models/probe.cmodel.json")));}
    private static AnimationDocument clip()throws Exception{return AnimationDocument.decode(Files.readAllBytes(example().resolve("animations/swing.canim.json")));}
    private static AnimationDocument.Key key(int tick,List<Float> q){return new AnimationDocument.Key(tick,List.of(0f,0f,0f),q,List.of(1f,1f,1f));}

    @Test void explicitTimebasePoseHierarchyAndSocketUseAnalyticQuaternionExpectation()throws Exception{
        var model=model();var clip=clip();assertEquals(clip,AnimationDocument.decode(clip.encode()));
        for(int tick=0;tick<=120;tick++){
            var pose=PoseSampler.sample(model,clip,tick);double half=tick<=60?tick:120-tick;
            double theta=Math.PI/2*half/60;var socket=pose.sockets().get("tip");
            assertEquals(1.2*Math.cos(theta),socket.get(12),.00001,"socket x tick"+tick);
            assertEquals(half/60*.2+.4+1.2*Math.sin(theta),socket.get(13),.00001,"socket y tick"+tick);
            assertEquals(.02,socket.get(14),.00001);
            var arm=pose.nodes().get("arm");double determinant=arm.get(0)*arm.get(5)-arm.get(4)*arm.get(1);
            assertEquals(1,determinant,.00001,"no elementwise-matrix rotational shrinking");
        }
        var bound=PresentationDocument.decode(Files.readAllBytes(example().resolve("presentation.json")));bound.bind(model,Map.of(clip.id(),clip));
        assertEquals(bound,PresentationDocument.decode(bound.encode()));
        assertEquals(List.of("tool-b"),bound.action("tool-a").hiddenMeshes());
        assertThrows(UnsupportedOperationException.class,()->PoseSampler.sample(model,clip,0).nodes().clear());
    }

    @Test void explicitRestartOfSameClipAndRetainPauseTerminalNeverReplayMarkers()throws Exception{
        var clip=clip();var player=new AnimationPlayer();var a=new ContentId("example:action_a");var b=new ContentId("example:action_b");
        assertEquals(1,player.start(a,clip,false,1,false).size());long epoch=player.snapshot().epoch();
        var events=player.advanceSeconds(.5);assertEquals(List.of(new ContentId("example:contact")),events.stream().map(AnimationPlayer.Event::event).toList());
        assertEquals(30,player.snapshot().tick());assertTrue(player.start(a,clip,false,0,true).isEmpty());
        assertTrue(player.advanceSeconds(10).isEmpty());assertEquals(30,player.snapshot().tick());
        assertThrows(IllegalArgumentException.class,()->player.start(b,clip,false,1,true));
        assertEquals(epoch,player.snapshot().epoch());player.start(b,clip,false,1,false);
        assertEquals(epoch+1,player.snapshot().epoch());assertEquals(0,player.snapshot().tick());
        assertEquals(4,player.advanceTicks(120).size());assertTrue(player.snapshot().finished());assertTrue(player.advanceTicks(1).isEmpty());
        player.stop();assertFalse(player.active());assertThrows(IllegalStateException.class,player::snapshot);
    }

    @Test void loopBoundaryEventsHaveDistinctCycleOrdinalAndBudgetFailureIsAtomic()throws Exception{
        var player=new AnimationPlayer();var clip=clip();var action=new ContentId("example:loop");player.start(action,clip,true,1,false);
        var events=player.advanceTicks(240);
        assertEquals(10,events.size());assertEquals(10,events.stream().map(e->e.epoch()+":"+e.cycle()+":"+e.ordinal()).distinct().count());
        assertEquals(0,player.snapshot().tick());assertFalse(player.snapshot().finished());
        var before=player.snapshot();assertThrows(IllegalArgumentException.class,()->player.advanceTicks(120*2048));assertEquals(before,player.snapshot());
    }

    @Test void affineBindOfUnanimatedNodesAndAntipodalQuaternionAreNotGuessed()throws Exception{
        var model=model();var clip=new AnimationDocument(new ContentId("example:antipodal"),model.id(),60,2,List.of(
                new AnimationDocument.Track("body","linear_trs",List.of(key(0,List.of(0f,0f,0f,1f)),key(2,List.of(0f,0f,0f,-1f))))),List.of());
        var pose=PoseSampler.sample(model,clip,1);assertEquals(.4,pose.nodes().get("arm").get(13),.00001);
        assertEquals(1,pose.nodes().get("body").get(0),.00001);
        var step=new AnimationDocument(new ContentId("example:step"),model.id(),60,2,List.of(new AnimationDocument.Track("body","step",List.of(
                key(0,List.of(0f,0f,0f,1f)),key(2,List.of(0f,0f,1f,0f))))),List.of());
        assertEquals(1,PoseSampler.sample(model,step,1.99).nodes().get("body").get(0),.00001);
        assertEquals(-1,PoseSampler.sample(model,step,2).nodes().get("body").get(0),.00001);
    }

    @Test void folderLinksRegardlessOfMemberOrderAndRejectsWrongNodeClipAndHiddenMesh()throws Exception{
        var model=model();var clip=clip();var binding=PresentationDocument.decode(Files.readAllBytes(example().resolve("presentation.json")));
        var entries=new ArrayList<PackManifest.Entry>();
        for(var row:List.of(new Object[]{binding.id(),"presentation","binding.json",binding.encode()},new Object[]{clip.id(),"animation","clip.json",clip.encode()},new Object[]{model.id(),"model","model.json",ModelCodec.encode(model)})){
            byte[] bytes=(byte[])row[3];Files.write(temporary.resolve((String)row[2]),bytes);entries.add(new PackManifest.Entry((ContentId)row[0],(String)row[1],(String)row[2],FolderPack.sha256(bytes)));
        }
        var manifest=new PackManifest(new ContentId("example:linked"),"LicenseRef-Private-Original-Example",entries);Files.write(temporary.resolve("pack.json"),manifest.encode());
        var pack=FolderPack.load(temporary);assertEquals(1,pack.animations().size());assertEquals(1,pack.presentations().size());
        var wrongNode=new AnimationDocument(clip.id(),model.id(),60,1,List.of(new AnimationDocument.Track("absent","step",List.of(key(0,List.of(0f,0f,0f,1f))))),List.of());
        assertThrows(IllegalArgumentException.class,()->wrongNode.bind(model));
        assertThrows(IllegalArgumentException.class,()->binding.bind(model,Map.of()));
        var wrongMesh=new PresentationDocument(binding.id(),model.id(),binding.sockets(),List.of(new PresentationDocument.Action("x",clip.id(),false,List.of("absent"))));
        assertThrows(IllegalArgumentException.class,()->wrongMesh.bind(model,pack.animations()));
        assertThrows(IllegalArgumentException.class,()->new AnimationDocument.Track("root","linear_trs",List.of(key(0,List.of(0f,0f,0f,1f)),key(0,List.of(0f,0f,0f,1f)))));
        assertThrows(IllegalArgumentException.class,()->new AnimationDocument.Key(0,List.of(0f,0f,0f),List.of(0f,0f,0f,0f),List.of(1f,1f,1f)));
    }
}
