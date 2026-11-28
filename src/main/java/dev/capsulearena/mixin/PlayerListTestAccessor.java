package dev.capsulearena.mixin;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import java.util.List;
/** Access only; mutation authority is gated inside ArenaRoomFixturePilots.
 * PlayerList.getPlayers() is intentionally an unmodifiable public view. */
@Mixin(PlayerList.class)
public interface PlayerListTestAccessor {
    @Accessor("players") List<ServerPlayer> capsulearena$fixturePlayers();
}
