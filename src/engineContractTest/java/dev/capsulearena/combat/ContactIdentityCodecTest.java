package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import dev.capsulearena.network.ContactIdentityCodec;
import static org.junit.jupiter.api.Assertions.*;

class ContactIdentityCodecTest {
    RegistryFriendlyByteBuf buffer(){return new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);}
    @Test void taggedRoundTripsPreserveBothNamespacesAndNull(){
        var owner=UUID.randomUUID();var target=UUID.randomUUID();var release=UUID.randomUUID();
        var b=buffer();try{
            ContactIdentityCodec.write(b,null);assertNull(ContactIdentityCodec.read(b));
            ContactIdentity actor=new ActorContactKey(release,3,target,42072);
            ContactIdentityCodec.write(b,actor);assertEquals(actor,ContactIdentityCodec.read(b));
            for(var origin:OrdinaryShotKey.Origin.values()){
                ContactIdentity key=new OrdinaryContactKey(new OrdinaryShotKey(owner,release,12,41002,-1,origin),4,target);
                ContactIdentityCodec.write(b,key);assertEquals(key,ContactIdentityCodec.read(b));
            }
            assertEquals(0,b.readableBytes());
        }finally{b.release();}
    }
    @Test void unknownTagsAndOriginsFailClosed(){
        var b=buffer();try{
            b.writeVarInt(3);assertThrows(IllegalArgumentException.class,()->ContactIdentityCodec.read(b));
        }finally{b.release();}
        var invalid=buffer();try{
            invalid.writeVarInt(2);invalid.writeUUID(UUID.randomUUID());invalid.writeUUID(UUID.randomUUID());invalid.writeVarLong(1);
            invalid.writeVarInt(41002);invalid.writeVarInt(-1);invalid.writeVarInt(99);
            assertThrows(IllegalArgumentException.class,()->ContactIdentityCodec.read(invalid));
        }finally{invalid.release();}
    }
}
