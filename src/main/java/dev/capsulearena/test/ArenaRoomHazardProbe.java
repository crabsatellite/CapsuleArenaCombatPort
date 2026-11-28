package dev.capsulearena.test;

import com.google.gson.JsonObject;
import dev.capsulearena.battle.SourceAiMatchController;
import dev.capsulearena.battle.SourceRoomService;
import dev.capsulearena.client.SourceUnitDestructionVfx;
import dev.capsulearena.client.audio.SourceUnitAudio;
import dev.capsulearena.combat.AttackFSM;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.MapHazardsDocument;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Public room smoke observes the actor's authoritative hazard defeat over normal entity sync. */
final class ArenaRoomHazardProbe {
    private final Map<BlockPos,BlockState> floor=new LinkedHashMap<>();
    private final boolean supportRecovery = Boolean.getBoolean("capsulearena.tests.roomCheckMapSupportRecovery");
    private final java.util.Set<BlockPos> platformCells = new java.util.LinkedHashSet<>();
    private long supportContactAt = -1;
    private boolean supportCollapsed;
    private UnitEntity supportObserver;
    private boolean observerWasInvulnerable;
    private float initialBotHealth;
    private Vec3 savedPosition,probePosition;
    private float savedYaw,savedPitch;
    private UUID actorIdentity;
    private int actorId,initialSequence,deathSequence;
    private int initialDeathAudio;
    private long initialEffectBirths;
    private UUID pilotIdentity;
    private int initialPilotSequence, initialPilotAudio;
    private long pilotEffectBaseline;
    private boolean pilotEffectSeen, pilotVerified;
    private final boolean cinematicPilot = Boolean.getBoolean("capsulearena.tests.roomCheckDeferredMapDefeat");
    private boolean pilotContactStaged, cinematicKeptAlive;
    private long verifiedRespawnAt = -1;
    private String mapDigest;
    private boolean observedDeath,verified;

    void prepare(ServerPlayer player) {
        var path=Path.of(System.getProperty("capsulearena.battleMapPacks"));
        try {
            var docs=FolderPack.load(path).hostData();
            var placement=MapHazardsDocument.decodePlacement(docs.values().stream()
                    .filter(d->d.profile().equals(MapHazardsDocument.PLACEMENT)).findFirst().orElseThrow());
            var source=MapHazardsDocument.decode(docs.get(placement.hazards()));
            require(source.zones().size()==1 && placement.dimension().value().equals(
                    player.serverLevel().dimension().location().toString()),"client death-volume fixture mismatch");
            var zone=source.zones().getFirst();
            double[] center=new double[3];
            for (int axis=0; axis<3; axis++)
                center[axis]=placement.origin().get(axis)
                        +(zone.min().get(axis)+zone.max().get(axis))/(2*placement.unitsPerBlock());
            probePosition=new Vec3(center[0],center[1],center[2]);
            mapDigest=FolderPack.sha256(Files.readAllBytes(path.resolve("pack.json")));
            if (supportRecovery) {
                var bindings=docs.values().stream()
                        .filter(d -> d.profile().equals(dev.combatcontent.protocol.MapSupportsDocument.PROFILE))
                        .map(dev.combatcontent.protocol.MapSupportsDocument::decode).findFirst().orElseThrow();
                require(bindings.dimension().value().equals(player.serverLevel().dimension().location().toString())
                        && bindings.supports().size()==1,"support probe binding identity");
                var origin=bindings.origin();
                for (var carrier : bindings.supports().getFirst().carriers()) {
                    var cell=carrier.cell();
                    require(carrier.block().value().equals("minecraft:stone"),"support probe collision material");
                    platformCells.add(new BlockPos(origin.x()+cell.x(),origin.y()+cell.y(),origin.z()+cell.z()));
                }
            }
        } catch (IOException failure) {
            throw new IllegalStateException("cannot load original death-volume fixture",failure);
        }
        savedPosition=player.position();
        savedYaw=player.getYRot();
        savedPitch=player.getXRot();
        var level=player.serverLevel();
        for (int x=-16; x<=100; x++) for (int z=-12; z<=12; z++) {
            var position=new BlockPos(x,63,z);
            var old=level.getBlockState(position);
            if (old.is(Blocks.STONE)) continue;
            require(level.getBlockEntity(position)==null,"fixture cannot replace a block entity");
            floor.put(position,old);
            level.setBlockAndUpdate(position,Blocks.STONE.defaultBlockState());
        }
        if (supportRecovery) {
            for (var cell : platformCells) placeProbeStone(level,cell);
            for (int x=-8;x<=28;x++) for(int z=14;z<=24;z++) placeProbeStone(level,new BlockPos(x,72,z));
        }
        player.connection.teleport(.5,64,.5,0,0);
    }

