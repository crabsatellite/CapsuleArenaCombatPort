package dev.capsulearena.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.capsulearena.battle.SourceAiMatchController;
import dev.capsulearena.battle.SourceRoomService;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.SourceMapFlight;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.MapTransportDocument;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Isolated client fixture observing the normal entity updates of an authored launch. */
final class ArenaRoomTransportProbe {
    private record Pose(long tick, Vec3 position, boolean grounded, SourceMapFlight.Status motion) {}
    private final Map<BlockPos, BlockState> terrain = new LinkedHashMap<>();
    private final JsonArray readback = new JsonArray();
    private CompletableFuture<Pose> sample;
    private Vec3 originalPlayerPosition;
    private Vec3 entry;
    private Vec3 start;
    private Vec3 takeoff;
    private Vec3 arrival;
    private int actorId;
    private UUID actorIdentity;
    private String program;
    private String programSha256;
    private String mapSha256;
    private float originalYaw, originalPitch;
    private float initialHealth;
    private long lastSampleTick;
    private int clientGapSamples;
    private double previousGapX = Double.POSITIVE_INFINITY;
    private boolean serverLanded;
    private boolean verified;

    void prepare(ServerPlayer player) {
        var level = player.serverLevel();
        var root = Path.of(System.getProperty("capsulearena.battleMapPacks"));
        try {
            var content = FolderPack.load(root);
            var member = content.hostData().values().stream()
                    .filter(d -> d.profile().equals(MapTransportDocument.PLACEMENT)).findFirst().orElseThrow();
            var placement = MapTransportDocument.decodePlacement(member);
            require(placement.dimension().value().equals(level.dimension().location().toString()), "transport fixture dimension");
            var map = MapTransportDocument.decode(content.hostData().get(placement.transports()));
            var pad = map.pads().getFirst();
            require(pad.direction().equals(List.of(-1f, 0f, 0f)) && placement.unitsPerBlock() == 40
                    && pad.speed() == 40 && pad.duration() == 35, "horizontal transport fixture");
            var o = placement.origin();
            entry = new Vec3(o.get(0) + pad.position().get(0) / 40.0, o.get(1) + pad.position().get(1) / 40.0,
                    o.get(2) + pad.position().get(2) / 40.0);
            mapSha256 = FolderPack.sha256(Files.readAllBytes(root.resolve("pack.json")));
        } catch (IOException failure) {
            throw new IllegalStateException("cannot load map transport fixture", failure);
        }
        originalPlayerPosition = player.position();
        originalYaw = player.getYRot();
        originalPitch = player.getXRot();
        var center = BlockPos.containing(entry);
        for (int x = -40; x <= 8; x++) for (int z = -4; z <= 4; z++) {
            boolean platform = x <= -22 || x >= -3;
            replace(player, center.offset(x, -1, z), platform ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
        var location = entry.add(-36, 0, 0);
        player.connection.teleport(location.x, location.y, location.z, -90, 0);
        start = entry.add(5, 0, 0);
    }

    private void replace(ServerPlayer player, BlockPos position, BlockState block) {
        var level = player.serverLevel();
        var previous = level.getBlockState(position);
        if (previous.equals(block)) return;
        require(level.getBlockEntity(position) == null, "fixture cannot replace a block entity");
        terrain.put(position, previous);
        level.setBlockAndUpdate(position, block);
    }

    void stageOpponent(ServerPlayer player) {
        var room = (SourceAiMatchController) SourceRoomService.matchFor(player);
        var bot = room.practiceBots().getFirst();
        var observed = room.observeAi(bot);
        require(room.usesScriptAi() && observed != null && !room.hasAiDecisionFault(bot), "external transport AI binding");
        program = observed.policy();
        programSha256 = observed.policySha256();
        actorId = bot.getId();
        actorIdentity = bot.getUUID();
        initialHealth = ((UnitEntity) player.getVehicle()).getHealth();
        require(bot.sourceMapFlightStatus() == SourceMapFlight.Status.IDLE, "staging preceded the first launch");
        bot.teleportTo(start.x, start.y, start.z);
        bot.getMovementFSM().zeroVelocity();
        bot.setDeltaMovement(Vec3.ZERO);
    }

    boolean observe(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (sample == null) {
            var playerId = mc.player.getUUID();
            var next = new CompletableFuture<Pose>();
            sample = next;
            server.execute(() -> {
                try {
                    var player = server.getPlayerList().getPlayer(playerId);
                    var room = (SourceAiMatchController) SourceRoomService.matchFor(player);
                    var bot = room.practiceBots().getFirst();
                    require(actorIdentity.equals(bot.getUUID()) && !room.hasAiDecisionFault(bot), "transport actor identity and script");
                    next.complete(new Pose(player.serverLevel().getGameTime(), bot.position(), bot.onGround(), bot.sourceMapFlightStatus()));
                } catch (RuntimeException failure) { next.completeExceptionally(failure); }
            });
            return false;
        }
        if (!sample.isDone()) return false;
        var pose = sample.join();
        sample = null;
        if (pose.tick() <= lastSampleTick) return false;
        lastSampleTick = pose.tick();
        require(pose.motion() != SourceMapFlight.Status.INTERRUPTED, "unexpected blocked flight");
        if (pose.motion() == SourceMapFlight.Status.ACTIVE && takeoff == null) {
            takeoff = pose.position();
            require(start.x - takeoff.x > 2, "ordinary approach before launching");
        }
        if (pose.motion() == SourceMapFlight.Status.COMPLETED && arrival == null) {
            require(takeoff != null && takeoff.x - pose.position().x > 20, "observed forced displacement through the gap");
            arrival = pose.position();
        }
        if (arrival != null && pose.grounded() && Math.abs(pose.position().y - entry.y) < .2) serverLanded = true;

        if (!(mc.level.getEntity(actorId) instanceof UnitEntity local) || !actorIdentity.equals(local.getUUID())) return false;
        var client = local.position();
        if (client.x < entry.x - 7 && client.x > entry.x - 22 && client.x < previousGapX - .15
                && Math.abs(client.y - entry.y) < .5 && Math.abs(client.z - entry.z) < 2) {
            previousGapX = client.x;
            clientGapSamples++;
        }
        var row = new JsonObject();
        row.addProperty("serverTick", pose.tick());
        row.addProperty("serverMotion", pose.motion().name());
        row.addProperty("serverGrounded", pose.grounded());
        row.add("server", coordinates(pose.position()));
        row.add("client", coordinates(client));
        readback.add(row);
        if (!serverLanded || pose.position().x > arrival.x - .8 || client.x > arrival.x - .5
                || pose.position().distanceTo(client) > 2 || Math.abs(client.y - entry.y) > .4) return false;
        require(clientGapSamples >= 2, "client must receive intermediate flight positions");
        verified = true;
        return true;
    }

    boolean verified() { return verified; }
    float initialHealth() { return initialHealth; }

    void restore(ServerPlayer player) {
        if (originalPlayerPosition != null)
            player.connection.teleport(originalPlayerPosition.x, originalPlayerPosition.y, originalPlayerPosition.z,
                    originalYaw, originalPitch);
        terrain.forEach((position, block) -> player.serverLevel().setBlockAndUpdate(position, block));
        require(terrain.entrySet().stream().allMatch(e -> player.serverLevel().getBlockState(e.getKey()).equals(e.getValue())),
                "transport terrain restoration");
        terrain.clear();
    }

    JsonObject evidence() {
        var result = new JsonObject();
        result.addProperty("verified", verified);
        result.addProperty("actor", String.valueOf(actorIdentity));
        result.addProperty("program", program);
        result.addProperty("programSha256", programSha256);
        result.addProperty("mapSha256", mapSha256);
        result.addProperty("clientGapSamples", clientGapSamples);
        result.addProperty("serverLanded", serverLanded);
        result.add("positions", readback);
        return result;
    }

    private static JsonArray coordinates(Vec3 value) {
        var result = new JsonArray();
        result.add(value.x);
        result.add(value.y);
        result.add(value.z);
        return result;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
