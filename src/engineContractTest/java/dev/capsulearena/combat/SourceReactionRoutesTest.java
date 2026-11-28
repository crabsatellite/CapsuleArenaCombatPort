package dev.capsulearena.combat;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import dev.capsulearena.network.SourceReactionRoutes;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Vanilla packet construction requires native bootstrap and is tested in
 * reaction_route_packet_walk_keeps_per_delivery_proofs, not this JVM lane. */
class SourceReactionRoutesTest {
    @Test void connectionEpochAllocationNeverUsesActorIdentity(){
        var a=new Connection(PacketFlow.SERVERBOUND);var b=new Connection(PacketFlow.SERVERBOUND);
        assertEquals(1,SourceReactionRoutes.nextTrackingEpoch(a));assertEquals(2,SourceReactionRoutes.nextTrackingEpoch(a));assertEquals(1,SourceReactionRoutes.nextTrackingEpoch(b));
        assertNotEquals(SourceReactionRoutes.route(a).localConnection(),SourceReactionRoutes.route(b).localConnection());
    }
}
