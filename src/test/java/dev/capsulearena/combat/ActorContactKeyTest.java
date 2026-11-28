package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

final class ActorContactKeyTest {
    private final UUID actor=UUID.randomUUID(),target=UUID.randomUUID();
    @Test void immutableFullIdentityAndCanonicalRoundTrip(){
        var key=new ActorContactKey(actor,1,target,42072);assertEquals(key,ActorContactKey.decode(key.encode()));
        assertNull(ActorContactKey.decode(""));
        assertNotEquals(key,new ActorContactKey(UUID.randomUUID(),1,target,42072));
        assertNotEquals(key,new ActorContactKey(actor,2,target,42072));
        assertNotEquals(key,new ActorContactKey(actor,1,UUID.randomUUID(),42072));
        assertNotEquals(key,new ActorContactKey(actor,1,target,29027));
    }
    @Test void invalidOrAmbiguousCarrierRefused(){
        for(String value:new String[]{"bad",actor+":0:"+target+":1",actor+":1:"+target+":0",actor+":01:"+target+":1",actor+":1:"+target+":1:extra"})
            assertThrows(IllegalArgumentException.class,()->ActorContactKey.decode(value));
        assertThrows(IllegalArgumentException.class,()->new ActorContactKey(null,1,target,1));
    }
    @Test void independentChannelsReplayAndSameTickOutOfOrderContacts(){
        var ledger=new ActorContactPresentationLedger(8);var first=new ActorContactKey(actor,1,target,42072);
        var second=new ActorContactKey(actor,2,target,42072);
        assertTrue(ledger.admit(second,ActorContactPresentationLedger.Channel.SOUND));
        assertTrue(ledger.admit(first,ActorContactPresentationLedger.Channel.SOUND));
        for(var channel:ActorContactPresentationLedger.Channel.values()){
            if(channel!=ActorContactPresentationLedger.Channel.SOUND)assertTrue(ledger.admit(first,channel));
            assertFalse(ledger.admit(first,channel));
        }
        assertTrue(ledger.admit(new ActorContactKey(actor,1,UUID.randomUUID(),42072),ActorContactPresentationLedger.Channel.WORD));
        assertEquals(3,ledger.size());ledger.clear();assertEquals(0,ledger.size());assertTrue(ledger.admit(first,ActorContactPresentationLedger.Channel.SOUND));
    }
    @Test void explicitWindowBoundAndUnkeyedFamilies(){
        var ledger=new ActorContactPresentationLedger(2);
        for(int i=1;i<=5;i++)assertTrue(ledger.admit(new ActorContactKey(actor,i,target,1),ActorContactPresentationLedger.Channel.IMPACT));
        assertEquals(2,ledger.size());assertTrue(ledger.admit(null,ActorContactPresentationLedger.Channel.SOUND));
        assertTrue(ledger.admit(null,ActorContactPresentationLedger.Channel.SOUND));
    }
    @Test void keyedProtocolAndPersistenceCannotRegressToUnidentifiedOrCoalescedFeedback()throws Exception {
        var root=java.nio.file.Path.of("");
        var network=java.nio.file.Files.readString(root.resolve("src/main/java/dev/capsulearena/network/ArenaNetwork.java"));
        var version=java.util.regex.Pattern.compile("PROTOCOL_VERSION = \\\"(\\d+)\\\"").matcher(network);
        assertTrue(version.find());assertTrue(Integer.parseInt(version.group(1))>=29);
        for(String file:new String[]{"HitConfirmationSoundPayload.java","HitWordPayload.java"})
            assertTrue(java.nio.file.Files.readString(root.resolve("src/main/java/dev/capsulearena/network/"+file)).contains("ContactIdentityCodec.write"));
        assertTrue(java.nio.file.Files.readString(root.resolve("src/main/java/dev/capsulearena/network/ActorContactTracePayload.java")).contains("ActorContactKeyCodec.write"));
        var projectile=java.nio.file.Files.readString(root.resolve("src/main/java/dev/capsulearena/entity/ArenaProjectileEntity.java"));
        assertTrue(projectile.contains("tag.putLong(\"McActorContactOrdinal\",mcActorContactOrdinal)"));
        assertTrue(projectile.contains("Math.incrementExact(mcActorContactOrdinal)"));
        assertTrue(projectile.contains("if(getDeliveryKind()!=WeaponDeliveryKind.REMOTE_MELEE)publishSourceTraceSegment"));
        assertTrue(projectile.contains("contact, target==null?-1:target.getId(),getImpactScaleRaw()"));
        assertTrue(projectile.contains("beginActorShot()"));
        assertTrue(projectile.contains("if(victim!=null)applyOwnedSourceHit(owner,victim,contactKey)"));
        assertTrue(projectile.contains("impact.entityData.set(CONTINUING_RAY_IMPACT,true)"));
    }
}
