package dev.capsulearena.battle;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.*;

/** Resolve authority from the authenticated passenger, never packet pilot ids. */
public final class SourceTagNetwork {
    private SourceTagNetwork(){}
    public static boolean handle(ServerPlayer player, TagSelectPayload payload) {
        if(!(player.getVehicle() instanceof UnitEntity entity)
                || entity.getControllingPassenger()!=player)return false;
        var match=entity.sourceTagController();
        if(match==null)return false;
        boolean accepted=entity.getUUID().equals(payload.entity())
                && match.requestPilotTag(player,payload.authority(),payload.revision(),payload.expectedActive(),payload.target());
        var view=match.viewFor(player.getUUID());
        if(view!=null)PacketDistributor.sendToPlayer(player,new TagSnapshotPayload(payload.request(),accepted,view));
        return accepted;
    }
}
