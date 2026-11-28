package dev.capsulearena.network;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.battle.SourceGridView;
import java.util.*;
public record GridSnapshotPayload(UUID request,int rejection,SourceGridView view) implements CustomPacketPayload {
    public static final UUID NONE=new UUID(0,0);
    public static final Type<GridSnapshotPayload> TYPE=new Type<>(ResourceLocation.parse("capsulearena:grid_snapshot"));
    public static final StreamCodec<RegistryFriendlyByteBuf,GridSnapshotPayload> STREAM_CODEC=StreamCodec.of((b,p)->{
        var v=p.view;b.writeUUID(p.request);b.writeInt(p.rejection);
        b.writeUUID(v.authority());b.writeUUID(v.pilot());b.writeUUID(v.entity());b.writeLong(v.revision());
        b.writeVarInt(v.phase());b.writeVarInt(v.active());b.writeVarInt(v.count());b.writeBoolean(v.resetFlag());b.writeBoolean(v.destroyed());
        b.writeVarInt(v.sequence());b.writeVarInt(v.shipCount());b.writeLong(v.waitSeconds());b.writeVarInt(v.shipId());b.writeVarInt(v.banks().size());
        for(var bank:v.banks()){b.writeVarInt(bank.unitId());b.writeLong(bank.hp());b.writeLong(bank.fullHp());}
    },b->{
        var request=b.readUUID();int rejection=b.readInt();var authority=b.readUUID();var pilot=b.readUUID();var entity=b.readUUID();long revision=b.readLong();
        int phase=b.readVarInt(),active=b.readVarInt(),count=b.readVarInt();boolean flag=b.readBoolean(),dead=b.readBoolean();
        int sequence=b.readVarInt(),shipCount=b.readVarInt();long wait=b.readLong();int ship=b.readVarInt(),n=b.readVarInt();
        if(n<1 || n>4)throw new IllegalArgumentException("Grid packet bank count");
        List<SourceGridView.Bank> banks=new ArrayList<>();for(int i=0;i<n;i++)banks.add(new SourceGridView.Bank(b.readVarInt(),b.readLong(),b.readLong()));
        return new GridSnapshotPayload(request,rejection,new SourceGridView(authority,pilot,entity,revision,phase,active,count,flag,dead,sequence,shipCount,wait,ship,banks));
    });
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
