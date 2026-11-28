package dev.capsulearena.battle;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.*;
public final class SourceGridNetwork {
    private SourceGridNetwork(){}
    public static int handle(ServerPlayer player,GridSelectPayload payload) {
        if(!(player.getVehicle() instanceof UnitEntity entity) || entity.getControllingPassenger()!=player)return -1;
        var match=entity.sourceGridController();if(match==null)return -1;
        int reject=entity.getUUID().equals(payload.entity())?match.requestPilotSelection(player,payload.authority(),payload.revision(),
                payload.sequence(),payload.expectedActive(),payload.target()):-1;
        var view=match.viewFor(player.getUUID());if(view!=null)PacketDistributor.sendToPlayer(player,new GridSnapshotPayload(payload.request(),reject,view));
        return reject;
    }
}
