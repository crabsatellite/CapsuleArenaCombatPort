package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class OrdinaryContactKeyTest {
    final UUID owner=UUID.randomUUID(),release=UUID.randomUUID(),target=UUID.randomUUID();
    OrdinaryShotKey shot(){return new OrdinaryShotKey(owner,release,17,41002,-1,OrdinaryShotKey.Origin.DELIVERY);}
    @Test void canonicalRoundTripAndOwnerIsCallerNotDelivery(){
        var key=new OrdinaryContactKey(shot(),1,target);
        assertEquals(shot(),OrdinaryShotKey.decode(shot().encode()));
        assertEquals(key,OrdinaryContactKey.decode(key.encode()));
        assertEquals(owner,key.callerUuid());assertNotEquals(release,key.callerUuid());
        assertNull(OrdinaryShotKey.decode(""));assertNull(OrdinaryContactKey.decode(""));
    }
    @Test void malformedAndNoncanonicalRefused(){
        for(String value:new String[]{"bad",shot().encode()+":extra",shot().encode().replace(":17:",":017:"),
                shot().encode().replace(":41002:",":0:"),shot().encode().replace(":-1:",":-2:"),shot().encode().replace("DELIVERY","UNKNOWN")})
            assertThrows(IllegalArgumentException.class,()->OrdinaryShotKey.decode(value));
        var key=new OrdinaryContactKey(shot(),1,target);
        for(String value:new String[]{"bad",key.encode()+"|extra",key.encode().replace("|1|","|01|"),key.encode().replace("|1|","|0|")})
            assertThrows(IllegalArgumentException.class,()->OrdinaryContactKey.decode(value));
    }
    @Test void exactReplayOnlyNotOtherChannelsTargetsOrdinalsMembersOrReleases(){
        var ledger=new ActorContactPresentationLedger(64);var key=new OrdinaryContactKey(shot(),1,target);
        for(var channel:ActorContactPresentationLedger.Channel.values()){
            assertTrue(ledger.admit(key,channel));assertFalse(ledger.admit(key,channel));
        }
        var alternatives=java.util.List.of(new OrdinaryContactKey(shot(),2,target),new OrdinaryContactKey(shot(),1,UUID.randomUUID()),
                new OrdinaryContactKey(new OrdinaryShotKey(owner,release,17,41002,0,OrdinaryShotKey.Origin.DELIVERY),1,target),
                new OrdinaryContactKey(new OrdinaryShotKey(owner,UUID.randomUUID(),17,41002,-1,OrdinaryShotKey.Origin.DELIVERY),1,target),
                new ActorContactKey(release,1,target,41002));
        for(var other:alternatives)assertTrue(ledger.admit(other,ActorContactPresentationLedger.Channel.SOUND));
        assertEquals(6,ledger.size());
    }
    @Test void releaseProvenanceAndExplicitContactOnlyAreDistinct(){
        var contactOnly=new OrdinaryShotKey(owner,release,17,41002,-1,OrdinaryShotKey.Origin.CONTACT_ONLY);
        assertNotEquals(shot(),contactOnly);assertEquals(contactOnly,OrdinaryShotKey.decode(contactOnly.encode()));
        assertThrows(IllegalArgumentException.class,()->new OrdinaryContactKey(shot(),0,target));
    }
}
