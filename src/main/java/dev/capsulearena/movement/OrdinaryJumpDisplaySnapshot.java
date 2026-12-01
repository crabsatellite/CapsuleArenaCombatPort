package dev.capsulearena.movement;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;

/** Client-authoritative MC vehicle presentation. Never a Jump raw-state,
 * physics, gauge, hit or combat authority. Published only after real movement. */
public record OrdinaryJumpDisplaySnapshot(UUID driver,long pilotEpoch,long jumpEpoch,long sample,
        long capturedTick,String unit,int actionSequence,int movement,int phase,int direction,
        boolean noNewAnimation,long receivedTick) {
    private static final com.google.gson.Gson JSON=new com.google.gson.Gson();
    public OrdinaryJumpDisplaySnapshot{
        if(unit==null||unit.length()>32||pilotEpoch<0||jumpEpoch<0||sample<0||capturedTick<0||receivedTick<0
                ||driver!=null&&(pilotEpoch==0||jumpEpoch==0||sample==0||unit.isBlank()||actionSequence<0
                ||movement<0||movement>7||phase<1||phase>8||direction<0||direction>8
                ||noNewAnimation&&phase!=5))throw new IllegalArgumentException("invalid ordinary jump display");
    }
    private static final OrdinaryJumpDisplaySnapshot UNAVAILABLE =
            new OrdinaryJumpDisplaySnapshot(null, 0, 0, 0, 0, "", -1, 0, 1, 0, false, 0);

    public boolean available(){return driver!=null;}
    public static OrdinaryJumpDisplaySnapshot unavailable(){return UNAVAILABLE;}
    public OrdinaryJumpDisplaySnapshot received(long tick){return !available()?this:new OrdinaryJumpDisplaySnapshot(driver,pilotEpoch,jumpEpoch,sample,
            capturedTick,unit,actionSequence,movement,phase,direction,noNewAnimation,tick);}
    public String encode(){return available()?JSON.toJson(this):"";}
    public static OrdinaryJumpDisplaySnapshot decode(String encoded){
        if(encoded==null||encoded.isEmpty())return unavailable();
        if(encoded.length()>1024)throw new IllegalArgumentException("oversized ordinary display");
        var value=JSON.fromJson(encoded,OrdinaryJumpDisplaySnapshot.class);
        if(value==null)throw new IllegalArgumentException("missing ordinary display");return value;
    }
    public void write(RegistryFriendlyByteBuf out){
        out.writeBoolean(available());if(!available())return;
        out.writeUUID(driver);out.writeVarLong(pilotEpoch);out.writeVarLong(jumpEpoch);out.writeVarLong(sample);
        out.writeVarLong(capturedTick);out.writeUtf(unit,32);out.writeVarInt(actionSequence);
        out.writeVarInt(movement);out.writeVarInt(phase);out.writeVarInt(direction);out.writeBoolean(noNewAnimation);
    }
    public static OrdinaryJumpDisplaySnapshot read(RegistryFriendlyByteBuf in){
        if(!in.readBoolean())return unavailable();
        return new OrdinaryJumpDisplaySnapshot(in.readUUID(),in.readVarLong(),in.readVarLong(),in.readVarLong(),
                in.readVarLong(),in.readUtf(32),in.readVarInt(),in.readVarInt(),in.readVarInt(),in.readVarInt(),in.readBoolean(),0);
    }
}
