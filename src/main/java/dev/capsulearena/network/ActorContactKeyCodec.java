package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import dev.capsulearena.combat.ActorContactKey;

/** MC adapter protocol, not the native A2A/A7 packet layout. */
public final class ActorContactKeyCodec {
    private ActorContactKeyCodec(){}
    public static void write(RegistryFriendlyByteBuf b,ActorContactKey key){
        b.writeBoolean(key!=null);if(key!=null){b.writeUUID(key.actorUuid());b.writeVarLong(key.ordinal());b.writeUUID(key.targetUuid());b.writeVarInt(key.weaponId());}
    }
    public static ActorContactKey read(RegistryFriendlyByteBuf b){return b.readBoolean()
            ?new ActorContactKey(b.readUUID(),b.readVarLong(),b.readUUID(),b.readVarInt()):null;}
}
