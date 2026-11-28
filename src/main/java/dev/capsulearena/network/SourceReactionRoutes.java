package dev.capsulearena.network;

import java.util.*;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.*;
import net.neoforged.neoforge.common.extensions.ICommonPacketListener;
import dev.capsulearena.combat.SourceReactionWorldRoute;

/** Connection-scoped host routing. No client classes, world lookups, event
 * dispatch, or strong value-to-key references in this common network boundary. */
public final class SourceReactionRoutes {
    private SourceReactionRoutes(){}
    private static final Map<Connection,State> STATES=new WeakHashMap<>();
    private static final class State {
        final SourceReactionWorldRoute route=new SourceReactionWorldRoute();
        long epoch;
        boolean epochExhausted;
    }
    private static synchronized State state(Connection connection){return STATES.computeIfAbsent(Objects.requireNonNull(connection),ignored->new State());}
    public static SourceReactionWorldRoute route(Connection connection){return state(connection).route;}
    /** Allocated at actual baseline send on the server main thread. Global
     * monotonicity on this connection also fences removed-actor baselines. */
    public static long nextTrackingEpoch(Connection connection){
        var state=state(connection);synchronized(state){
            if(state.epochExhausted)return 0;
            try{return state.epoch=Math.incrementExact(state.epoch);}catch(ArithmeticException overflow){state.epochExhausted=true;return 0;}
        }
    }
    public static void outbound(Connection connection,Packet<?> packet){
        if(packet instanceof ClientboundBundlePacket bundle){for(var child:bundle.subPackets())outboundNested(connection,child,1);}
        else if(worldPacket(packet))countOutbound(connection);
    }
    private static void outboundNested(Connection connection,Packet<?> packet,int depth){
        if(depth>64){route(connection).outboundWorldPacket(false);return;}
        if(packet instanceof ClientboundBundlePacket bundle){for(var child:bundle.subPackets())outboundNested(connection,child,depth+1);}
        else if(worldPacket(packet))countOutbound(connection);
    }
    private static void countOutbound(Connection connection){
        var listener=connection.getPacketListener();
        boolean qualified=connection.getSending()==PacketFlow.CLIENTBOUND&&connection.isConnected()
                &&listener instanceof ICommonPacketListener common&&common.getConnection()==connection
                &&common.getMainThreadEventLoop().isSameThread();
        route(connection).outboundWorldPacket(qualified);
    }
    private static boolean worldPacket(Packet<?> packet){return packet instanceof ClientboundLoginPacket||packet instanceof ClientboundRespawnPacket;}
    /** Called after Connection's open/listener/shouldHandleMessage checks,
     * before dispatch. Every delivery gets a fresh concrete payload copy. */
    public static Packet<?> inbound(Connection connection,Packet<?> packet){
        if(connection.getReceiving()!=PacketFlow.CLIENTBOUND)return packet;
        return inbound(connection,packet,0);
    }
    private static Packet<?> inbound(Connection connection,Packet<?> packet,int depth){
        if(depth>64){route(connection).rejectInboundOrder();return packet;}
        if(packet instanceof ClientboundBundlePacket bundle){
            var children=new ArrayList<Packet<? super ClientGamePacketListener>>();boolean changed=false;
            for(var child:bundle.subPackets()){
                var delivered=inbound(connection,child,depth+1);changed|=delivered!=child;
                children.add(gamePacket(delivered));
            }
            return changed?new ClientboundBundlePacket(children):packet;
        }
        if(worldPacket(packet))route(connection).inboundWorldPacket();
        if(packet instanceof ClientboundCustomPayloadPacket custom&&custom.payload() instanceof ReactionModelPayload model)
            return new ClientboundCustomPayloadPacket(model.delivered(route(connection).capture()));
        return packet;
    }
    /** Bundle children already have this erasure in the actual protocol. */
    @SuppressWarnings("unchecked") private static Packet<? super ClientGamePacketListener> gamePacket(Packet<?> packet){return (Packet<? super ClientGamePacketListener>)packet;}
}
