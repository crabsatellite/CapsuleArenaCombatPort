package dev.capsulearena.combat;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceServerHurtWatchdogTest {
    @Test void all270UnchangedNativeRowsMatchExactSigned32Predicate() throws Exception {
        var input=getClass().getClassLoader().getResourceAsStream("source/hurt_watchdog_native.csv");assertNotNull(input);
        int count=0;
        try(var r=new BufferedReader(new InputStreamReader(input,StandardCharsets.US_ASCII))){
            for(String line;(line=r.readLine())!=null;)if(line.startsWith("sample,")){
                String[] a=line.split(",");int state=(int)Long.parseLong(a[1]),since=(int)Long.parseLong(a[2]),now=(int)Long.parseLong(a[3]);
                assertEquals(a[7].equals("1"),SourceServerHurtWatchdog.restoresNormal(state,since,now),line);count++;
            }
        }
        assertEquals(270,count);
    }
    @Test void watchdogSecondsFollowServerTicks(){
        assertEquals(0,SourceServerHurtWatchdog.gameSeconds(0));
        assertEquals(0,SourceServerHurtWatchdog.gameSeconds(19));
        assertEquals(1,SourceServerHurtWatchdog.gameSeconds(20));
        assertEquals(10,SourceServerHurtWatchdog.gameSeconds(219));
        // A capture at tick 1000 (second 50) is released only after 220 more ticks: second 61.
        assertFalse(SourceServerHurtWatchdog.restoresNormal(3,SourceServerHurtWatchdog.gameSeconds(1000),SourceServerHurtWatchdog.gameSeconds(1219)));
        assertTrue(SourceServerHurtWatchdog.restoresNormal(3,SourceServerHurtWatchdog.gameSeconds(1000),SourceServerHurtWatchdog.gameSeconds(1220)));
    }
    @Test void modelBankUpdatesAndRepeatedStatusSamplesCannotExtendOriginalTimestamp(){
        var c=new SourceServerHurtRecord();
        c.writeState(2,SourceServerHurtRecord.TimestampWrite.WRITE_VALUE,100);
        c.writeState(2,SourceServerHurtRecord.TimestampWrite.KEEP,104);
        assertEquals(100,c.snapshot().sinceSeconds());assertFalse(c.consumeWatchdog(105));
        assertTrue(c.consumeWatchdog(106));assertEquals(new SourceServerHurtRecord.Snapshot(1,0),c.snapshot());
        assertFalse(c.consumeWatchdog(999));
        c.writeState(2,SourceServerHurtRecord.TimestampWrite.WRITE_VALUE,1000);
        assertEquals(1000,c.snapshot().sinceSeconds());assertFalse(c.consumeWatchdog(999));
    }
    @Test void normalStatusDoesNotCancelNewAniOrInventAnotherMovementExit(){
        var c=new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001","knockdown"),true);
        c.advance(false);c.exitMovementOwner();float frame=c.sample().frame();
        assertEquals(SourceReactionTimeline.Stage.DONE,c.acceptNormalStatus().stage());
        assertFalse(c.sample().movementLocked());assertEquals(-1,c.sample().tailUpdates());assertEquals(frame,c.sample().frame());
        var active=new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001","knockdown"),true);
        assertTrue(active.acceptNormalStatus().movementLocked(),"NORMAL alone does not queue WAIT in6D84B0");
    }
}
