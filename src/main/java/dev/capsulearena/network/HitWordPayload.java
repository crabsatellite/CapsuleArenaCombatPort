package dev.capsulearena.network;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.combat.SourceHitWordRegistry;
/** One server-authoritative contact word. No dependency on a surviving victim entity. */
public record HitWordPayload(int ownerId,int targetId,int gridId,int weaponPowerRaw,Vec3 position,float scaleOverride,boolean sourceScoped,dev.capsulearena.combat.ContactIdentity contactKey) implements CustomPacketPayload {
    public HitWordPayload(int ownerId,int targetId,int gridId,int power,Vec3 position,float scale,boolean scoped){this(ownerId,targetId,gridId,power,position,scale,scoped,null);}
    public HitWordPayload(int ownerId,int targetId,int gridId,int power,Vec3 position){this(ownerId,targetId,gridId,power,position,0,false);}
    public HitWordPayload(int ownerId,int targetId,int gridId,int power,Vec3 position,float scale){this(ownerId,targetId,gridId,power,position,scale,false);}
    public HitWordPayload {
        if(SourceHitWordRegistry.get(gridId)==null||weaponPowerRaw<0||!Float.isFinite(scaleOverride)||scaleOverride<0||!Double.isFinite(position.x)||!Double.isFinite(position.y)||!Double.isFinite(position.z))
            throw new IllegalArgumentException("invalid hit-word event");
    }
    public static final Type<HitWordPayload> TYPE=new Type<>(ResourceLocation.parse("capsulearena:hit_word"));
    public static final StreamCodec<RegistryFriendlyByteBuf,HitWordPayload> STREAM_CODEC=StreamCodec.of(
        (b,p)->{b.writeVarInt(p.ownerId);b.writeVarInt(p.targetId);b.writeVarInt(p.gridId);b.writeVarInt(p.weaponPowerRaw);
            b.writeDouble(p.position.x);b.writeDouble(p.position.y);b.writeDouble(p.position.z);b.writeFloat(p.scaleOverride);b.writeBoolean(p.sourceScoped);ContactIdentityCodec.write(b,p.contactKey);},
        b->new HitWordPayload(b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readVarInt(),new Vec3(b.readDouble(),b.readDouble(),b.readDouble()),b.readFloat(),b.readBoolean(),ContactIdentityCodec.read(b)));
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
