package dev.capsulearena.test;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.world.level.storage.LevelResource;
import dev.capsulearena.mixin.PlayerListTestAccessor;
/** Server-only packet-sink pilot fixture, NEVER a connected-client proof.
 * Uses the same production membership check; does not weaken room authority.
 * Refuses ordinary worlds and collisions with actual registered pilots. */
public final class ArenaRoomFixturePilots {
    private static void requireTestWorld(ServerPlayer p) {
        var server=p.getServer();
        if(server instanceof GameTestServer)return;
        if(!Boolean.getBoolean(ArenaRuntimeTests.ENABLED_PROP) || !Boolean.getBoolean("capsulearena.tests.unattended")
                || !server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString().equals(ArenaRuntimeTests.AUTO_WORLD_NAME))
            throw new IllegalStateException("room pilot fixtures are confined to isolated GameTest/unattended worlds");
    }
    public static void register(ServerPlayer p) {
        requireTestWorld(p);var players=((PlayerListTestAccessor)p.getServer().getPlayerList()).capsulearena$fixturePlayers();
        if(players.stream().anyMatch(old -> old.getUUID().equals(p.getUUID())))throw new IllegalStateException("fixture pilot collision");
        // A FakePlayer's listener cannot answer NeoForge's periodic hasChannel
        // query: it has no Netty channel. Use an explicitly unconnected packet
        // sink with no capabilities, not a fabricated modded network handshake.
        p.connection=new net.minecraft.server.network.ServerGamePacketListenerImpl(p.getServer(),
                new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),p,
                net.minecraft.server.network.CommonListenerCookie.createInitial(p.getGameProfile(),false)) {
            @Override public boolean hasChannel(net.minecraft.resources.ResourceLocation id) {return false;}
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {}
        };
        players.add(p);
    }
    public static void unregister(ServerPlayer p) {
        requireTestWorld(p);((PlayerListTestAccessor)p.getServer().getPlayerList()).capsulearena$fixturePlayers().remove(p);
    }
    private ArenaRoomFixturePilots() {}
}
