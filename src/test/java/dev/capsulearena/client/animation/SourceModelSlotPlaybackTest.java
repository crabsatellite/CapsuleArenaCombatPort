package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelSlotPlaybackTest {
    private static float number(String h){return Float.intBitsToFloat((int)Long.parseLong(h,16));}
    private static SourceModelSlotPlayback.Slot slot(int index,float frame,int handle,int loop,int status){
        return new SourceModelSlotPlayback.Slot(index,frame,1,loop,.08f,.1f,handle,status);
    }
    private static void equalSlot(String[] row,int at,SourceModelSlotPlayback.Slot s){
        assertEquals(Integer.parseInt(row[at]),s.animation());assertEquals(number(row[at+1]),s.frame(),0);
        assertEquals(number(row[at+2]),s.rate(),0);assertEquals(Integer.parseInt(row[at+3]),s.loop());
        assertEquals(number(row[at+4]),s.blendElapsed(),0);assertEquals(number(row[at+5]),s.blendSeconds(),0);
        assertEquals(Integer.parseInt(row[at+6]),s.handle());
    }
    @Test void completeOriginalModelPlayRowsMatchEverySlotFrameRateBlendHandleAndEndReceipt()throws Exception{
        int count=0;
        for(String line:Files.readAllLines(Path.of(("build/native/"+ContentIdentity.researchPrefix()+"model-slot-play.stdout.csv")))){
            String[] r=line.split(",");if(!r[0].equals("play"))continue;
            int split=Integer.parseInt(r[1]),part=Integer.parseInt(r[2]),a=Integer.parseInt(r[3]),b=Integer.parseInt(r[4]);
            int oldLoop=Integer.parseInt(r[5]),status=Integer.parseInt(r[6]),control=Integer.parseInt(r[7]),loop=Integer.parseInt(r[8]);
            var m=new SourceModelSlotPlayback.Model(split==1,100,slot(a,9.5f,41,oldLoop,status),slot(a,7.75f,53,oldLoop,status),slot(b,17.25f,67,oldLoop,status));
            var result=SourceModelSlotPlayback.play(m,7,loop,1.25f,.01f,control==1,part);
            assertEquals(Integer.parseInt(r[9]),result.returnedHandle());assertEquals(Integer.parseInt(r[10]),result.model().nextHandle());
            var events=r[13].split(":");assertEquals(Integer.parseInt(events[0]),result.endedHandles().size());
            for(int i=1;i<events.length;i++)assertEquals(Integer.parseInt(events[i]),result.endedHandles().get(i-1));
            equalSlot(r,14,result.model().single());equalSlot(r,21,result.model().primary());equalSlot(r,28,result.model().secondary());count++;
        }
        assertEquals(1152,count,"original raw slot execution grid absent");
    }
    @Test void actualAnimationStateMatchesOriginalClockRowsAndUsesItsLastFrameIndex()throws Exception{
        int count=0;
        for(String line:Files.readAllLines(Path.of(("build/native/"+ContentIdentity.researchPrefix()+"model-slot-play.stdout.csv")))){
            String[] r=line.split(",");if(!r[0].equals("clock"))continue;
            boolean loop=r[1].equals("1");int terminal=Integer.parseInt(r[2]),start=Integer.parseInt(r[3]);
            float dt=number(r[4]),rate=number(r[5]),frame=start==0?0:start==1?terminal-.25f:terminal;
            float advanced=SourceModelSlotPlayback.advanceFrame(frame,dt,rate,terminal,loop);
            assertEquals(number(r[7]),advanced,0,"clock row "+line);
            var clip=new AnimationClip(new dev.capsulearena.format.ZoaAniFile(1,terminal,List.of(),"native-clock-fixture"));
            var state=new AnimationState();state.play(clip,false,rate);state.applySourceClockFrame(frame);
            state.updateRetainedControl(loop,rate);state.update(dt*AnimationState.MC_TPS);
            assertEquals(number(r[7]),state.getCurrentFrame(),0,"actual AnimationState row "+line);count++;
        }
        assertEquals(288,count);
    }
    @Test void retainedLoopChangeDoesNotSeekButCanResumeATerminalOneShot()throws Exception{
        var path=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/22463.ani"));
        var clip=new AnimationClip(dev.capsulearena.format.ZoaAniParser.parse(Files.readAllBytes(path),"22463.ani"));
        var a=new AnimationState();a.play(clip,false,1);a.update(100);assertTrue(a.isFinished());
        float before=a.getCurrentFrame();a.updateRetainedControl(true,.5f);
        assertEquals(before,a.getCurrentFrame());assertFalse(a.isFinished());a.update(0);assertEquals(0,a.getCurrentFrame());
        a.update(2);before=a.getCurrentFrame();a.updateRetainedControl(false,1.25f);assertEquals(before,a.getCurrentFrame());
    }
}
