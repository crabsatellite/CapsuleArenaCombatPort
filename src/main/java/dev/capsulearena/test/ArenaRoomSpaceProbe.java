package dev.capsulearena.test;

import com.google.gson.JsonObject;
import dev.capsulearena.battle.SourceAiMatchController;
import dev.capsulearena.battle.SourceRoomService;
import dev.capsulearena.entity.UnitEntity;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.MapSpaceDocument;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Observe an original placed space map through the public room and normal entity network. */
final class ArenaRoomSpaceProbe {
    private final boolean nativePursuit = Boolean.getBoolean("capsulearena.tests.roomCheckOriginalSpacePursuit");
    private final Map<BlockPos,BlockState> floor=new LinkedHashMap<>();
    private Vec3 savedPosition;
    private float savedYaw,savedPitch,initialHealth;
    private String mapDigest;
    private UUID actorIdentity;
    private int actorId,samples,observedFlags;
    private double lastX=24.5;
    private double startX=24.5, startDistance, sightDistance, attackDistance, supportY;
    private Vec3 lastAirSample;
    private boolean verified;

    void prepare(ServerPlayer player) {
        var path=Path.of(System.getProperty("capsulearena.battleMapPacks"));
        try {
            var docs=FolderPack.load(path).hostData();
            var placement=MapSpaceDocument.decodePlacement(docs.values().stream()
                    .filter(d->d.profile().equals(MapSpaceDocument.PLACEMENT)).findFirst().orElseThrow());
            var data=MapSpaceDocument.decode(docs.get(placement.space()));
            require(data.floorY()==-3231.75 && data.columns()==512 && data.rows()==512
                    && placement.dimension().value().equals(player.serverLevel().dimension().location().toString()),
                    "original space fixture input");
            mapDigest=FolderPack.sha256(Files.readAllBytes(path.resolve("pack.json")));
        } catch (IOException failure) {
            throw new IllegalStateException("cannot load original space fixture",failure);
        }
        savedPosition=player.position();
        savedYaw=player.getYRot();
        savedPitch=player.getXRot();
        var level=player.serverLevel();
        for (int x=-8;x<=28;x++) for (int z=-8;z<=8;z++) {
            var position=new BlockPos(x,63,z);
            var old=level.getBlockState(position);
            if (old.is(Blocks.STONE)) continue;
            require(level.getBlockEntity(position)==null,"space fixture cannot replace a block entity");
            floor.put(position,old);
            level.setBlockAndUpdate(position,Blocks.STONE.defaultBlockState());
        }
        player.connection.teleport(.5,64,.5,0,0);
    }

    void stageBot(ServerPlayer player) {
        var room=(SourceAiMatchController)SourceRoomService.matchFor(player);
        var bot=room.practiceBots().getFirst();
        var space=bot.sourceMapSpace();
        var start=new Vec3(24.5,73,.5);
        var opponent=(UnitEntity)player.getVehicle();
        if (nativePursuit) {
            sightDistance=dev.capsulearena.combat.SourceMeleeTrackingRuntime.acquisitionRangeBlocks(
                    bot.getUnitDefinition().getSourceSightRaw(),bot.getSourceSightRangeAdditionRaw());
            for (int slot=0;slot<3;slot++) {
                var weapon=bot.getAttackFSM().getWeaponSlot(slot);
                if (weapon!=null && weapon.isEnabled())
                    attackDistance=Math.max(attackDistance,bot.getSourceEffectiveWeaponRange(weapon));
            }
            require(sightDistance-attackDistance>3,"fixture requires a visible target beyond all ordinary weapons");
            supportY=opponent.getY();
            startDistance=(sightDistance+attackDistance)/2;
            double height=start.y-opponent.getY();
            start=opponent.position().add(Math.sqrt(startDistance*startDistance-height*height),height,0);
            startX=start.x;
            lastX=startX;
            require(bot.level().hasChunkAt(BlockPos.containing(start)), "the starting air corridor must be loaded");
        }
        require(space!=null && space.terrainFlags(start)==0x80000400 && room.usesScriptAi(),
                "public room did not bind original space and external AI");
        initialHealth=opponent.getHealth();
        actorId=bot.getId();
        actorIdentity=bot.getUUID();
        bot.teleportTo(start.x,start.y,start.z);
        bot.setDeltaMovement(Vec3.ZERO);
        bot.getMovementFSM().zeroVelocity();
    }

    boolean observe(Minecraft mc) {
        if (!(mc.level.getEntity(actorId) instanceof UnitEntity bot) || !actorIdentity.equals(bot.getUUID()))
            return false;
        boolean aboveSupport=bot.getY()>(nativePursuit ? supportY+1 : 70);
        boolean advanced=nativePursuit ? startX-bot.getX()>=1.5 : bot.getX()<11;
        var position=bot.position();
        boolean moved=nativePursuit
                ? advanced && (lastAirSample==null || position.subtract(lastAirSample).horizontalDistanceSqr()>=.0625)
                : position.x>7 && position.x<21 && position.x<lastX-.25;
        if (bot.sourceTerrainFlags()==0x80000400 && !bot.onGround() && aboveSupport && moved) {
            lastAirSample=position;
            lastX=Math.min(lastX,position.x);
            samples++;
            observedFlags=bot.sourceTerrainFlags();
        }
        verified=samples>=3 && advanced && aboveSupport && !bot.onGround();
        return verified;
    }

    boolean verified() { return verified; }
    float initialHealth() { return initialHealth; }

    void restore(ServerPlayer player) {
        if (savedPosition!=null)
            player.connection.teleport(savedPosition.x,savedPosition.y,savedPosition.z,savedYaw,savedPitch);
        var level=player.serverLevel();
        floor.forEach(level::setBlockAndUpdate);
        require(floor.entrySet().stream().allMatch(e->level.getBlockState(e.getKey()).equals(e.getValue())),
                "space fixture floor restoration");
        floor.clear();
    }

    JsonObject evidence() {
        var value=new JsonObject();
        value.addProperty("verified",verified);
        value.addProperty("mapSha256",mapDigest);
        value.addProperty("actor",String.valueOf(actorIdentity));
        value.addProperty("clientAirSamples",samples);
        value.addProperty("rawFlags",Integer.toUnsignedString(observedFlags,16));
        if (nativePursuit) {
            value.addProperty("startDistance",startDistance);
            value.addProperty("sightDistance",sightDistance);
            value.addProperty("maximumWeaponDistance",attackDistance);
            value.addProperty("observedProgress",startX-lastX);
            value.addProperty("pilotSupportY",supportY);
        }
        return value;
    }

    private static void require(boolean check,String message) {
        if (!check) throw new IllegalStateException(message);
    }
}
