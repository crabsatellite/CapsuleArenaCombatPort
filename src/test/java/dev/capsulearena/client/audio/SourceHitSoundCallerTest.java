package dev.capsulearena.client.audio;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SourceHitSoundCallerTest {
    @Test void creatorPrimaryAndTwoActorsRetainThreeIndependentNativeHandles() {
        var creator=UUID.randomUUID();var a=UUID.randomUUID();var b=UUID.randomUUID();
        var primary=new SourceHitSoundCaller(creator,creator);
        var first=new SourceHitSoundCaller(creator,a);var second=new SourceHitSoundCaller(creator,b);
        var handles=new HashMap<SourceHitSoundCaller,Long>();handles.put(primary,1L);handles.put(first,2L);handles.put(second,3L);
        assertEquals(3,handles.size());assertEquals(2L,handles.get(new SourceHitSoundCaller(creator,a)));
        assertNotEquals(first,second);assertNotEquals(primary,first);
        handles.keySet().removeIf(k->k.callerUuid().equals(a));assertEquals(2,handles.size());
        assertEquals(3L,handles.get(second));assertEquals(1L,handles.get(primary));
    }
    @Test void stolenRecipientDoesNotReplaceThePresentationCreator() {
        var creator=UUID.randomUUID();var thief=UUID.randomUUID();var actor=UUID.randomUUID();
        assertNotEquals(new SourceHitSoundCaller(creator,actor),new SourceHitSoundCaller(thief,actor));
        assertThrows(IllegalArgumentException.class,()->new SourceHitSoundCaller(creator,null));
    }
    @Test void actualWireAndReceiverRetainCallerUuidAndProtocolRejectsOldPayloadShape() throws Exception {
        var root=Path.of("").toAbsolutePath();
        var payload=Files.readString(root.resolve("src/main/java/dev/capsulearena/network/HitConfirmationSoundPayload.java"));
        assertTrue(payload.contains("buffer.writeUUID(value.callerUuid)"));
        assertTrue(payload.contains("buffer.readBoolean(),buffer.readUUID()"));
        var receiver=Files.readString(root.resolve("src/main/java/dev/capsulearena/client/audio/SourceHitConfirmationSoundInstance.java"));
        assertTrue(receiver.contains("new SourceHitSoundCaller(contact.ownerUuid(),contact.callerUuid())"));
        assertFalse(receiver.contains("Map<UUID, Long> OWNER_HANDLES"));
        var entity=Files.readString(root.resolve("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(entity.contains("presentationOwner.publishOrdinarySourceHitWord"));
        assertTrue(entity.contains("presentationOwner.publishSourceHitConfirmationSound"));
        var protocol=java.util.regex.Pattern.compile("PROTOCOL_VERSION = \\\"(\\d+)\\\"").matcher(Files.readString(root.resolve("src/main/java/dev/capsulearena/network/ArenaNetwork.java")));
        assertTrue(protocol.find());assertTrue(Integer.parseInt(protocol.group(1))>=27,"caller UUID payload must reject pre27 wire peers");
    }
}
