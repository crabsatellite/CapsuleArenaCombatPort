package dev.capsulearena.network;

import java.util.*;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.*;
import dev.capsulearena.entity.UnitEntity;
import static dev.capsulearena.combat.SourceReactionModelJournal.*;
import static dev.capsulearena.combat.SourceReactionWireEnvelope.*;

/** Entity-owned live distributor. No static actor/player map or history. */
public final class SourceReactionServerPublisher {
    private static final class Recipient {
        final ServerPlayer player;
        Header header;
        boolean disabled,barrierSent;
        Recipient(ServerPlayer player){this.player=player;}
    }
    private final UnitEntity actor;
    private final Producer producer;
    private final Supplier<FinalState> current;
    private final SourceReactionPublicationCursor cursor;
    private final Map<UUID,Recipient> recipients=new HashMap<>();
    public SourceReactionServerPublisher(UnitEntity actor,Producer producer,Supplier<FinalState> current){
        this.actor=Objects.requireNonNull(actor);this.producer=Objects.requireNonNull(producer);this.current=Objects.requireNonNull(current);
        cursor=new SourceReactionPublicationCursor(actor.getUUID(),producer.streamId());
    }
    public long highWater(){return cursor.highWater();}
    public boolean faulted(){return cursor.faulted();}
    public void startTracking(ServerPlayer player){
        requireMain();var recipient=new Recipient(player);recipients.put(player.getUUID(),recipient);checkFailure();
        if(!producer.open()&&recipient.header==null)baseline(recipient);
    }
    public void stopTracking(ServerPlayer player){requireMain();var r=recipients.get(player.getUUID());if(r!=null&&r.player==player)recipients.remove(player.getUUID());}
    public void close(){requireMain();recipients.clear();}
    public void checkFailure(){
        requireMain();cursor.handoff(null,producer.firstUnpublishableFailure());
        if(cursor.faulted())for(var r:recipients.values()){
            refreshRoute(r);
            if(r.header==null&&!producer.open())baseline(r);else barrier(r);
        }
    }
    /** Accept the exact finish/abort result once; never poll producer.lastBatch. */
    public void handoff(Batch returned){
        requireMain();var result=cursor.handoff(returned,producer.firstUnpublishableFailure());
        for(var r:recipients.values()){
            if(r.disabled)continue;
            refreshRoute(r);
            if(r.header==null){if(!producer.open())baseline(r);continue;}
            if(result==SourceReactionPublicationCursor.Result.STREAM_FAULT)barrier(r);
            else if(result==SourceReactionPublicationCursor.Result.LIVE)send(r,new Live(r.header,returned));
        }
    }
    private void refreshRoute(Recipient r){
        long route=SourceReactionRoutes.route(r.player.connection.getConnection()).outboundRoute();
        if(r.header!=null&&r.header.worldRoute()!=route){r.header=null;r.barrierSent=false;}
    }
    private void baseline(Recipient r){
        if(r.disabled||producer.open()||!r.player.connection.getConnection().isConnected()||r.player.serverLevel()!=actor.level())return;
        cursor.handoff(null,producer.firstUnpublishableFailure());
        var connection=r.player.connection.getConnection();long route=SourceReactionRoutes.route(connection).outboundRoute();if(route<=0)return;
        try{
            var scalar=current.get();SourceReactionWireEnvelope.validateFinal(scalar);
            long epoch=SourceReactionRoutes.nextTrackingEpoch(connection);if(epoch<=0){r.disabled=true;return;}
            var header=new Header(route,actor.getId(),actor.getUUID(),producer.streamId(),epoch);
            if(send(r,cursor.baseline(header,scalar))){r.header=header;r.barrierSent=cursor.faulted();}
        }catch(RuntimeException rejected){disable(r,rejected);}
    }
    private void barrier(Recipient r){if(!r.disabled&&r.header!=null&&!r.barrierSent){if(send(r,cursor.barrier(r.header)))r.barrierSent=true;}}
    private boolean send(Recipient r,SourceReactionWireEnvelope envelope){
        try{PacketDistributor.sendToPlayer(r.player,new ReactionModelPayload(envelope));return true;}
        catch(RuntimeException rejected){disable(r,rejected);return false;}
    }
    private void disable(Recipient r,RuntimeException rejected){if(!r.disabled)CapsuleArena.LOGGER.warn("Reaction journal recipient disabled actor={} recipient={} reason={}",actor.getUUID(),r.player.getUUID(),rejected.toString());r.disabled=true;}
    private void requireMain(){if(actor.level().isClientSide||actor.getServer()==null||!actor.getServer().isSameThread())throw new IllegalStateException("reaction publisher is server-main owned");}
}
