package dev.capsulearena.combat;

import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import dev.capsulearena.network.FunnelInitializationSoundPayload;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class FunnelInitializationSoundTest {
    @Test void initializationIdentityRoundTripsAndRestrictsTheTwoPilotAudiences(){
        var owner=UUID.randomUUID();var target=UUID.randomUUID();
        var p=new FunnelInitializationSoundPayload(10,owner,20,target,30,UUID.randomUUID(),42072,1,100,1234);
        var b=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try{
            FunnelInitializationSoundPayload.STREAM_CODEC.encode(b,p);
            var copy=FunnelInitializationSoundPayload.STREAM_CODEC.decode(b);
            assertEquals(p,copy);assertEquals(0,b.readableBytes());
            assertTrue(copy.addresses(10,owner));assertTrue(copy.addresses(20,target));
            assertFalse(copy.addresses(30,p.actorUuid()));
            assertFalse(copy.addresses(10,UUID.randomUUID()));assertFalse(copy.addresses(20,owner));
        }finally{b.release();}
    }
    @Test void invalidInitializationCannotEnterTheWireOrPlaybackPath(){
        var a=UUID.randomUUID();var t=UUID.randomUUID();var actor=UUID.randomUUID();
        assertThrows(IllegalArgumentException.class,()->new FunnelInitializationSoundPayload(1,a,2,t,3,actor,42072,0,0,0));
        assertThrows(IllegalArgumentException.class,()->new FunnelInitializationSoundPayload(1,a,-1,t,3,actor,42072,1,0,0));
        assertThrows(IllegalArgumentException.class,()->new FunnelInitializationSoundPayload(1,a,2,t,3,null,42072,1,0,0));
    }
}
