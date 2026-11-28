package dev.capsulearena.movement;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceJumpActionTimelineTest {
    @Test void everyDeclaredJumpActionHasItsLiteralFrameDomainAndNoInventedClockControls() throws Exception {
        var root=JsonParser.parseString(Files.readString(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/jump_action_timing.json")))).getAsJsonObject();
        var profiles=root.getAsJsonObject("profiles");assertEquals(1111,profiles.size());
        for(var entry:profiles.entrySet()){
            var p=SourceJumpActionTimeline.get(entry.getKey());assertNotNull(p);assertTrue(p.supportedClock());
            assertEquals("jump_01",p.action());assertTrue(p.controls().isEmpty());
            try(var stream=Files.newInputStream(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/")+p.animation()+".ani"))){
                byte[] header=stream.readNBytes(13);assertEquals(13,header.length);
                assertEquals(Byte.toUnsignedInt(header[5])+1,p.frames());
            }
        }
    }
    @Test void machineStartCannotBorrowItsIdleOrStandingRifleAction(){
        var p=SourceJumpActionTimeline.get("10001");assertNotNull(p);
        assertEquals("0209",p.model());assertEquals("0622",p.animation());assertEquals(16,p.frames());
        assertEquals("jump_01",p.sourceControls().action());assertNotEquals("2925",p.animation());
        assertNull(SourceJumpActionTimeline.get("unknown-missing-unit"));
    }
}
