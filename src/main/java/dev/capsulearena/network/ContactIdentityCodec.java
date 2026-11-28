package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import dev.capsulearena.combat.*;

/** Tagged MC protocol40 identity; ActorContactTrace keeps its existing codec.
 * No silent reinterpretation of ordinary deliveries as native autonomous actors. */
public final class ContactIdentityCodec {
    private ContactIdentityCodec(){}
    public static void write(RegistryFriendlyByteBuf b,ContactIdentity key){
        if(key==null){b.writeVarInt(0);return;}
        if(key instanceof ActorContactKey actor){
            b.writeVarInt(1);b.writeUUID(actor.actorUuid());b.writeVarLong(actor.ordinal());
            b.writeUUID(actor.targetUuid());b.writeVarInt(actor.weaponId());return;
        }
        var ordinary=(OrdinaryContactKey)key;var shot=ordinary.shot();
        b.writeVarInt(2);b.writeUUID(shot.ownerUuid());b.writeUUID(shot.releaseUuid());b.writeVarLong(shot.actionSequence());
        b.writeVarInt(shot.weaponId());b.writeVarInt(shot.memberIndex());b.writeVarInt(shot.origin().ordinal());
        b.writeVarLong(ordinary.ordinal());b.writeUUID(ordinary.targetUuid());
    }
    public static ContactIdentity read(RegistryFriendlyByteBuf b){
        int tag=b.readVarInt();
        if(tag==0)return null;
        if(tag==1)return new ActorContactKey(b.readUUID(),b.readVarLong(),b.readUUID(),b.readVarInt());
        if(tag!=2)throw new IllegalArgumentException("unknown MC contact identity tag");
        var owner=b.readUUID();var release=b.readUUID();long action=b.readVarLong();
        int weapon=b.readVarInt(),member=b.readVarInt(),origin=b.readVarInt();
        var origins=OrdinaryShotKey.Origin.values();
        if(origin<0||origin>=origins.length)throw new IllegalArgumentException("unknown MC release origin");
        var shot=new OrdinaryShotKey(owner,release,action,weapon,member,origins[origin]);
        return new OrdinaryContactKey(shot,b.readVarLong(),b.readUUID());
    }
}