    private void placeProbeStone(net.minecraft.server.level.ServerLevel level,BlockPos cell) {
        require(level.getBlockEntity(cell)==null,"support probe cannot replace a block entity");
        floor.putIfAbsent(cell,level.getBlockState(cell));
        level.setBlockAndUpdate(cell,Blocks.STONE.defaultBlockState());
    }

    boolean captureClientPresentation(Minecraft mc) {
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof UnitEntity unit) || !unit.isAlive() || unit.isVehicle()
                    || unit.getSourceMatchTeamRaw() != 2) continue;
            var audio = SourceUnitAudio.snapshot(unit.getUUID());
            if (audio == null) return false;
            actorIdentity = unit.getUUID();
            initialDeathAudio = audio.sequence();
            initialEffectBirths = SourceUnitDestructionVfx.births();
            return true;
        }
        return false;
    }

    boolean stageBot(ServerPlayer player) {
        var match=(SourceAiMatchController)SourceRoomService.matchFor(player);
        var bot=match.practiceBots().getFirst();
        if (supportRecovery) {
            if (supportObserver == null) {
                // Let an already admitted attack finish before staging the platform.
                // The original Lua observes the mounted pilot as damage-protected.
                supportObserver=(UnitEntity)player.getVehicle();
                observerWasInvulnerable=supportObserver.isInvulnerable();
                supportObserver.setInvulnerable(true);
            }
            if (!movementAvailable(bot)) return false;
        }
        require(bot.hasSourceMapHazards() && bot.isAlive() && !bot.isSourceRespawning(),
                "public room did not bind the imported map hazard");
        actorId=bot.getId();
        require(bot.getUUID().equals(actorIdentity), "server hazard bot differs from observed client actor");
        initialSequence=bot.getSourceRespawnSequence();
        initialBotHealth=bot.getHealth();
        Vec3 destination=supportRecovery ? new Vec3(10.5,77.20,26.5) : probePosition;
        bot.teleportTo(destination.x,destination.y,destination.z);
        if (supportRecovery) bot.setNoGravity(false);
        bot.setDeltaMovement(0,supportRecovery?-.20:0,0);
        bot.getMovementFSM().zeroVelocity();
        return true;
    }

    boolean waitingToRemoveSupport() { return supportRecovery && !supportCollapsed; }

    boolean removeSupportWhenGrounded(ServerPlayer player) {
        var room=(SourceAiMatchController)SourceRoomService.matchFor(player);
        var bot=room.practiceBots().getFirst();
        require(bot.getUUID().equals(actorIdentity) && bot.isAlive(),"bound platform bot is missing");
        if (!movementAvailable(bot) || !bot.onGround()
                || bot.mainSupportingBlockPos.filter(platformCells::contains).isEmpty()) {
            supportContactAt=-1;
            return false;
        }
        long tick=player.serverLevel().getGameTime();
        if (supportContactAt<0) supportContactAt=tick;
        if (tick-supportContactAt<2) return false;
        for (var cell : platformCells) player.serverLevel().setBlockAndUpdate(cell,Blocks.AIR.defaultBlockState());
        supportCollapsed=true;
        dev.capsulearena.CapsuleArena.LOGGER.info("[Arena support fixture] removed bound platform after contact at {}",bot.position());
        return true;
    }

    private static boolean movementAvailable(UnitEntity bot) {
        var attack=bot.getAttackFSM().getCurrentState();
        return attack!=AttackState.LOCK_ON && attack!=AttackState.MELEE_TRACKING && attack!=AttackState.MELEE_ATTACK
                && !AttackFSM.isSpecialState(attack) && !bot.isSourceSelectionMoveStopped()
                && !bot.isSourceAttackMoveStopped() && !bot.isSourceReactionMovementLocked()
                && !bot.isSourceKnockdownAttackBlocked() && bot.getTransformAnimationAction().isBlank();
    }

    private void restoreObserverProtection() {
        if (supportObserver != null) {
            supportObserver.setInvulnerable(observerWasInvulnerable);
            supportObserver=null;
        }
    }

    boolean observe(Minecraft mc) {
        if (!(mc.level.getEntity(actorId) instanceof UnitEntity bot) || !actorIdentity.equals(bot.getUUID()))
            return false;
        if (supportRecovery) {
            require(bot.isAlive() && bot.getSourceRespawnSequence()==initialSequence,
                    "declared support collapsed without a successful escape");
            verified=supportCollapsed && bot.onGround() && Math.abs(bot.getY()-73)<.1 && bot.getZ()<24.8
                    && bot.getHealth()==initialBotHealth;
            return verified;
        }
        if (bot.isSourceRespawning() && bot.getHealth()<=0 && bot.getSourceRespawnSequence()>initialSequence) {
            observedDeath=true;
            deathSequence=bot.getSourceRespawnSequence();
        }
        verified=observedDeath && bot.getSourceRespawnSequence()==deathSequence && !bot.isSourceRespawning()
                && bot.getHealth()>0 && bot.position().distanceTo(probePosition)>15;
        if (verified) {
            var audio = SourceUnitAudio.snapshot(actorIdentity);
            require(audio != null && audio.sequence() == initialDeathAudio
                    && SourceUnitDestructionVfx.births() == initialEffectBirths,
                    "map defeat played ordinary destruction audio or spawned an explosion");
        }
        return verified;
    }

    boolean capturePilotPresentation(UnitEntity pilot) {
        var audio = SourceUnitAudio.snapshot(pilot.getUUID());
        if (audio == null) return false;
        pilotIdentity = pilot.getUUID();
        initialPilotSequence = pilot.getSourceRespawnSequence();
        initialPilotAudio = audio.sequence();
        pilotEffectBaseline = SourceUnitDestructionVfx.births();
        return true;
    }

    void stagePilot(ServerPlayer pilot) {
        restoreObserverProtection();
        var actor=pilotActor(pilot);
        if (!cinematicPilot) {
            placePilotInVolume(pilot);
            return;
        }
        var room=(SourceAiMatchController)SourceRoomService.matchFor(pilot);
        var bot=room.practiceBots().getFirst();
        bot.teleportTo(actor.getX(),actor.getY(),actor.getZ()+3);
        bot.setDeltaMovement(Vec3.ZERO);
        actor.setYRot(0);
        actor.setSourceSpForTest(30000);
        actor.getAttackFSM().tryAttack(3);
    }

    boolean waitingToStageCinematicHazard() { return cinematicPilot && !pilotContactStaged; }

    boolean pilotCinematicActive(UnitEntity pilot) {
        return pilot.getSpecialAttackPhase()==dev.capsulearena.combat.SpecialAttackPhase.CINEMATIC
                && pilot.getActiveSpecialAttackFamily()==dev.capsulearena.combat.SpecialAttackFamily.SPECIAL_MELEE;
    }

    private UnitEntity pilotActor(ServerPlayer pilot) {
        var unit=pilot.getVehicle();
        require(unit instanceof UnitEntity && unit.getUUID().equals(pilotIdentity),
                "server hazard pilot differs from observed client actor");
        return (UnitEntity)unit;
    }

    void placePilotInVolume(ServerPlayer pilot) {
        var unit=pilotActor(pilot);
        require(!cinematicPilot || pilotCinematicActive(unit), "cinematic ended before the hazard contact");
        unit.teleportTo(probePosition.x,probePosition.y,probePosition.z);
        unit.setDeltaMovement(Vec3.ZERO);
        pilot.connection.send(new ClientboundMoveVehiclePacket(unit));
        pilotContactStaged=true;
    }

    boolean observePilot(UnitEntity pilot) {
        require(pilotIdentity.equals(pilot.getUUID()), "map defeat changed the player's actor identity");
        long births = SourceUnitDestructionVfx.births() - pilotEffectBaseline;
        if (cinematicPilot && pilotContactStaged && pilot.isAlive() && pilotCinematicActive(pilot)
                && pilot.getServerSyncedMovementFsmState()==dev.capsulearena.movement.MovementState.DEATH && births==0) cinematicKeptAlive=true;
        if (births > 0 && !pilotEffectSeen) {
            var effect = dev.capsulearena.vfx.ArenaEffectManager.getInstance()
                    .getEffect(SourceUnitDestructionVfx.lastEffectId());
            var audio = SourceUnitAudio.snapshot(pilotIdentity);
            String expected=cinematicPilot ? "0004" : "0416";
            require(births == 1 && effect != null && effect.def.sourcePath.contains(expected)
                    && audio != null && audio.sequence() == initialPilotAudio + 1
                    && (!cinematicPilot || cinematicKeptAlive),
                    "map defeat did not receive the expected delayed or direct destruction presentation");
            pilotEffectSeen = true;
        }
        boolean respawned = pilotEffectSeen && pilot.isAlive() && !pilot.isSourceRespawning()
                && pilot.getSourceRespawnSequence() == initialPilotSequence + 1
                && pilot.position().distanceTo(probePosition) > 15;
        if (respawned && verifiedRespawnAt < 0) verifiedRespawnAt = pilot.level().getGameTime();
        if (!respawned) verifiedRespawnAt = -1;
        pilotVerified = respawned && pilot.level().getGameTime() - verifiedRespawnAt >= 5;
        return pilotVerified;
    }

    boolean verified() { return verified; }
    boolean pilotVerified() { return pilotVerified; }

    void restore(ServerPlayer player) {
        restoreObserverProtection();
        if (savedPosition!=null) player.connection.teleport(savedPosition.x,savedPosition.y,savedPosition.z,savedYaw,savedPitch);
        var level=player.serverLevel();
        floor.forEach(level::setBlockAndUpdate);
        require(floor.entrySet().stream().allMatch(e->level.getBlockState(e.getKey()).equals(e.getValue())),
                "hazard fixture floor restoration");
        floor.clear();
    }

    JsonObject evidence() {
        var record=new JsonObject();
        record.addProperty("verified",verified);
        record.addProperty("mapSha256",mapDigest);
        record.addProperty("actor",String.valueOf(actorIdentity));
        record.addProperty("clientSawDefeat",observedDeath);
        record.addProperty("deathSequence",deathSequence);
        record.addProperty("noNpcDestructionPresentation",!supportRecovery && verified);
        record.addProperty("supportRecoveryObserved",supportRecovery && verified);
        record.addProperty("supportRemovedAfterGroundContact",supportCollapsed);
        record.addProperty("playerAlternateEffect",!cinematicPilot && pilotEffectSeen);
        record.addProperty("playerDeferredCinematicSurvived",cinematicKeptAlive);
        record.addProperty("playerDeferredOrdinaryEffect",cinematicPilot && pilotEffectSeen);
        record.addProperty("playerRespawned",pilotVerified);
        return record;
    }

    private static void require(boolean check,String message) {
        if (!check) throw new IllegalStateException(message);
    }
}
