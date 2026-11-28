package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import java.util.*;

public record RoomSnapshotPayload(UUID request,int status,UUID room,long revision,UUID host,int mode,int duration,
                                  int phase,int winner,int stars1,int stars2,List<Seat> seats,List<Offer> offers,int roomType,int aiDifficulty) implements CustomPacketPayload {
    public RoomSnapshotPayload(UUID request,int status,UUID room,long revision,UUID host,int mode,int duration,
                               int phase,int winner,int stars1,int stars2,List<Seat> seats,List<Offer> offers,int roomType) {
        this(request,status,room,revision,host,mode,duration,phase,winner,stars1,stars2,seats,offers,roomType,1);
    }
    public RoomSnapshotPayload(UUID request,int status,UUID room,long revision,UUID host,int mode,int duration,
                               int phase,int winner,int stars1,int stars2,List<Seat> seats,List<Offer> offers) {
        this(request,status,room,revision,host,mode,duration,phase,winner,stars1,stars2,seats,offers,2);
    }
    public record Seat(UUID pilot,int unit,int team,boolean ready,int entityId,List<Integer> banks,int shipId,int stars,int kills,int deaths,int rank) {
        public Seat {banks=List.copyOf(banks);if(banks.isEmpty() || banks.size()>4 || banks.getFirst()!=unit
                || banks.stream().anyMatch(i->i<=0) || shipId<0 || rank<0 || rank>12)throw new IllegalArgumentException("room deck/rank bounds");}
        public Seat(UUID pilot,int unit,int team,boolean ready,int entityId,List<Integer> banks,int shipId){this(pilot,unit,team,ready,entityId,banks,shipId,0,0,0,0);}
        public Seat(UUID pilot,int unit,int team,boolean ready,int entityId){this(pilot,unit,team,ready,entityId,List.of(unit),0);}
    }
    public record Offer(UUID room,long revision,int mode,int count,int roomType) {
        public Offer {if(roomType!=1 && roomType!=2 || roomType==1 && mode!=1)throw new IllegalArgumentException("explicit room type");}
        public Offer(UUID room,long revision,int mode,int count){this(room,revision,mode,count,2);}
    }
    public dev.capsulearena.battle.SourceRoomView view() {
        return new dev.capsulearena.battle.SourceRoomView(room,revision,host,mode,phase,winner,status,
                seats.stream().map(s -> new dev.capsulearena.battle.SourceRoomView.Seat(s.pilot,s.unit,s.team,s.ready,s.banks,s.shipId,s.stars,s.kills,s.deaths,s.rank)).toList(),roomType,aiDifficulty);
    }
    public RoomSnapshotPayload { seats=List.copyOf(seats); offers=List.copyOf(offers); if(aiDifficulty<0 || aiDifficulty>2 || seats.size()>12 || offers.size()>12
            || roomType!=1 && roomType!=2 || roomType==1 && mode!=1)throw new IllegalArgumentException("room packet bounds/type"); }
    public static final Type<RoomSnapshotPayload> TYPE=new Type<>(ResourceLocation.parse("capsulearena:room_snapshot"));
    private static int count(RegistryFriendlyByteBuf b) { int n=b.readVarInt();if(n<0 || n>12)throw new IllegalArgumentException("room packet count");return n; }
    public static final StreamCodec<RegistryFriendlyByteBuf,RoomSnapshotPayload> STREAM_CODEC=StreamCodec.of((b,p) -> {
        b.writeUUID(p.request);b.writeVarInt(p.status);b.writeUUID(p.room);b.writeLong(p.revision);b.writeUUID(p.host);
        b.writeVarInt(p.mode);b.writeVarInt(p.duration);b.writeVarInt(p.phase);b.writeVarInt(p.winner);b.writeInt(p.stars1);b.writeInt(p.stars2);b.writeVarInt(p.roomType);b.writeVarInt(p.aiDifficulty);
        b.writeVarInt(p.seats.size());for(var s:p.seats){b.writeUUID(s.pilot);b.writeVarInt(s.unit);b.writeVarInt(s.team);b.writeBoolean(s.ready);b.writeVarInt(s.entityId);b.writeVarInt(s.banks.size());for(int id:s.banks)b.writeVarInt(id);b.writeVarInt(s.shipId);b.writeInt(s.stars);b.writeInt(s.kills);b.writeInt(s.deaths);b.writeVarInt(s.rank);}
        b.writeVarInt(p.offers.size());for(var o:p.offers){b.writeUUID(o.room);b.writeLong(o.revision);b.writeVarInt(o.mode);b.writeVarInt(o.count);b.writeVarInt(o.roomType);}
    },b -> {
        var request=b.readUUID();int status=b.readVarInt();var room=b.readUUID();long revision=b.readLong();var host=b.readUUID();
        int mode=b.readVarInt(),duration=b.readVarInt(),phase=b.readVarInt(),winner=b.readVarInt(),s1=b.readInt(),s2=b.readInt(),roomType=b.readVarInt(),difficulty=b.readVarInt();
        List<Seat> seats=new ArrayList<>();int n=count(b);for(int i=0;i<n;i++){
            var pilot=b.readUUID();int unit=b.readVarInt(),team=b.readVarInt();boolean ready=b.readBoolean();int entity=b.readVarInt(),size=b.readVarInt();
            if(size<1 || size>4)throw new IllegalArgumentException("room deck packet count");
            List<Integer> banks=new ArrayList<>();for(int j=0;j<size;j++)banks.add(b.readVarInt());seats.add(new Seat(pilot,unit,team,ready,entity,banks,b.readVarInt(),b.readInt(),b.readInt(),b.readInt(),b.readVarInt()));
        }
        List<Offer> offers=new ArrayList<>();n=count(b);for(int i=0;i<n;i++)offers.add(new Offer(b.readUUID(),b.readLong(),b.readVarInt(),b.readVarInt(),b.readVarInt()));
        return new RoomSnapshotPayload(request,status,room,revision,host,mode,duration,phase,winner,s1,s2,seats,offers,roomType,difficulty);
    });
    @Override public Type<? extends CustomPacketPayload> type() {return TYPE;}
}
