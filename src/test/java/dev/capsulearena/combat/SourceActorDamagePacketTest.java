package dev.capsulearena.combat;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceActorDamagePacketTest {
    private static SourceShieldHitResolver.Vector3 v(double x,double y,double z){return new SourceShieldHitResolver.Vector3(x,y,z);}
    @Test void actorAndCreatorOnOppositeSidesCannotShareBackDamageMode() {
        var target=v(0,0,0);var facing=v(0,0,1);
        int actor=SourceActorDamagePacket.direction(facing,v(0,0,-1),target,v(0,0,5));
        int root=SourceActorDamagePacket.direction(facing,v(0,0,1),target,v(0,0,-5));
        assertNotEquals(actor,root);assertNotEquals(SourceActorDamagePacket.mode(actor),SourceActorDamagePacket.mode(root));
    }
    @Test void suppliedActorPacketOwnsImmutableIntegerAndOriginalRemappedIdentities() {
        var packet=new SourceActorDamagePacket.Delivery(900,900,false,2,2,10,20,30,1,2,42072,1000,999.9f,999,41,.9003128f,0,1);
        SourceIntegerDamagePacket carrier=packet;assertEquals(900,carrier.reportedRaw());assertEquals(10,packet.originalCreatorId());
        assertEquals(20,packet.creditedOwnerId());assertEquals(2,SourceActorDamagePacket.mode(2));assertEquals(0,SourceActorDamagePacket.mode(1));
    }
}
