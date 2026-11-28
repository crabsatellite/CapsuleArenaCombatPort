package dev.capsulearena.battle;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.combat.SourceModelActionCatalog;
import dev.capsulearena.hud.SourceUnitCatalog;
import dev.capsulearena.network.*;
import java.util.*;

/** Public MC creative practice-room adapter. Authenticated team raw1/3/6/7/9 kernels,
 * current-world pilot positions, explicit 180s adapter duration, unmodified banks.
 * Raw11 additionally opts into explicit mirrored MC practice bots, NOT native
 * NPC AI/difficulty. No original map/room protocol/inventory/reward claim. */
public final class SourceRoomService {
    private record ReturnPoint(Vec3 position,float yaw,float pitch) {}
    private static final class Room {
        final ServerLevel level; final Vec3 origin; final SourceRoomRoster roster;
        final Map<UUID,ServerPlayer> pilots=new LinkedHashMap<>();
        final Map<UUID,UnitEntity> suits=new LinkedHashMap<>();
        final Map<UUID,ReturnPoint> returns=new LinkedHashMap<>();
        SourceBattleMatchController match;
        Room(ServerPlayer host,int mode,int unit,int team) {
            level=host.serverLevel(); origin=host.position();
            roster=new SourceRoomRoster(UUID.randomUUID(),host.getUUID(),mode,180,unit,team);pilots.put(host.getUUID(),host);
        }
    }
    private static final Map<MinecraftServer,Map<UUID,Room>> ROOMS=new IdentityHashMap<>();
    private static final Map<MinecraftServer,Map<UUID,Integer>> LAST_MUTATION=new IdentityHashMap<>();
    private SourceRoomService() {}
    private static Map<UUID,Room> rooms(MinecraftServer server) {return ROOMS.getOrDefault(server,Map.of());}
    private static Room member(ServerPlayer player) {
        return rooms(player.getServer()).values().stream().filter(r -> r.pilots.get(player.getUUID())==player).findFirst().orElse(null);
    }
    public static boolean isMember(ServerPlayer player) {return member(player)!=null;}
    private static int defaultUnit(ServerPlayer player) {
        if(player.getVehicle() instanceof UnitEntity g)try {
            int id=Integer.parseInt(g.getUnitId());if(validUnit(id,1))return id;
        }catch(NumberFormatException ignored) {}
        return SourceUnitCatalog.bundled().entries().stream().filter(e -> e.catalogEnabled() && validUnit(e.unitId(),1)).findFirst().orElseThrow().unitId();
    }
    private static boolean validUnit(int id,int mode) {
        var entry=SourceUnitCatalog.bundled().entry(id);
        return entry!=null && entry.catalogEnabled() && !SourceRoomUnitBanks.forms(id,mode).isEmpty();
    }
    private static boolean available(ServerPlayer player,Room room) {
        return player.isCreative() && player.isAlive() && !player.isSpectator()
                && (room==null || player.serverLevel()==room.level && player.position().distanceToSqr(room.origin)<=128*128)
                && (player.getVehicle()==null || player.getVehicle() instanceof UnitEntity g && CreativeHangarService.owns(player,g));
    }
    public static RoomSnapshotPayload handle(ServerPlayer player,RoomActionPayload p) {
        Room own=member(player),target=rooms(player.getServer()).get(p.room()); int status=0;
        if(p.action()==RoomActionPayload.Action.OPEN) {
            if (own!=null && available(player,own)) preloadSeat(own,player.getUUID());
            return snapshot(player,own,p.request(),0);
        }
        // LEAVE is always available to a member, even after a game-mode change.
        if(p.action()==RoomActionPayload.Action.LEAVE) {
            if(own==null || own!=target || own.roster.revision()!=p.revision())return snapshot(player,own,p.request(),2);
            leave(player);return snapshot(player,null,p.request(),7);
        }
        if(!player.isCreative() || !player.isAlive() || player.isSpectator())return snapshot(player,own,p.request(),1);
        var limits=LAST_MUTATION.computeIfAbsent(player.getServer(),ignored -> new HashMap<>());
        int last=limits.getOrDefault(player.getUUID(),Integer.MIN_VALUE);
        if(last!=Integer.MIN_VALUE && player.tickCount-last<2)return snapshot(player,own,p.request(),8);
        limits.put(player.getUUID(),player.tickCount);
        switch(p.action()) {
            case CREATE -> {
                if(own!=null || !p.room().equals(RoomActionPayload.NONE) || p.revision()!=0)status=2;
                else if(!SourceRoomRoster.supportedModes().contains(p.value()) || (p.team()==0 ? p.value()!=1 : p.team()<1 || p.team()>2)
                        || p.value()==11 && p.team()!=1)status=3;
                else if(!available(player,null))status=4;
                else {
                    int unit=defaultUnit(player);
                    if(!validUnit(unit,p.value()))status=3;
                    else {CreativeHangarService.release(player.getUUID());own=new Room(player,p.value(),unit,p.team());
                        ROOMS.computeIfAbsent(player.getServer(),ignored -> new LinkedHashMap<>()).put(own.roster.id(),own);}
                }
            }
            case JOIN -> {
                if(own!=null || target==null || (target.roster.personal()?p.team()!=0:p.team()<1 || p.team()>2)
                        || target.roster.mode()==11 && p.team()!=1)status=2;
                else if(!available(player,target))status=4;
                else {
                    int unit=defaultUnit(player);
                    if(!validUnit(unit,target.roster.mode()))status=3;
                    else if(!target.roster.join(player.getUUID(),unit,p.team(),p.revision()))status=2;
                    else {CreativeHangarService.release(player.getUUID());target.pilots.put(player.getUUID(),player);own=target;}
                }
            }
            default -> {
                if(own==null || target!=own || p.revision()!=own.roster.revision())status=2;
                else switch(p.action()) {
                    case SELECT -> {if(!validUnit(p.value(),own.roster.mode()))status=3;
                        else if(!own.roster.select(player.getUUID(),p.value(),p.revision()))status=2;}
                    case SELECT_BANK -> {if(!validUnit(p.value(),own.roster.mode()))status=3;
                        else if(!own.roster.selectBank(player.getUUID(),p.team(),p.value(),p.revision()))status=2;}
                    case SELECT_SHIP -> {if(SourceTagShipData.profile(p.value())==null)status=3;
                        else if(!own.roster.selectShip(player.getUUID(),p.value(),p.revision()))status=2;}
                    case REMOVE_LAST_BANK -> {if(!own.roster.removeLastBank(player.getUUID(),p.revision()))status=2;}
                    case TEAM -> {if(!own.roster.team(player.getUUID(),p.team(),p.revision()))status=2;}
                    case READY -> {if((p.value()!=0 && p.value()!=1) || !own.roster.ready(player.getUUID(),p.value()==1,p.revision()))status=2;}
                    case AI_DIFFICULTY -> {
                        if (!own.roster.selectAiDifficulty(player.getUUID(), p.value(), p.revision())) status=2;
                    }
                    case START -> {
                        if(!own.roster.beginStart(player.getUUID(),p.revision()))status=5;
                        else if(!start(own))status=6;
                    }
                    case REPLAY -> {
                        if(!own.roster.replay(player.getUUID(),p.revision()))status=2;
                        else resetMatch(own);
                    }
                    default -> status=2;
                }
            }
        }
        if(status==0 && own!=null) {
            switch(p.action()) {
                case CREATE, JOIN, SELECT, SELECT_BANK, REPLAY -> preloadSeat(own,player.getUUID());
                default -> {}
            }
            broadcast(own,RoomActionPayload.NONE,0);
        }
        return snapshot(player,own,p.request(),status);
    }

