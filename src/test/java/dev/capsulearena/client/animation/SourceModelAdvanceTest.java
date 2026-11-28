package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelAdvanceTest {
    private static float raw(String value){return Float.intBitsToFloat((int)Long.parseUnsignedLong(value,16));}
    private static SourceModelSlotPlayback.Slot slot(int index,float frame,float rate,int loop,int handle,String action){
        return new SourceModelSlotPlayback.Slot(index,frame,rate,loop,0,.1f,handle,1,action);
    }
    private static SourceModelSlotPlayback.Slot empty(){return slot(-1,0,1,1,0,"");}
    private static SourceModelSlotPlayback.Lists lists(){return new SourceModelSlotPlayback.Lists(List.of(),List.of());}
    private static List<String> frozen(String map,String csv)throws Exception{
        var audit=JsonParser.parseString(Files.readString(Path.of(map))).getAsJsonObject();
        assertTrue(audit.get("passed").getAsBoolean());
        byte[] bytes=Files.readAllBytes(Path.of(csv));
        assertEquals(audit.getAsJsonObject("nativeBinding").get(csv).getAsString(),
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        return new String(bytes,java.nio.charset.StandardCharsets.UTF_8).lines().toList();
    }
    @Test void all288NativeClockRowsAlsoMatchNormalReceiptAndBlendWithoutRetiringTheSlot()throws Exception{
        int count=0;
        for(String line:frozen((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"model-slot-play.json"),("build/native/"+ContentIdentity.researchPrefix()+"model-slot-play.stdout.csv"))){
            String[] r=line.split(",");if(!r[0].equals("clock"))continue;
            int loop=Integer.parseInt(r[1]),terminal=Integer.parseInt(r[2]),start=Integer.parseInt(r[3]);
            float frame=start==0?0:start==1?terminal-.25f:terminal;
            var primary=new SourceModelSlotPlayback.Slot(0,frame,raw(r[5]),loop,raw(r[6]),.1f,53,3,"");
            var before=new SourceModelSlotPlayback.Model(true,100,empty(),primary,empty());
            var advanced=SourceModelSlotPlayback.advance(before,lists(),raw(r[4]),index->terminal);
            var receipt=advanced.lists().normal().getFirst();var actual=advanced.model().primary();
            assertEquals(1,advanced.lists().normal().size());
            assertEquals(raw(r[7]),actual.frame(),0,line);assertEquals(raw(r[8]),actual.blendElapsed(),0,line);
            assertEquals(Integer.parseInt(r[9])==1,receipt.terminal(),line);
            assertEquals(raw(r[10]),receipt.previousFrame(),0);assertEquals(raw(r[11]),receipt.frame(),0);
            assertEquals(raw(r[12]),receipt.terminalFrame(),0);assertEquals(Integer.parseInt(r[13]),receipt.handle());
            assertEquals(0,actual.animation());assertEquals(3,actual.status());assertEquals(100,advanced.model().nextHandle());count++;
        }
        assertEquals(288,count);
    }
    @Test void all120CompleteOriginalModelProducerUpdatesMatchOrderedHandleAndTerminalReceipts()throws Exception{
        record Running(SourceModelSlotPlayback.Model model,SourceModelSlotPlayback.Lists lists){}
        var running=new HashMap<String,Running>();int count=0;
        for(String line:frozen((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"transform-event-source-20261015.json"),("build/native/"+ContentIdentity.researchPrefix()+"transform-event.stdout.csv"))){
            String[] r=line.split(",");if(!r[0].equals("producer"))continue;
            int layout=Integer.parseInt(r[1]),loop=Integer.parseInt(r[2]);String key=r[1]+":"+r[2]+":"+r[3];
            var before=running.computeIfAbsent(key,k->new Running(new SourceModelSlotPlayback.Model(layout>=2,0,
                    slot(layout==1?0:-1,0,1,loop,41,""),slot(layout>=2?0:-1,0,1,loop,53,""),
                    slot(layout>=3?(layout==4?1:0):-1,0,1,loop,67,"")),lists()));
            var advanced=SourceModelSlotPlayback.advance(before.model(),before.lists(),1f/60f,index->2);
            var receipts=advanced.lists().normal();assertEquals(Integer.parseInt(r[5]),receipts.size(),line);
            for(int i=0;i<receipts.size();i++){
                var expected=r[7+i].split(":");assertEquals(Integer.parseInt(expected[0]),receipts.get(i).handle(),line);
                assertEquals(expected[1].equals("1"),receipts.get(i).terminal(),line);
            }
            if(layout==0){assertEquals(0,Integer.parseInt(r[6]));assertSame(before.lists(),advanced.lists());}
            else{assertEquals(2,Integer.parseInt(r[6]));assertNotSame(before.lists(),advanced.lists());}
            running.put(key,new Running(advanced.model(),advanced.lists()));count++;
        }
        assertEquals(120,count);assertEquals(20,running.size());
    }
    @Test void equalRawIndexAdvancesIndependentClocksButOnlyPublishesPrimaryNotHandleOrNameDedup(){
        var before=new SourceModelSlotPlayback.Model(true,99,empty(),slot(7,1,1,0,11,"primary-name"),slot(7,5,2,1,22,"secondary-name"));
        var after=SourceModelSlotPlayback.advance(before,lists(),.1f,i->10);
        assertEquals(4,after.model().primary().frame(),1e-6);assertEquals(0,after.model().secondary().frame());
        assertEquals(1,after.lists().normal().size());assertEquals("primary-name",after.lists().normal().getFirst().action());
        assertEquals(22,after.model().secondary().handle());assertEquals(2,after.model().secondary().rate());
    }
    @Test void distinctRawIndicesPublishPrimaryThenSecondaryEvenWithSameHandle(){
        var before=new SourceModelSlotPlayback.Model(true,99,empty(),slot(7,0,1,0,11,"p"),slot(8,0,1,0,11,"s"));
        var after=SourceModelSlotPlayback.advance(before,lists(),0,i->0);
        assertEquals(List.of("p","s"),after.lists().normal().stream().map(SourceModelSlotPlayback.Receipt::action).toList());
        assertTrue(after.lists().normal().stream().allMatch(SourceModelSlotPlayback.Receipt::terminal));
        assertEquals(2,after.lists().normal().size());
    }
    @Test void noSelectedActiveSlotRetainsBothQueuesEvenIfTheOtherModeHasAnActiveSlot(){
        var normal=new SourceModelSlotPlayback.Receipt(3,"old",true,0,1,1);
        var prior=new SourceModelSlotPlayback.Lists(List.of(normal),List.of(5));
        var before=new SourceModelSlotPlayback.Model(false,99,empty(),slot(7,0,1,0,11,"unused"),empty());
        var after=SourceModelSlotPlayback.advance(before,prior,1,i->{fail("no inactive ANI lookup");return 0;});
        assertSame(before,after.model());assertSame(prior,after.lists());
    }
    @Test void secondaryOnlyPublishesItsOwnReceiptAndDoesNotReadTheUnselectedSingleSlot(){
        var unobserved=new SourceModelSlotPlayback.Slot(99,0,1,0,0,0,55,0);
        var before=new SourceModelSlotPlayback.Model(true,99,unobserved,empty(),slot(7,3,2,0,22,"secondary"));
        var after=SourceModelSlotPlayback.advance(before,lists(),1f/60f,index->{assertEquals(7,index);return 100;});
        assertEquals(1,after.lists().normal().size());assertEquals("secondary",after.lists().normal().getFirst().action());
        assertEquals(4,after.model().secondary().frame(),1e-6);assertSame(unobserved,after.model().single());assertSame(before.primary(),after.model().primary());
    }
    @Test void activeAdvanceClearsBothOldQueuesAndNonloopTerminalRepeatsWithoutChangingRawStatus(){
        var before=new SourceModelSlotPlayback.Model(false,99,slot(7,10,0,2,3,"a"),empty(),empty());
        var prior=new SourceModelSlotPlayback.Lists(List.of(new SourceModelSlotPlayback.Receipt(999,"old",true,0,1,1)),List.of(55));
        for(int i=0;i<3;i++){
            var after=SourceModelSlotPlayback.advance(before,prior,0,index->10);
            assertEquals(3,after.lists().normal().getFirst().handle());assertTrue(after.lists().normal().getFirst().terminal());
            assertTrue(after.lists().replacementEnded().isEmpty());assertEquals(7,after.model().single().animation());
            assertEquals(1,after.model().single().status());before=after.model();prior=after.lists();
        }
    }
    @Test void rawNameComesFromActualPlayAndRetainedControlDoesNotRewriteIt(){
        var before=new SourceModelSlotPlayback.Model(false,0,empty(),empty(),empty());
        var first=SourceModelSlotPlayback.play(before,7,"first",1,1,.1f,false,0);
        var second=SourceModelSlotPlayback.play(first.model(),7,"other",0,2,.1f,true,0);
        assertEquals("first",second.model().single().action());assertEquals(first.returnedHandle(),second.returnedHandle());
        var unsigned=SourceModelSlotPlayback.play(before,7,1,1,.1f,false,0);
        assertThrows(IllegalStateException.class,()->SourceModelSlotPlayback.advance(unsigned.model(),lists(),0,i->10));
        var emptyName=SourceModelSlotPlayback.play(before,7,"",1,1,.1f,false,0);
        assertSame(before,emptyName.model());assertEquals(0,emptyName.returnedHandle());
    }
    @Test void rateWriterIsAbsolutePreservesOtherFieldsAndCanTargetOnlyPrimary(){
        var before=new SourceModelSlotPlayback.Model(true,99,empty(),slot(7,3,2,0,11,"p"),slot(8,5,3,1,22,"s"));
        var primary=SourceModelSlotPlayback.writeRate(before,-0.0f,true);
        assertEquals(Float.floatToRawIntBits(-0.0f),Float.floatToRawIntBits(primary.primary().rate()));
        assertSame(before.secondary(),primary.secondary());assertEquals(3,SourceModelSlotPlayback.liveRate(primary));
        var both=SourceModelSlotPlayback.writeRate(primary,.4f,false);
        assertEquals(.4f,both.primary().rate());assertEquals(.4f,both.secondary().rate());
        assertEquals("p",both.primary().action());assertEquals(3,both.primary().frame());assertEquals(11,both.primary().handle());
        assertThrows(IllegalArgumentException.class,()->SourceModelSlotPlayback.writeRate(before,Float.NaN,false));
    }
}
