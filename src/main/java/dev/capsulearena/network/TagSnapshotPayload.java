package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.battle.SourceTagView;
import java.util.*;

public record TagSnapshotPayload(UUID request, boolean accepted, SourceTagView view) implements CustomPacketPayload {
    public static final UUID NONE=new UUID(0,0);
    public static final Type<TagSnapshotPayload> TYPE=new Type<>(ResourceLocation.parse("capsulearena:tag_snapshot"));
    public static final StreamCodec<RegistryFriendlyByteBuf,TagSnapshotPayload> STREAM_CODEC=StreamCodec.of((b,p)->{
        var v=p.view;b.writeUUID(p.request);b.writeBoolean(p.accepted);
        b.writeUUID(v.authority());b.writeUUID(v.pilot());b.writeUUID(v.entity());b.writeLong(v.revision());
        b.writeVarInt(v.phase());b.writeVarInt(v.active());b.writeVarInt(v.charges());b.writeBoolean(v.ready());
        b.writeVarInt(v.cooldownSeconds());b.writeBoolean(v.quiescent());b.writeVarInt(v.shipId());b.writeBoolean(v.deckCooldownComplete());b.writeVarInt(v.banks().size());
        for(var bank:v.banks()){b.writeVarInt(bank.unitId());b.writeLong(bank.hp());b.writeLong(bank.fullHp());}
    },b->{
        var request=b.readUUID();boolean accepted=b.readBoolean();var authority=b.readUUID();var pilot=b.readUUID();var entity=b.readUUID();long revision=b.readLong();
        int phase=b.readVarInt(),active=b.readVarInt(),charges=b.readVarInt();boolean ready=b.readBoolean();
        int seconds=b.readVarInt();boolean quiescent=b.readBoolean();int ship=b.readVarInt();boolean deckReady=b.readBoolean();int n=b.readVarInt();
        if(n<1 || n>4)throw new IllegalArgumentException("tag packet bank count");
        List<SourceTagView.Bank> banks=new ArrayList<>();
        for(int i=0;i<n;i++)banks.add(new SourceTagView.Bank(b.readVarInt(),b.readLong(),b.readLong()));
        return new TagSnapshotPayload(request,accepted,new SourceTagView(authority,pilot,entity,revision,phase,active,charges,ready,seconds,quiescent,ship,deckReady,banks));
    });
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