    private static void preloadSeat(Room room, UUID pilot) {
        var seat=room.roster.seat(pilot);
        if (seat!=null && room.roster.phase()==SourceRoomRoster.Phase.LOBBY) {
            for (int unit : seat.banks()) SourceModelActionCatalog.preloadUnit(Integer.toString(unit));
        }
    }
    /** Transaction: validate EVERY seat first; mount all, then activate combat.
     * Any failure destroys only this round's candidates and restores pilot positions. */
    private static boolean start(Room room) {
        try {
            for(var seat:room.roster.seats()) {
                var p=room.pilots.get(seat.pilot());
                if(p==null || !available(p,room) || p.getVehicle()!=null
                        || seat.banks().stream().anyMatch(id->!validUnit(id,room.roster.mode()))
                        || SourceRoomRoster.deckMode(room.roster.mode()) && SourceTagShipData.profile(seat.shipId())==null)throw new IllegalStateException("room seat unavailable");
                room.returns.put(seat.pilot(),new ReturnPoint(p.position(),p.getYRot(),p.getXRot()));
            }
            int count=room.roster.seats().size(); // Occupied count, not 12-slot capacity.
            room.match=switch(room.roster.mode()) {
                case 1 -> room.roster.personal()?new SourcePersonalMatchController(room.level,room.roster.duration(),count)
                        :new SourceTimeMatchController(room.level,1,room.roster.duration(),count);
                case 3 -> new SourceDeathMatchController(room.level,3,room.roster.duration(),count);
                case 6 -> new SourceGridMatchController(room.level,room.roster.duration(),count);
                case 7 -> new SourceTagMatchController(room.level,room.roster.duration(),count);
                // This is an explicit MC per-round stream, not the original
                // server's seed or cross-system rand interleaving.
                case 9 -> new SourceLeaderMatchController(room.level,room.roster.duration(),count,room.level.random.nextInt());
                case 11 -> new SourceAiMatchController(room.level,room.roster.duration(),count*2);
                default -> throw new IllegalStateException("unsupported public room mode");
            };
            var mapStarts = SourceMapStartPlacement.configured(room.level);
            if (mapStarts != null) room.match.bindMapStarts(mapStarts);
            var transports = SourceMapTransports.configured(room.level);
            if (transports != null) room.match.bindMapTransports(transports);
            var hazards = SourceMapHazards.configured(room.level);
            if (hazards != null) room.match.bindMapHazards(hazards);
            var supports = SourceMapSupports.configured(room.level);
            if (supports != null) room.match.bindMapSupports(supports);
            var space = SourceMapSpace.configured(room.level);
            if (space != null) room.match.bindMapSpace(space);
            for(var seat:room.roster.seats()) {
                var p=room.pilots.get(seat.pilot());var origin=room.returns.get(seat.pilot());
                UnitEntity unit;
                if(room.match instanceof SourceGridMatchController grid) {
                    unit=grid.spawnBanks(seat.pilot(),seat.team(),seat.banks().stream().map(id->new SourceGridMatchController.Sortie(Integer.toString(id),SourceRoomUnitBanks.forms(id,6))).toList(),0,origin.position,origin.yaw);
                    if(unit!=null && !grid.prepareSourceShipSelection(seat.pilot(),seat.shipId(),0,0))throw new IllegalStateException("Grid ship carrier denied");
                }else if(room.match instanceof SourceTagMatchController tag) {
                    unit=tag.spawnBanks(seat.pilot(),seat.team(),seat.banks().stream().map(id->new SourceTagMatchController.Sortie(Integer.toString(id),SourceRoomUnitBanks.forms(id,7))).toList(),0,0,origin.position,origin.yaw);
                    if(unit!=null && !tag.prepareSourceShipTagCarrier(seat.pilot(),seat.shipId(),new SourceTagSwitchRuntime.Modifiers(0,0,0,0)))throw new IllegalStateException("Tag ship carrier denied");
                }else unit=room.match.spawn(seat.pilot(),seat.team(),Integer.toString(seat.unitId()),
                        SourceRoomUnitBanks.forms(seat.unitId(),room.roster.mode()),origin.position,origin.yaw);
                if(unit==null)throw new IllegalStateException("round spawn denied");
                room.suits.put(seat.pilot(),unit);unit.setNoAi(true);
                if(!room.level.getWorldBorder().isWithinBounds(unit.getBoundingBox()) || !room.level.noCollision(unit,unit.getBoundingBox())
                        || !p.startRiding(unit,true))throw new IllegalStateException("round collision/mount denied");
            }
            if (room.match instanceof SourceAiMatchController ai) {
                int difficulty=room.roster.aiDifficulty();
                var policy=AiPolicyRegistry.select(difficulty);
                var script=AiPolicyRegistry.scriptFor(difficulty);
                if(script==null)ai.configureAi(policy);
                else {
                    var program=script.program();
                    for (var profile : program.actorProfiles()) {
                        if (SourceRoomUnitBanks.forms(profile.unitId(),11).isEmpty())
                            throw new IllegalStateException("Script AI unit bank unavailable: " + profile.unitId());
                    }
                    if (script.navigation()!=null) {
                        var placement=program.globals().getAsJsonObject("navigationPlacement");
                        if (placement==null || !placement.keySet().equals(Set.of("dimension","origin"))
                                || !placement.get("dimension").getAsString().equals(room.level.dimension().location().toString()))
                            throw new IllegalArgumentException("Navigation mesh requires a placement for this room dimension");
                        var origin=placement.getAsJsonArray("origin");
                        if (origin==null || origin.size()!=3)
                            throw new IllegalArgumentException("Navigation mesh requires a world origin");
                        for (var axis : origin) {
                            if (!axis.isJsonPrimitive() || !axis.getAsJsonPrimitive().isNumber())
                                throw new IllegalArgumentException("Navigation origin coordinates must be numbers");
                        }
                        ai.configureScriptNavigation(script.navigation(),
                                new Vec3(origin.get(0).getAsDouble(),origin.get(1).getAsDouble(),origin.get(2).getAsDouble()));
                    }
                    ai.configureScriptAi(program,difficulty,policy.attackIntervalMs());
                }
            }
            if(room.match instanceof SourceAiMatchController ai)for(var seat:room.roster.seats()) {
                var human=room.suits.get(seat.pilot());Vec3 anchor=null;
                // Explicit current-world practice layout, not native map/spawn.
                // Resolve a safe candidate BEFORE joining the kernel; no leaked
                // occupied seat if a candidate fails collision validation.
                double separation=Math.max(12,human.getBbWidth()*4);
                for(double[] direction:new double[][]{{1,0},{-1,0},{0,1},{0,-1},{1,1},{-1,-1},{1,-1},{-1,1}}) {
                    Vec3 candidate=human.position().add(direction[0]*separation,0,direction[1]*separation);
                    var box=human.getBoundingBox().move(candidate.subtract(human.position()));
                    if(room.level.getWorldBorder().isWithinBounds(box) && room.level.noCollision(null,box)
                            && !room.level.noCollision(null,box.move(0,-.1,0))) {anchor=candidate;break;}
                }
                if(anchor==null)throw new IllegalStateException("no grounded collision-free practice bot anchor");
                int botUnitId = ai.selectPracticeBotUnit(seat.unitId(), room.level.random);
                var bot=ai.spawnPracticeBot(UUID.randomUUID(),2,Integer.toString(botUnitId),
                        SourceRoomUnitBanks.forms(botUnitId,11),anchor,0);
                if(bot==null)throw new IllegalStateException("practice bot spawn denied");
            }
            if(!room.match.start() || !room.roster.started(room.match.session().authorityId()))throw new IllegalStateException("round activation denied");
            return true;
        } catch(RuntimeException | LinkageError failure) {
            dev.capsulearena.CapsuleArena.LOGGER.warn("[Arena room] start rollback",failure);
            resetMatch(room);room.roster.abortStart();return false;
        }
    }
    private static void resetMatch(Room room) {
        if(room.match!=null)room.match.close();room.match=null;room.suits.clear();
        for(var entry:room.returns.entrySet()) {
            var p=room.pilots.get(entry.getKey());var point=entry.getValue();
            if(p!=null && p.serverLevel()==room.level && p.getVehicle()==null && p.isAlive())
                p.teleportTo(room.level,point.position.x,point.position.y,point.position.z,Set.of(),point.yaw,point.pitch);
        }
        room.returns.clear();
    }
    private static void broadcast(Room room,UUID request,int status) {
        for(var p:List.copyOf(room.pilots.values()))PacketDistributor.sendToPlayer(p,snapshot(p,room,request,status));
    }
    private static RoomSnapshotPayload snapshot(ServerPlayer viewer,Room room,UUID request,int status) {
        if(room==null) {
            var offers=rooms(viewer.getServer()).values().stream().filter(r -> r.roster.phase()==SourceRoomRoster.Phase.LOBBY
                    && r.level==viewer.serverLevel() && r.origin.distanceToSqr(viewer.position())<=128*128 && r.roster.seats().size()<(r.roster.mode()==11?6:12))
                    .limit(12).map(r -> new RoomSnapshotPayload.Offer(r.roster.id(),r.roster.revision(),r.roster.mode(),r.roster.seats().size(),r.roster.roomType())).toList();
            return new RoomSnapshotPayload(request,status,RoomActionPayload.NONE,0,RoomActionPayload.NONE,0,180,0,0,0,0,List.of(),offers);
        }
        int winner=0,s1=0,s2=0;
        if(room.match!=null) {
            var session=room.match.session();
            if(session instanceof SourceTeamStarMatchSession time) {s1=time.teamStars(1);s2=time.teamStars(2);if(time.result()!=null)winner=time.result().winningTeamRaw();}
            if(session instanceof SourceDeathMatchSession death && death.result()!=null) {
                winner=death.result().winningTeamRaw();s1=death.result().team1Stars();s2=death.result().team2Stars();
            }
            if(session instanceof SourceLeaderMatchSession leader) {
                s1=leader.teamStars(1);s2=leader.teamStars(2);if(leader.result()!=null)winner=leader.result().winningTeamRaw();
            }
            if(session instanceof SourceGridMatchSession grid) {s1=grid.teamRemainingStock(1);s2=grid.teamRemainingStock(2);if(grid.result()!=null)winner=grid.result().winningTeamRaw();}
            if(session instanceof SourceTagMatchSession tag) {s1=tag.teamRemainingStars(1);s2=tag.teamRemainingStars(2);if(tag.result()!=null)winner=tag.result().winningTeamRaw();}
        }
        var standings=room.match!=null && room.match.session() instanceof SourcePersonalMatchSession personal
                ?personal.standings():List.<SourcePersonalRankRuntime.Placement>of();
        var seats=room.roster.seats().stream().map(s -> {
            var placement=standings.stream().filter(v->v.pilot().equals(s.pilot())).findFirst().orElse(null);
            var score=placement==null?new SourcePersonalRankRuntime.Score(0,0,0):placement.score();
            return new RoomSnapshotPayload.Seat(s.pilot(),s.unitId(),s.team(),s.ready(),
                room.suits.containsKey(s.pilot())?room.suits.get(s.pilot()).getId():-1,s.banks(),s.shipId(),
                score.starsRaw(),score.killsRaw(),score.deathsRaw(),placement==null?0:placement.rank());
        }).toList();
        return new RoomSnapshotPayload(request,status,room.roster.id(),room.roster.revision(),room.roster.host(),room.roster.mode(),room.roster.duration(),
                room.roster.phase().ordinal(),winner,s1,s2,seats,List.of(),room.roster.roomType(),room.roster.aiDifficulty());
    }
    public static void leave(ServerPlayer player) {
        var room=member(player);if(room==null)return;
        room.roster.leave(player.getUUID(),room.roster.revision());
        // Restore departing pilot too, before removing membership from the transaction.
        if(room.roster.phase()==SourceRoomRoster.Phase.CLOSED) {close(room);return;}
        room.pilots.remove(player.getUUID());broadcast(room,RoomActionPayload.NONE,0);
    }
    private static void close(Room room) {
        room.roster.close();resetMatch(room);broadcast(room,RoomActionPayload.NONE,7);
        var all=ROOMS.get(room.level.getServer());if(all!=null){all.remove(room.roster.id());if(all.isEmpty())ROOMS.remove(room.level.getServer());}
        room.pilots.clear();
    }
    public static void onLevelTick(LevelTickEvent.Post event) {
        if(!(event.getLevel() instanceof ServerLevel level))return;
        for(var room:List.copyOf(rooms(level.getServer()).values()))if(room.level==level) {
            boolean invalid=room.pilots.values().stream().anyMatch(p -> p.serverLevel()!=level || !p.isCreative() || !p.isAlive()
                    || room.match!=null && room.suits.get(p.getUUID())!=p.getVehicle()
                    || !level.getServer().getPlayerList().getPlayers().contains(p));
            if(invalid){close(room);continue;}
            if(room.match!=null) {
                var phase=room.match.session().phase();
                if(phase==SourceBattleSession.Phase.CLOSED){close(room);continue;}
                if(phase==SourceBattleSession.Phase.RESULTS && room.roster.results(room.match.session().authorityId()))broadcast(room,RoomActionPayload.NONE,9);
                if(level.getGameTime()%20==0)broadcast(room,RoomActionPayload.NONE,0);
            }
        }
    }
    public static void onLevelUnload(LevelEvent.Unload event) {
        if(event.getLevel() instanceof ServerLevel level)for(var room:List.copyOf(rooms(level.getServer()).values()))if(room.level==level)close(room);
    }
    public static SourceBattleMatchController matchFor(ServerPlayer player) {var r=member(player);return r==null?null:r.match;}
    public static void forget(ServerPlayer player) {
        leave(player);var limits=LAST_MUTATION.get(player.getServer());
        if(limits!=null){limits.remove(player.getUUID());if(limits.isEmpty())LAST_MUTATION.remove(player.getServer());}
    }
}
