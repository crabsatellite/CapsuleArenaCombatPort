package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
final class ActorShotKeyTest {
    @Test void missesHaveAnIdentityWithoutInventingATarget(){
        var key=new ActorShotKey(UUID.randomUUID(),1,42072);assertEquals(key,ActorShotKey.decode(key.encode()));
        assertNotEquals(key,new ActorShotKey(key.actorUuid(),2,key.weaponId()));assertNull(ActorShotKey.decode(""));
        assertThrows(IllegalArgumentException.class,()->new ActorShotKey(key.actorUuid(),0,key.weaponId()));
        assertThrows(IllegalArgumentException.class,()->ActorShotKey.decode(key.actorUuid()+":01:42072"));
    }
}
