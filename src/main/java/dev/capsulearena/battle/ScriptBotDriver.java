package dev.capsulearena.battle;

import dev.capsulearena.combat.AttackFSM;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceSpSystem;
import dev.capsulearena.combat.SourceCrtRandomStreams;
import dev.capsulearena.combat.SourceUnitHurtState;
import dev.capsulearena.combat.SpecialAttackFamily;
import dev.capsulearena.combat.SourceRangedAimRuntime;
import dev.capsulearena.combat.WeaponSlot;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceMapFlight;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.NavigationMeshDocument;
import dev.combatcontent.protocol.ScriptAiProgram;
import dev.combatcontent.runtime.Lua50Runtime;
import dev.combatcontent.runtime.QuickSwingAiControl;
import dev.combatcontent.runtime.RetreatNavigation;
import dev.combatcontent.runtime.FiringPositionNavigation;
import dev.combatcontent.runtime.ScriptActorClock;
import dev.combatcontent.runtime.ScriptActorAttackProbe;
import dev.combatcontent.runtime.ScriptActorAttackCadence;
import dev.combatcontent.runtime.ScriptAiSession;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** One script VM per round. Its action requests go through the actor's ordinary input owners. */
final class ScriptBotDriver implements AutoCloseable {
    private static final double UNITS = ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    private static final float PLAYER_TARGET_LIMIT = 1_000_000;
    private static final Set<String> CALLBACKS = Set.of(
            "ai.observe", "ai.now", "ai.difficulty", "ai.authority", "ai.generation",
            "ai.requestweapon", "ai.requesttransform", "ai.aimtarget", "ai.releaseheldintent",
            "ai.cadence", "ai.chance", "ai.meleegate", "ai.profilelease", "ai.profilepreviousslot",
            "ai.route", "ai.routemotion", "ai.cancelroute", "ai.advancepoint", "ai.directintent",
            "ai.safestep", "ai.recoverymode", "ai.exploremap", "ai.enablenavigationjump", "ai.cover", "ai.native",
            "ai.fallescape",
            "ai.boundslot", "ai.log", "ai.fault", "actor.getid", "actor.changeweapon",
            "actor.setattacktarget", "actor.setattackonoff", "actor.movestop",
            "actor.setmovetype", "actor.setmovetargetpos_dir", "actor.setjumptime",
            "actor.getluastep", "actor.changestep", "actor.seteventtime", "actor.geteventtime",
            "actor.inittimecount", "actor.checktimecount", "actor.getattacktarget",
            "actor.checkbulletnum", "actor.getcurcombo", "actor.getpos", "scene.find", "scene.isalive",
            "scene.searchlockonlyplayer", ScriptAiProgram.SCENE_TARGET_SEARCH, "scene.ourteamtargetsearch",
            "actor.setmovetargetpos", "actor.getmovetargetpos", "actor.getunitlength",
            "actor.getattackendflg", "actor.setattackendflg", "actor.getrangedattacklength",
            "actor.getmeleeattacklength", "actor.checkinattacklength",
            "actor.checkhurt", "actor.initaccdamage", "actor.checkaccdamage",
            "actor.gethp", "actor.getmaxhp", "scene.arrivedhorizontal", "ai.randomvalue",
            "actor.rangedattacktest", "actor.meleeattacktest", "actor.unitenablehurt",
            "actor.setsuccessionattackflg", "actor.getcommanderid", "actor.setcommanderid",
            "actor.checkmove", "actor.clearactevent", "actor.initterrainrect", "actor.setterrainrectonoff",
            "actor.getnpcstate", "actor.setnpcstate", "actor.setboostgauge", "actor.gettargetareapos",
            "actor.quickdash", "actor.setrotation_y_angle", "actor.rotationstop", "actor.searchsafetyarea",
            "actor.setmovetargetposrandom", "actor.shakemoveonoff", "actor.perceiveenemy", "actor.setmoveshotpos",
            "actor.setusemapweapon", "actor.nowmapweaponuse");
    private static final Set<String> DOCUMENT_READS = Set.of("actor.getpos","actor.gethp","actor.getmaxhp");
    private static final class ActorState {
        int life, selectedTarget, commanderId, npcState, profileSlot = -1;
        int pendingStockWeapon=-1;
        int npcTurnBudget;
        long nextAttack, jumpUntil, accepted;
        int mode = 2;
        Vec3 destination;
        boolean previousJump, attack, suppressMelee, cancelTracking;
        boolean meleeAttackEnded = true;
        boolean mapWeaponUse;
        final QuickSwingAiControl quickSwing;
        final ScriptBotDefence defence;
        final BotNavigation navigation=new BotNavigation(true);
        final ScriptBotCover cover=new ScriptBotCover();
        final ScriptBotFallEscape fallEscape=new ScriptBotFallEscape();
        final ScriptActorClock scriptClock=new ScriptActorClock();
        final ScriptActorAttackProbe attackProbe=new ScriptActorAttackProbe();
        final ScriptActorAttackCadence attackCadence;
        SourceAiMatchController.ScriptTerrainBounds terrainBounds;
        boolean terrainBoundsEnabled;
        float yawRemaining, yawIncrement;
        int yawUpdates;
        int shakeMoveLatch, shakeMoveUpdates;
        Vec3 directGoal;
        int directRequested, directMode;
        Vec3 route;
        SourceMapTransports.Route transport;
        Vec3 transportProbeGoal;
        SourceMapTransports.Landing flightLanding;
        long transportProbeAt, landingObservedAt = Long.MIN_VALUE;
        int stockRouteFacing;
        Vec3 stockMoveTarget=Vec3.ZERO;
        boolean stockUpwardMove;
        boolean routeRanged, navigationJump, recovering;
        long recoveringAt;
        long quickSwings;
        long specialStarted,specialFinished;
        UnitEntity aimTarget;
        long aimAt;
        SourceAiMatchController.AiObservation observation;

        ActorState(UnitEntity actor,QuickSwingAiControl.Rules quickSwingRules,boolean defend,
                   ScriptAiProgram.AttackCadence cadence) {
            life = actor.getSourceRespawnSequence();
            quickSwing = quickSwingRules==null?null:new QuickSwingAiControl(quickSwingRules);
            defence = defend?new ScriptBotDefence():null;
            attackCadence=cadence==null?null:new ScriptActorAttackCadence(
                    cadence.successionPauseUpdates(),cadence.pulsePauseUpdates());
        }
    }
    private record YawOrder(float degrees,int updates) {}
    private static final class Decision {
        Integer target, selection, aim, mode, profile, commanderId, npcState, boostGauge;
        Integer directRequested, directMode;
        Long jumpUntil;
        Vec3 destination;
        Vec3 route;
        SourceMapTransports.Route transport;
        int stockRouteFacing;
        Vec3 stockMoveTarget;
        int quickDashDirection;
        YawOrder yawOrder;
        float immediateYaw;
        boolean stopYaw;
        SourceAiMatchController.ScriptTerrainBounds terrainBounds;
        Boolean terrainBoundsEnabled;
        Boolean recovering;
        boolean routeRanged, clearRoute, clearDirect, navigationJump;
        Boolean attack, succession, suppressMelee, cancelTracking;
        Boolean shakeMoveEnabled, mapWeaponUse;
        boolean stop, transform, releaseAttackDrive, clearActorEvents, stockWeaponSelection;
        Map<String,Object> observation;
    }
    private final ScriptAiSession session;
    private final SourceAiMatchController match;
    private final ScriptAiProgram program;
    private final String digest;
    private final int difficulty, mediumInterval;
    private final QuickSwingAiControl.Rules quickSwingRules;
    private final boolean defend;
    private final int repathMs;
    private final boolean aimAssist,projectileLead;
    private final double maxLeadSeconds;
    private final Map<UUID,ActorState> states = new HashMap<>();
    private final Map<String,ScriptAiProgram.ActorProfile> profilesByUnit = new HashMap<>();
    private final Map<UUID,ScriptAiProgram.ActorProfile> actorProfiles = new HashMap<>();
    private UnitEntity current;
    private ActorState state;
    private Decision decision;
    private Collection<UnitEntity> roster;
    private FiringPositionNavigation firingPositions;
    private long now;

    ScriptBotDriver(SourceAiMatchController match, ScriptAiProgram program, int difficulty, int mediumInterval) {
        this.match = match;
        this.program = program;
        this.difficulty = difficulty;
        this.mediumInterval = mediumInterval;
        var globals=program.globals();
        var config=globals.has("config")?globals.getAsJsonObject("config"):null;
        repathMs=config!=null && config.has("RepathMs")?Math.clamp(config.get("RepathMs").getAsInt(),50,5000):700;
        aimAssist=difficulty>=1 && config!=null && config.has("AimAssist") && config.get("AimAssist").getAsInt()==1;
        projectileLead=config!=null && config.has("ProjectileLead") && config.get("ProjectileLead").getAsInt()==1;
        maxLeadSeconds=config!=null && config.has("MaxLeadMs")?Math.clamp(config.get("MaxLeadMs").getAsInt(),0,5000)/1000.0:0;
        defend=difficulty>=1 && globals.has("shieldFacing") && globals.get("shieldFacing").getAsBoolean();
        if (difficulty==2 && globals.has("quickSwing")) {
            var rules=globals.getAsJsonObject("quickSwing");
            quickSwingRules = new QuickSwingAiControl.Rules(rules.get("chancePercent").getAsInt(),
                    rules.get("cueDegrees").getAsFloat(),rules.get("cueMs").getAsInt(),rules.get("timeoutMs").getAsInt());
        } else quickSwingRules=null;
        this.digest = FolderPack.sha256(program.document().encode());
        for (var profile : program.actorProfiles()) profilesByUnit.put(Integer.toString(profile.unitId()), profile);
        if (program.requiredHostCalls().contains(ScriptAiProgram.SCENE_TARGET_SEARCH)
                && program.actorProfiles().stream().anyMatch(profile -> profile.targetScanMode()!=2))
            throw new IllegalArgumentException("This AI room supports target scan mode 2");
        this.session = new ScriptAiSession(program, CALLBACKS, this::call);
    }

    boolean acceptsUnit(String unit) {
        return profilesByUnit.isEmpty() || profilesByUnit.containsKey(unit);
    }

    void bindProfile(UnitEntity actor, String unit) {
        var profile = profilesByUnit.get(unit);
        if (profile != null) actorProfiles.put(actor.getUUID(), profile);
    }

    int selectUnit(int requested, net.minecraft.util.RandomSource random) {
        var profiles = program.actorProfiles();
        if (profiles.isEmpty()) return requested;
        var pick = profiles.get(random.nextInt(profiles.size()));
        // Prefer an unused profile, with the bounded redraw used by the roster's source.
        for (int retry = 0; retry < 20 && actorProfiles.containsValue(pick); retry++) {
            pick = profiles.get(random.nextInt(profiles.size()));
        }
        return pick.unitId();
    }

    SourceAiMatchController.AiObservation observation(UnitEntity actor) {
        ActorState existing = states.get(actor.getUUID());
        return existing == null ? null : existing.observation;
    }

    PracticeBotPlanner.Plan plan(UnitEntity actor, Collection<UnitEntity> members) {
        ActorState existing = states.get(actor.getUUID());
        var profile=actorProfiles.get(actor.getUUID());
        if (existing == null || existing.life != actor.getSourceRespawnSequence()) {
            var next = new ActorState(actor,quickSwingRules,defend,profile==null?null:profile.attackCadence());
            if (existing != null) {
                session.release(identity(actor, existing));
                // The source's NPC-object flag survives its actor reset.
                next.mapWeaponUse=existing.mapWeaponUse;
            }
            states.put(actor.getUUID(), next);
            existing=next;
        }
        current = actor;
        state = existing;
        decision = new Decision();
        roster = members;
        now = actor.sourceAiClockMillis();
        try {
            if (reconcileTransport()) return PracticeBotPlanner.Plan.NEUTRAL;
            if (state.defence!=null) state.defence.observe(actor,members,match,now);
            var attributes = profile == null
                    ? Map.of("id", actor.getId(), "generation", state.life)
                    : Map.of("id", actor.getId(), "generation", state.life,
                            "profileId", profile.id().value(), "role", profile.role());
            session.update(identity(actor, existing), attributes);
            return commit();
        } catch (RuntimeException failure) {
            existing.destination = null;
            existing.route = null;
            existing.transport = null;
            existing.flightLanding = null;
            existing.directGoal = null;
            existing.navigation.clear();
            existing.attack = false;
            existing.pendingStockWeapon=-1;
            if (existing.attackCadence!=null) existing.attackCadence.release();
            existing.previousJump = false;
            existing.jumpUntil = 0;
            throw failure;
        } finally {
            current = null;
            state = null;
            decision = null;
            roster = null;
        }
    }

    private static String identity(UnitEntity actor, ActorState life) {
        return actor.getUUID() + ":" + life.life;
    }

    private Object call(String name, List<Object> args) {
        if (current == null && name.equals("ai.difficulty")) return difficulty;
        if (current == null) throw new IllegalStateException("AI cannot request " + name + " during initialization");
        return switch (name) {
            case "ai.observe" -> {
                if (decision.observation == null) decision.observation = observe();
                yield decision.observation;
            }
            case "ai.now" -> now;
            case "ai.generation" -> state.life;
            case "ai.authority" -> 1;
            case "ai.difficulty" -> difficulty;
            case "actor.getid" -> current.getId();
            case "actor.getcommanderid" -> decision.commanderId == null ? state.commanderId : decision.commanderId;
            case "actor.setcommanderid" -> { decision.commanderId = index(args, 1); yield null; }
            case "actor.getnpcstate" -> decision.npcState == null ? state.npcState : decision.npcState;
            case "actor.setnpcstate" -> { decision.npcState = index(args, 1); yield null; }
            case "actor.setboostgauge" -> { decision.boostGauge = index(args, 1); yield null; }
            case "actor.getluastep" -> state.scriptClock.step();
            case "actor.changestep" -> state.scriptClock.changeStep(index(args,1));
            case "actor.seteventtime" -> { state.scriptClock.resetEventTime();yield null; }
            case "actor.geteventtime" -> state.scriptClock.checkEventTime(index(args,1));
            case "actor.inittimecount" -> {
                state.scriptClock.initializeTimeCount(current.sourceAiClockUpdates());
                yield null;
            }
            case "actor.checktimecount" -> state.scriptClock.checkTimeCount((float)number(args,1),current.sourceAiClockUpdates());
            case "actor.getattacktarget" -> decision.target==null?state.selectedTarget:decision.target;
            case "actor.perceiveenemy" -> perceiveEnemy((float)number(args,1));
            case "actor.checkbulletnum" -> current.sourceAiHasMagazineRounds(args.size()>1?index(args,1):-1);
            case "actor.getcurcombo" -> current.getAttackFSM().getComboTracker().getCurrentCombo();
            case "actor.getunitlength" -> horizontalActorDistance(index(args, 1));
            case "actor.getrangedattacklength" -> actorProfiles.get(current.getUUID()).rangedAttackLength();
            case "actor.getmeleeattacklength" -> actorProfiles.get(current.getUUID()).meleeAttackLength();
            case "actor.checkinattacklength" -> withinProfileAttackLength(index(args, 1));
            case "actor.rangedattacktest" -> attackProbe(ScriptActorAttackProbe.Kind.RANGED,index(args,1));
            case "actor.meleeattacktest" -> attackProbe(ScriptActorAttackProbe.Kind.MELEE,index(args,1));
            case "actor.unitenablehurt" -> unitAllowsHit(sceneObject(index(args,1)));
            case "actor.checkhurt" -> current.consumeSourceAiHurt();
            case "actor.initaccdamage" -> { current.resetSourceAiAccumulatedDamage(); yield null; }
            case "actor.checkaccdamage" -> current.sourceAiAccumulatedDamageExceeds(index(args, 1));
            case "actor.getattackendflg" -> state.meleeAttackEnded;
            case "actor.setattackendflg" -> { state.meleeAttackEnded = flag(args, 1); yield null; }
            case "actor.getpos" -> point(scriptObject(args).position());
            case "actor.gethp" -> rawDamage(scriptObject(args).getHealth());
            case "actor.getmaxhp" -> rawDamage(scriptObject(args).getMaxHealth());
            case "actor.checkmove" -> decision.destination != null || decision.route != null
                    || (!decision.stop && state.destination != null)
                    || (!decision.clearRoute && state.route != null);
            case "actor.getmovetargetpos" -> point(decision.stockMoveTarget==null?state.stockMoveTarget:decision.stockMoveTarget);
            case "actor.gettargetareapos" -> point(targetArea(index(args,1),index(args,2),number(args,3)));
            case "actor.searchsafetyarea" -> point(safetyArea(index(args,1)));
            case "actor.setmovetargetpos" -> {
                int request=args.size()>2 && args.get(2)!=null?index(args,2):0;
                queueStockMove(point(args.get(1)),request);
                yield null;
            }
            case "actor.setmoveshotpos" -> {
                int request=args.size()>2 && args.get(2)!=null?index(args,2):0;
                queueStockMove(firingPosition(point(args.get(1))),request);
                yield true;
            }
            case "actor.setmovetargetposrandom" -> {
                int request=args.size()>1 && args.get(1)!=null?index(args,1):0;
                queueStockMove(randomNavigationDestination(),request);
                yield null;
            }
            case "scene.find" -> documentObject(index(args,0));
            case "scene.searchlockonlyplayer" -> searchPlayerTarget(index(args,0));
            case ScriptAiProgram.SCENE_TARGET_SEARCH -> searchSceneTarget(index(args,0));
            case "scene.ourteamtargetsearch" -> searchTeamTarget(args);
            case "scene.arrivedhorizontal" -> arrivedHorizontally(index(args,0),point(args.get(1)),(float)number(args,2));
            case "scene.isalive" -> {
                UnitEntity object=sceneObject(index(args,0));
                yield object!=null && !object.isRemoved() && object.isAlive() && !object.isSourceRespawning();
            }
            case "ai.requestweapon" -> select(index(args, 0),false);
            case "actor.changeweapon" -> select(index(args, 1),true);
            case "ai.requesttransform" -> {
                var definition = current.getUnitDefinition();
                decision.transform = canMove() && neutral(current.getAttackFSM())
                        && definition != null && definition.getTransformation() != null && current.isSourceTransformInputReady();
                yield bit(decision.transform);
            }
            case "ai.aimtarget" -> { decision.aim = index(args, 0); yield null; }
            case "actor.setattacktarget" -> {
                decision.target = index(args, 1);
                yield true;
            }
            case "actor.setattackonoff" -> { requestAttack(flag(args,1)); yield null; }
            case "actor.setusemapweapon" -> { decision.mapWeaponUse=flag(args,1); yield null; }
            case "actor.nowmapweaponuse" -> decision.mapWeaponUse==null?state.mapWeaponUse:decision.mapWeaponUse;
            case "actor.setsuccessionattackflg" -> { decision.succession=flag(args,1); yield null; }
            case "ai.releaseheldintent" -> { requestAttack(false); yield 1; }
            case "ai.cadence" -> null; // The native Medium interval overrides the requested script cadence.
            case "ai.meleegate" -> {
                decision.suppressMelee=flag(args,0);
                decision.cancelTracking=decision.suppressMelee && args.size()>1 && flag(args,1);
                yield null;
            }
            case "ai.chance" -> bit(current.getRandom().nextInt(100) < Math.clamp(index(args, 0), 0, 100));
            case "ai.randomvalue" -> scriptRandomValue(index(args,0));
            case "actor.movestop" -> { stop(); yield null; }
            case "actor.shakemoveonoff" -> { decision.shakeMoveEnabled=flag(args,1); yield null; }
            case "actor.quickdash" -> {
                var move=current.getMovementFSM();
                if (!move.isEffectiveState(MovementState.THRUST_START)
                        && !move.isEffectiveState(MovementState.THRUST_DASH)
                        && !move.isEffectiveState(MovementState.THRUST_END)) {
                    decision.quickDashDirection=flag(args,1)?4:3;
                }
                yield null;
            }
            case "actor.setrotation_y_angle" -> {
                float degrees=(float)number(args,1);
                int seconds=args.size()>2?index(args,2):0;
                if (!Float.isFinite(degrees) || seconds<0) throw new IllegalArgumentException("Invalid scripted turn");
                if (degrees!=0 && seconds==0) decision.immediateYaw+=degrees;
                if (degrees!=0 && seconds>0) {
                    decision.yawOrder=new YawOrder(degrees,Math.multiplyExact(seconds,60));
                    decision.stopYaw=false;
                }
                yield null;
            }
            case "actor.rotationstop" -> {
                decision.stopYaw=true;
                decision.yawOrder=null;
                yield null;
            }
            case "actor.clearactevent" -> {
                stop();
                decision.clearActorEvents = true;
                decision.navigationJump = false;
                decision.jumpUntil = 0L;
                decision.aim = 0;
                yield null;
            }
            case "actor.initterrainrect" -> {
                decision.terrainBounds = match.scriptTerrainBounds().expand(number(args,1)/UNITS);
                yield null;
            }
            case "actor.setterrainrectonoff" -> { decision.terrainBoundsEnabled = flag(args,1); yield null; }
            case "actor.setmovetargetpos_dir" -> {
                Vec3 direction = direction(index(args, 1));
                // This directional goal producer uses the forward branch outside its four cardinal cases.
                if (direction == null) direction = forward();
                double distance = number(args, 2);
                if (distance > 0 && distance <= 1_000_000) {
                    Vec3 point = current.position().add(direction.scale(distance / UNITS));
                    if (movementAvailable(true) && safe(point)) {
                        decision.destination = point;
                        decision.stockMoveTarget = point;
                        decision.stop = false;
                    }
                }
                yield null;
            }
            case "actor.setmovetype" -> { decision.mode = validMode(index(args, 1)); yield null; }
            case "ai.routemotion" -> { decision.mode=validMode(index(args,0)); yield 1; }
            case "ai.route" -> requestRoute(args);
            case "ai.cover" -> cover(args);
            case "ai.fallescape" -> {
                double reserve=Math.clamp(number(args,0),0,1);
                var intent=state.fallEscape.plan(current,match.mapSupportsFor(current),reserve,now,canMove(),
                        movementAvailable(true),state.navigationJump);
                if(intent.status()==2) {
                    cancelRoute(true);
                    decision.destination=intent.steering();
                    decision.mode=3;
                    decision.attack=false;
                }
                yield intent.status();
            }
            case "ai.native" -> {
                if(args.size()==1 && index(args,0)==1 && current.isSourceMatchCombatActive()
                        && current.getUnitDefinition()!=null && ordinaryMask()!=0) yield 123;
                throw new IllegalStateException("The requested stock controller has no admitted host entrypoint");
            }
            case "ai.cancelroute" -> {
                cancelRoute(!args.isEmpty() && flag(args,0));
                yield null;
            }
            case "ai.advancepoint" -> advancePoint(args);
            case "ai.safestep" -> safeStep(args);
            case "ai.directintent" -> directIntent(args);
            case "ai.enablenavigationjump" -> { decision.navigationJump=true; yield 1; }
            case "ai.exploremap" -> explore();
            case "ai.recoverymode" -> {
                decision.recovering=flag(args,0);
                if (decision.recovering && !state.recovering) cancelRoute(true);
                yield null;
            }
            case "actor.setjumptime" -> {
                decision.jumpUntil = now + Math.round(Math.clamp(number(args, 1),0,1.5) * 1000);
                yield null;
            }
            case "ai.profilelease" -> { decision.profile = Math.clamp(index(args,0),-1,2); yield null; }
            case "ai.profilepreviousslot" -> state.profileSlot;
            case "ai.boundslot" -> new Lua50Runtime.Results(List.of(current.getWeaponSlot(), ordinaryMask(),
                    bit(AttackFSM.isSpecialState(current.getAttackFSM().getCurrentState()))));
            case "ai.log" -> { dev.capsulearena.CapsuleArena.LOGGER.debug("Script AI {}: {}", program.id(), args.getFirst()); yield null; }
            case "ai.fault" -> throw new IllegalStateException("Script AI reported: " + args.getFirst());
            default -> throw new IllegalArgumentException("No AI action consumer for " + name);
        };
    }

    /** Document lookup handles have only the read methods explicitly admitted by the pack. */
    private Map<String,Object> documentObject(int id) {
        UnitEntity object=sceneObject(id);
        if(object==null || object.isRemoved())return null;
        var result=new LinkedHashMap<String,Object>();
        result.put("id",object.getId());
        result.put("documentIdentity",object.getUUID().toString());
        program.actorMethods().forEach((name,operation)->{
            if (DOCUMENT_READS.contains(operation))result.put(name,new Lua50Runtime.Function(operation));
        });
        return result;
    }

    private UnitEntity scriptObject(List<Object> arguments) {
        if(arguments.isEmpty() || !(arguments.getFirst() instanceof Map<?,?> handle))
            throw new IllegalArgumentException("Actor observation requires a scene object");
        if(!handle.containsKey("documentIdentity"))return current;
        Object id=handle.get("id");
        if(!(id instanceof Number number))throw new IllegalArgumentException("Invalid scene object ID");
        UnitEntity object=sceneObject(number.intValue());
        if(object==null || object.isRemoved() || !object.getUUID().toString().equals(handle.get("documentIdentity")))
            throw new IllegalArgumentException("Stale scene object");
        return object;
    }

    private UnitEntity sceneObject(int id){return id==current.getId()?current:find(id);}

    private boolean unitAllowsHit(UnitEntity target) {
        if (target==null || target==current || target.isRemoved()) return false;
        var status=target.getCurrentSourceUnitStatus();
        if (status==SourceUnitHurtState.SPECIAL_HURT) return target.getSourceSpecialHurtOwnerId()==current.getId();
        return status==SourceUnitHurtState.NORMAL && !match.areAllied(current,target);
    }

    private boolean searchPlayerTarget(int actorId) {
        if (actorId != current.getId()) return false;
        int selected = 0;
        float nearest = PLAYER_TARGET_LIMIT;
        for (var candidate : roster) {
            if (!(candidate.getControllingPassenger() instanceof ServerPlayer)
                    || match.ownsPracticeBot(candidate) || !candidate.isAlive() || candidate.isSourceRespawning()
                    || !match.acceptsCombatTarget(current,candidate) || !unitAllowsHit(candidate)) continue;
            float distance = sourceDistance(current.position(),candidate.position(),true);
            if (distance <= nearest) {
                selected = candidate.getId();
                nearest = distance;
            }
        }
        // Scene search records a candidate even behind cover. Lock and contact retain their ordinary admission.
        decision.target = selected;
        return selected != 0;
    }

    /** The normal AI room gives the pilot scan priority over the last eligible opposing NPC. */
    private boolean searchSceneTarget(int actorId) {
        if (actorId!=current.getId()) return false;
        int botTarget=0;
        int playerTarget=0;
        float nearest=PLAYER_TARGET_LIMIT;
        for (var target:roster) {
            if (!match.acceptsCombatTarget(current,target) || !target.isAlive()
                    || target.isSourceRespawning() || target.isRemoved()) continue;
            float distance=sourceDistance(current.position(),target.position(),true);
            if (match.ownsPracticeBot(target)) {
                if (distance<=10_000) botTarget=target.getId();
                continue;
            }
            if (current.getSourceMatchTeamRaw()==1 || !(target.getControllingPassenger() instanceof ServerPlayer)
                    || !unitAllowsHit(target) || hasTargetSearchExclusion(target)) continue;
            if (distance<nearest || distance==nearest && target.getId()>playerTarget) {
                nearest=distance;
                playerTarget=target.getId();
            }
        }
        decision.target=playerTarget==0?botTarget:playerTarget;
        return decision.target!=0;
    }

    /** Share an existing NPC target within the caller's attack length without publishing a lock. */
    private int searchTeamTarget(List<Object> args) {
        if (scriptObject(args)!=current || match.registeredPilotCount()<2) return 0;
        var profile=actorProfiles.get(current.getUUID());
        float nearest=profile==null?10_000:profile.rangedAttackLength();
        int selected=0;
        for (var ally:roster) {
            if (ally.isRemoved() || !match.ownsPracticeBot(ally) || !match.areAllied(current,ally)) continue;
            var allyState=states.get(ally.getUUID());
            if (allyState==null || allyState.life!=ally.getSourceRespawnSequence()) continue;
            int claim=ally==current && decision.target!=null?decision.target:allyState.selectedTarget;
            var target=find(claim);
            if (target==null || target.isRemoved() || !match.acceptsCombatTarget(current,target)) continue;
            float distance=sourceDistance(current.position(),target.position(),true);
            if (distance<nearest) {
                nearest=distance;
                selected=claim;
            }
        }
        return selected;
    }

    private static boolean hasTargetSearchExclusion(UnitEntity target) {
        return Boolean.TRUE.equals(target.getSourceGaugeFeature(19))
                || Boolean.TRUE.equals(target.getSourceGaugeFeature(21))
                || Boolean.TRUE.equals(target.getSourceGaugeFeature(35));
    }

    /** The stock radius query scans scene IDs and returns the first admitted opponent. */
    private int perceiveEnemy(float radius) {
        int first=0;
        for (var candidate:roster) {
            int id=candidate.getId();
            if (id<=0 || first!=0 && id>=first || candidate==current || candidate.isRemoved()
                    || !candidate.isAlive() || candidate.isSourceRespawning()
                    || !match.acceptsCombatTarget(current,candidate)) continue;
            if (hasTargetSearchExclusion(candidate) || candidate.isSourceCustomIdleStealthLatched()) continue;
            if (sourceDistance(current.position(),candidate.position(),true)<radius) first=id;
        }
        return first;
    }

    private boolean attackProbe(ScriptActorAttackProbe.Kind kind,int targetId) {
        var attack=current.getAttackFSM();
        boolean occupied=attack.isEffectiveSourceOrdinaryRange() || melee(attack.getCurrentState());
        return state.attackProbe.check(kind,targetId,(int)now,occupied,()->observeAttackScene(kind,targetId));
    }

    private ScriptActorAttackProbe.Observation observeAttackScene(ScriptActorAttackProbe.Kind kind,int targetId) {
        UnitEntity target=sceneObject(targetId);
        if (target==null || target.isRemoved()) return ScriptActorAttackProbe.Observation.TARGET_MISSING;
        if (stockUpwardMove() || current.getMovementFSM().getCurrentState()==MovementState.HURT)
            return ScriptActorAttackProbe.Observation.BLOCKED;
        boolean ranged=kind==ScriptActorAttackProbe.Kind.RANGED;
        boolean targetBound=ranged && sceneObject(current.getLockedTargetId())!=null;
        var result=ScriptBotAttackScene.observe(current,target,roster,match,ranged,targetBound);
        if (result==ScriptBotAttackScene.Result.REPOSITION) {
            // The demonstrated branch submits this absolute goal through the usual movement owner.
            Vec3 goal=forward().scale(500/UNITS);
            if (route(goal,false,false)==1) decision.stockMoveTarget=goal;
        }
        return result==ScriptBotAttackScene.Result.CLEAR
                ? ScriptActorAttackProbe.Observation.CLEAR : ScriptActorAttackProbe.Observation.BLOCKED;
    }

    private boolean stockUpwardMove() {
        if (decision.stop) return false;
        if (decision.stockMoveTarget!=null) return decision.stockMoveTarget.y>current.getY();
        if (decision.clearRoute || decision.route!=null || decision.destination!=null) return false;
        return state.stockUpwardMove
                && (state.stockMoveTarget==state.route || state.stockMoveTarget==state.destination);
    }

    private boolean arrivedHorizontally(int actorId, Vec3 goal, float threshold) {
        var actor=sceneObject(actorId);
        return actor!=null && !actor.isRemoved()
                && sourceDistance(actor.position(),goal,false)<threshold;
    }

    private int scriptRandomValue(int modulus) {
        if (modulus==0) throw new IllegalArgumentException("AI random divisor must be nonzero");
        // The Lua decision runs for an unmounted bot and shares its combat RNG.
        return SourceCrtRandomStreams.next(current.getUUID(),SourceCrtRandomStreams.Consumer.SCRIPT_RANDOM_VALUE)
                .roll().rawValue()%modulus;
    }

    private float horizontalActorDistance(int targetId) {
        if (targetId == 0) return 0;
        UnitEntity target = sceneObject(targetId);
        if (target == null || target.isRemoved()) return 0;
        return sourceDistance(current.position(),target.position(),false);
    }

    private boolean withinProfileAttackLength(int targetId) {
        if (targetId == 0) return false;
        UnitEntity target = sceneObject(targetId);
        return target != null && !target.isRemoved()
                && sourceDistance(current.position(),target.position(),true)
                        < actorProfiles.get(current.getUUID()).rangedAttackLength();
    }

    private static float sourceDistance(Vec3 first,Vec3 second,boolean includeHeight) {
        float x = (float)((first.x - second.x) * UNITS);
        float y = includeHeight ? (float)((first.y - second.y) * UNITS) : 0f;
        float z = (float)((first.z - second.z) * UNITS);
        return (float)Math.sqrt((float)((double)x * x + (double)y * y + (double)z * z));
    }

    private Vec3 targetArea(int targetId,int direction,double sourceDistance) {
        UnitEntity target=sceneObject(targetId);
        if (target==null || target.isRemoved()) {
            return randomNavigationDestination();
        }
        Vec3 offset=target.position().subtract(current.position());
        double distance=sourceDistance==0?offset.length():sourceDistance/UNITS;
        return target.position().add(rotateStockFacing(offset.normalize(),direction).scale(distance));
    }

    private Vec3 safetyArea(int opponentId) {
        var placement=match.scriptNavigation();
        var opponent=sceneObject(opponentId);
        if (placement==null || opponent==null || opponent.isRemoved())
            return drawScenePoint(placement);
        var mesh=placement.mesh();
        int actorRegion=navigationRegion(placement,current.position());
        int threatRegion=navigationRegion(placement,opponent.position());
        if (actorRegion<0 || threatRegion<0) return drawScenePoint(placement);
        var choices=RetreatNavigation.rankedDestinations(mesh,actorRegion,threatRegion);
        if (choices.isEmpty()) {
            if (RetreatNavigation.qualifyStandstill(mesh,actorRegion,this::scriptRandomValue))
                return navigationCenter(placement,actorRegion);
            return drawScenePoint(placement);
        }
        return navigationCenter(placement,choices.get(scriptRandomValue(choices.size())));
    }

    private Vec3 drawScenePoint(SourceAiMatchController.NavigationPlacement placement) {
        if (placement!=null && placement.mesh().regions().size()>1) {
            int region=scriptRandomValue(placement.mesh().regions().size()-1);
            return navigationCenter(placement,region);
        }
        var terrain=match.scriptTerrainBounds();
        var actor=current.position();
        double radius=500/UNITS;
        double x=actor.x+(500-scriptRandomValue(1000))/UNITS;
        double y=actor.y+(500-scriptRandomValue(1000))/UNITS;
        double z=actor.z+(500-scriptRandomValue(1000))/UNITS;
        return new Vec3(Mth.clamp(x,terrain.minX()-radius,terrain.maxX()-radius),y,
                Mth.clamp(z,terrain.minZ()-radius,terrain.maxZ()-radius));
    }

    private Vec3 randomNavigationDestination() {
        var placement=match.scriptNavigation();
        int actorRegion=placement==null?-1:navigationRegion(placement,current.position());
        Vec3 last=drawScenePoint(placement);
        for (int attempt=0;attempt<30;attempt++) {
            if (attempt!=0) last=drawScenePoint(placement);
            if (actorRegion<0) continue;
            int candidate=navigationRegion(placement,last);
            if (candidate>=0 && placement.mesh().cost(actorRegion,candidate)>=0)
                return navigationCenter(placement,candidate);
        }
        return last;
    }

    private static int navigationRegion(SourceAiMatchController.NavigationPlacement placement,Vec3 worldPosition) {
        var local=navigationPoint(placement,worldPosition);
        return RetreatNavigation.regionAt(placement.mesh(),local.x(),local.z());
    }

    private static Vec3 navigationCenter(SourceAiMatchController.NavigationPlacement placement,int region) {
        var center=placement.mesh().regions().get(region).center();
        return placement.origin().add(center.x()/UNITS,center.y()/UNITS,center.z()/UNITS);
    }

    private Vec3 firingPosition(Vec3 goal) {
        var placement=match.scriptNavigation();
        if (placement==null) return goal;
        if (firingPositions==null) firingPositions=new FiringPositionNavigation(placement.mesh());
        var profile=actorProfiles.get(current.getUUID());
        float range=profile==null?3000f:profile.rangedAttackLength();
        var selected=firingPositions.select(navigationPoint(placement,current.position()),navigationPoint(placement,goal),range);
        return placement.origin().add(selected.x()/UNITS,selected.y()/UNITS,selected.z()/UNITS);
    }

    private static NavigationMeshDocument.Point navigationPoint(
            SourceAiMatchController.NavigationPlacement placement,Vec3 worldPosition) {
        var local=worldPosition.subtract(placement.origin()).scale(UNITS);
        return new NavigationMeshDocument.Point((float)local.x,(float)local.y,(float)local.z);
    }

    private void queueStockMove(Vec3 goal,int request) {
        if(request<0 || request>4)throw new IllegalArgumentException("Unsupported stock move-goal request "+request);
        // Ordinary ground orders keep the actor's current height. Upward orders retain their own endpoint.
        Vec3 travelGoal=goal.y<current.getY()?new Vec3(goal.x,current.getY(),goal.z):goal;
        if (loadedRouteGoal(travelGoal)) {
            stageRoute(travelGoal,true);
            decision.transport=transportRoute(travelGoal,false);
            decision.stockMoveTarget=goal;
            decision.stockRouteFacing=request==0?1:request;
        }
    }

    private static Vec3 rotateStockFacing(Vec3 vector,int direction) {
        return switch (direction) {
            case 2 -> new Vec3(-vector.x,vector.y,-vector.z);
            case 3 -> new Vec3(-vector.z,vector.y,vector.x);
            case 4 -> new Vec3(vector.z,vector.y,-vector.x);
            default -> vector;
        };
    }

    private void stop() {
        cancelRoute(false);
        decision.stop=true;
        decision.destination=null;
    }

    private void cancelRoute(boolean handoff) {
        decision.clearRoute=true;
        decision.clearDirect=true;
        decision.route=null;
        decision.transport=null;
        if (!handoff && state.route!=null) decision.stop=true;
    }

    private int requestRoute(List<Object> args) {
        UnitEntity target=find(index(args,0));
        if (target==null || !match.acceptsCombatTarget(current,target) || !target.isAlive()) return 0;
        Vec3 goal;
        if(args.size()>=5) goal=point(args,2);
        else {
            if (!canObserve(current,target) && teamSource(target)==0) return 0;
            goal=target.position();
        }
        boolean ranged=args.size()>5 && flag(args,5);
        return route(goal,ranged,flag(args,1));
    }

    private int route(Vec3 goal,boolean ranged,boolean force) {
        if (!movementAvailable(ranged) || !loadedRouteGoal(goal)) return 0;
        if(force)state.navigation.clear();
        var transport=transportRoute(goal,force);
        Vec3 waypoint=transport!=null && transport.pad().overlaps(current)
                ? transport.entry()
                : state.navigation.waypoint(current,transport==null?goal:transport.entry(),now,repathMs);
        if (waypoint==null && !state.navigation.routePlanning()) {
            cancelRoute(false);
            return 0;
        }
        stageRoute(goal,ranged);
        decision.transport=transport;
        return 1;
    }

    private SourceMapTransports.Route transportRoute(Vec3 goal, boolean force) {
        var map = match.mapTransportsFor(current);
        if (map == null) return null;
        if (!force && state.transport != null && state.transportProbeGoal != null) {
            // The native geometry route retains its chosen launch while an
            // opponent moves near the goal that seeded the search, or while
            // the existing entrance and exit still improve the pursuit.
            // The room route separately records the latest destination.
            var active = state.transport;
            double throughPad = current.position().distanceTo(active.entry())
                    + active.landing().support().distanceTo(goal);
            if (state.transportProbeGoal.distanceTo(goal) <= 750 / UNITS
                    || current.position().distanceTo(goal) > throughPad + 100 / UNITS)
                return active;
        }
        if (!current.onGround() || !force && state.transportProbeGoal != null
                && now < state.transportProbeAt && state.transportProbeGoal.distanceToSqr(goal) <= 4) return null;
        state.transportProbeGoal = goal;
        state.transportProbeAt = now + repathMs;
        return map.shorterRoute(current, goal);
    }

    private boolean loadedRouteGoal(Vec3 goal) {
        var block=net.minecraft.core.BlockPos.containing(goal);
        return current.level().hasChunkAt(block) && current.level().getWorldBorder().isWithinBounds(block);
    }

    private void stageRoute(Vec3 goal,boolean ranged) {
        decision.route=goal;
        decision.transport=null;
        decision.routeRanged=ranged;
        decision.stockRouteFacing=0;
        decision.clearRoute=false;
        decision.clearDirect=true;
        decision.stop=false;
    }

    private int advancePoint(List<Object> args) {
        if (!movementAvailable(flag(args,4))) return 0;
        Vec3 target=point(args,0);
        Vec3 offset=new Vec3(target.x-current.getX(),0,target.z-current.getZ());
        double span=Math.clamp(number(args,3),100,400)/UNITS;
        if (offset.horizontalDistance()*UNITS<=1) return 0;
        Vec3 goal=current.position().add(offset.scale(Math.min(1,span/offset.horizontalDistance())));
        return safe(goal)?route(goal,flag(args,4),false):0;
    }

    private Object safeStep(List<Object> args) {
        int requested=index(args,0);
        double distance=Math.clamp(number(args,1),0,400);
        if (distance<=0) return new Lua50Runtime.Results(List.of(-1,0));
        var choices=new LinkedHashSet<Integer>();
        choices.add(requested);
        for (int i : new int[]{4,5,3,2}) choices.add(index(args,i));
        for (int choice : choices) {
            Vec3 direction=direction(choice);
            if (direction!=null && safe(current.position().add(direction.scale(distance/UNITS))))
                return new Lua50Runtime.Results(List.of(choice,distance));
        }
        int best=-1;
        double bestDistance=0;
        for (int choice : choices) {
            Vec3 direction=direction(choice);
            if (direction==null) continue;
            double low=0,high=distance;
            for(int i=0;i<6;i++) {
                double probe=(low+high)*.5;
                if(safe(current.position().add(direction.scale(probe/UNITS))))low=probe;
                else high=probe;
            }
            if(low>=25 && low>bestDistance){ best=choice;bestDistance=low; }
        }
        return new Lua50Runtime.Results(List.of(best,bestDistance));
    }

    private int directIntent(List<Object> args) {
        int direction=index(args,0),mode=validMode(index(args,1));
        return switch (index(args,2)) {
            case -1 -> {
                if(state.directGoal!=null)decision.stop=true;
                decision.clearDirect=true;
                yield 0;
            }
            case 2 -> bit(movementAvailable(true) && direction(direction)!=null);
            case 0 -> bit(movementAvailable(true) && state.route==null && state.directGoal!=null
                    && direction==state.directRequested && mode==state.directMode && safe(state.directGoal));
            case 1 -> {
                if (decision.destination==null || !movementAvailable(true) || !safe(decision.destination)) yield 0;
                decision.directRequested=direction;
                decision.directMode=mode;
                yield 1;
            }
            default -> 0;
        };
    }

    private int explore() {
        if(state.route!=null && movementAvailable(false))return 1;
        var goals=match.explorationAnchors(current).stream()
                .filter(p->p.distanceToSqr(current.position())>4)
                .sorted(Comparator.comparingDouble(current.position()::distanceToSqr)).toList();
        for (var goal : goals) if(route(goal,false,false)==1)return 1;
        return 0;
    }

    private Map<String,Object> cover(List<Object> args) {
        int target=index(args,0);
        if(findVisible(target)==null || !movementAvailable(true))return Map.of("valid",0);
        var result=state.cover.observe(current,target,point(args,1),args.size()>=5?index(args,4):0,now);
        if(result.pending())return Map.of("valid",0,"pending",1);
        if(result.hide()==null)return Map.of("valid",0);
        return Map.of("valid",1,"hide",point(result.hide()),"peek",point(result.peek()),"exposure",result.exposure());
    }

    private int select(int slot,boolean stockSelection) {
        WeaponSlot weapon = current.getAttackFSM().getWeaponSlot(slot);
        if (weapon == null || !weapon.isEnabled()) return 0;
        decision.selection = slot;
        decision.stockWeaponSelection=stockSelection;
        return 1;
    }

    private int ordinaryMask() {
        int mask = 0;
        for (int i=0; i<3; i++) {
            var weapon = current.getAttackFSM().getWeaponSlot(i);
            if (weapon != null && weapon.isEnabled()) mask |= 1 << i;
        }
        return mask;
    }

    private void requestAttack(boolean requested) {
        decision.attack=requested;
        if (!requested) decision.releaseAttackDrive=true;
    }

    private PracticeBotPlanner.Plan commit() {
        if (decision.profile != null) state.profileSlot = decision.profile;
        if (decision.commanderId != null) state.commanderId = decision.commanderId;
        if (decision.npcState != null) state.npcState = decision.npcState;
        if (decision.boostGauge != null) {
            current.getBoostSystem().setBoostGauge(decision.boostGauge);
            current.setBoostGauge(current.getBoostSystem().getBoostGauge());
        }
        if (decision.terrainBounds != null) state.terrainBounds = decision.terrainBounds;
        if (decision.terrainBoundsEnabled != null) state.terrainBoundsEnabled = decision.terrainBoundsEnabled;
        var attack = current.getAttackFSM();
        boolean mobile = canMove();
        boolean attackOwned = melee(attack.getCurrentState()) || AttackFSM.isSpecialState(attack.getCurrentState());
        boolean scriptedTurn=advanceScriptYaw(mobile && !attackOwned);
        if (decision.target != null) {
            // Stock target event 0x42 stores its scene ID before the combat lock consumer.
            state.selectedTarget = decision.target;
            if (!attackOwned) {
                UnitEntity target = find(decision.target);
                if (decision.target==0 || target!=null && match.acceptsCombatTarget(current,target)) {
                    current.requestAiTarget(match,target);
                }
            }
        }
        int aimId = decision.aim == null ? 0 : decision.aim;
        UnitEntity aim = findVisible(aimId);
        if (decision.aim!=null) {
            state.aimTarget=aim;
            state.aimAt=now;
        }
        if (decision.stop) state.destination = null;
        if (decision.clearRoute) {
            state.route=null;
            state.transport=null;
            if(decision.route==null)state.navigation.clear();
        }
        if (decision.clearDirect) state.directGoal=null;
        if (decision.route!=null) {
            if (!Objects.equals(state.transport, decision.transport)) state.navigation.clear();
            state.route=decision.route;
            state.transport=decision.transport;
            state.routeRanged=decision.routeRanged;
            state.stockRouteFacing=decision.stockRouteFacing;
            state.destination=null;
        }
        if(decision.stockMoveTarget!=null){
            state.stockUpwardMove=decision.stockMoveTarget.y>current.getY();
            state.stockMoveTarget=decision.stockMoveTarget;
        }
        if (decision.destination != null) state.destination = decision.destination;
        if(decision.directRequested!=null) {
            state.directGoal=decision.destination;
            state.directRequested=decision.directRequested;
            state.directMode=decision.directMode;
        }
        if(decision.recovering!=null) {
            if(decision.recovering && !state.recovering)state.recoveringAt=now;
            state.recovering=decision.recovering;
        }
        if (decision.clearActorEvents) state.navigationJump = false;
        state.navigationJump |= decision.navigationJump;
        if (decision.mode != null) state.mode = decision.mode;
        if (decision.shakeMoveEnabled != null) state.shakeMoveLatch=decision.shakeMoveEnabled?1:0;
        if (decision.mapWeaponUse != null) state.mapWeaponUse=decision.mapWeaponUse;
        if (decision.jumpUntil != null) state.jumpUntil = decision.jumpUntil;
        if (decision.attack != null) state.attack = decision.attack;
        if (decision.succession!=null) state.attackCadence.setSuccession(decision.succession);
        if (decision.releaseAttackDrive && state.attackCadence!=null) state.attackCadence.release();
        if (decision.suppressMelee != null) {
            state.suppressMelee = decision.suppressMelee;
            state.cancelTracking = decision.cancelTracking;
        }
        if (decision.transform && current.requestTransform()) {
            advanceShakeMove();
            state.destination = null;
            state.route=null;
            state.transport=null;
            state.pendingStockWeapon=-1;
            state.attack = false;
            if (state.attackCadence!=null) state.attackCadence.release();
            return PracticeBotPlanner.Plan.NEUTRAL;
        }
        int slot = current.getWeaponSlot();
        if (decision.selection != null) {
            state.pendingStockWeapon=decision.stockWeaponSelection?decision.selection:-1;
            attack.trySelectWeapon(decision.selection);
        } else if (state.pendingStockWeapon>=0 && slot!=state.pendingStockWeapon) {
            attack.trySelectWeapon(state.pendingStockWeapon);
        }
        // A stock ChangeWeapon event supplies the desired slot before the
        // held attack is consumed. Let the host admit that selection first.
        if (slot==state.pendingStockWeapon) state.pendingStockWeapon=-1;
        var selected=attack.getWeaponSlot(slot);
        boolean input=state.pendingStockWeapon<0
                && (state.attackCadence==null?state.attack:stockAttackInput(attack,selected));
        boolean fire = input && (slot >= 3 || !neutral(attack) || now >= state.nextAttack)
                && !current.isSourceKnockdownAttackBlocked();
        if (slot<3 && selected!=null && selected.weaponType.isMelee() && state.suppressMelee) fire=false;
        Vec3 waypoint = state.destination;
        boolean movementAdmitted=mobile && !attackOwned && !current.isSourceSelectionMoveStopped()
                && !current.isSourceAttackMoveStopped();
        if(state.route!=null && movementAvailable(state.routeRanged) && (!state.recovering || now-state.recoveringAt>=250)) {
            if (tryLaunchTransport()) return PracticeBotPlanner.Plan.NEUTRAL;
            waypoint=routeWaypoint();
            Vec3 remaining=state.route.subtract(current.position());
            double arrivalDistance=current.sourceMapSpace()==null ? remaining.lengthSqr() : remaining.horizontalDistanceSqr();
            if ((waypoint==null && !state.navigation.routePlanning()) || arrivalDistance<=Math.pow(25/UNITS,2)) {
                state.route=null;
                state.transport=null;
                waypoint=null;
            }
        }
        boolean defendFacing=false,defensiveRoute=false,defenceStopsMove=false;
        if (state.defence!=null) {
            var action=attack.getCurrentState();
            boolean legalRanged=action==AttackState.RANGE_ATTACK && selected!=null
                    && (selected.getSourceProfile().movingShot()==1 || attack.sourceRangeMovementOpen());
            Vec3 defensiveWaypoint=state.defence.relocate(current,difficulty,now,
                    movementAdmitted && (neutral(attack) || legalRanged),state.recovering && now-state.recoveringAt<250);
            defenceStopsMove=state.defence.routeRefused();
            if (defensiveWaypoint!=null || defenceStopsMove) {
                state.destination=null;
                state.directGoal=null;
                if(state.route!=null){
                    state.route=null;
                    state.transport=null;
                    state.navigation.clear();
                }
                waypoint=defensiveWaypoint;
                defensiveRoute=defensiveWaypoint!=null;
            }
            boolean strikeStarting = fire && selected!=null && (slot==3 || selected.weaponType.isMelee());
            boolean cue = state.quickSwing!=null && state.quickSwing.active();
            defendFacing=!scriptedTurn && state.defence.face(current,difficulty,now,
                    waypoint!=null && movementAdmitted || current.getDeltaMovement().horizontalDistanceSqr()>1e-8,
                    cue || strikeStarting);
        }
        Float npcFacing=aim==null && mobile && !attackOwned && !defendFacing && !scriptedTurn
                ? npcAttackFacing(attack,selected):null;
        if (aim != null && mobile && !attackOwned) {
            Vec3 ray = aim.getBoundingBox().getCenter().subtract(current.getEyePosition());
            if (ray.lengthSqr() > 1e-8) {
                if (!defendFacing && !scriptedTurn) current.setYRot((float)Math.toDegrees(Math.atan2(-ray.x,ray.z)));
                current.setXRot((float)-Math.toDegrees(Math.atan2(ray.y,ray.horizontalDistance())));
                current.yBodyRot = current.yHeadRot = current.getYRot();
            }
        } else if (npcFacing!=null) {
            current.setYRot(npcFacing);
            current.yBodyRot=current.yHeadRot=current.getYRot();
        } else if (!defendFacing && !scriptedTurn && movementAdmitted && state.route!=null
                && state.stockRouteFacing!=0 && waypoint!=null) {
            Vec3 facing=rotateStockFacing(waypoint.subtract(current.position()),state.stockRouteFacing);
            if (facing.horizontalDistanceSqr()>1e-8) {
                current.setYRot((float)Math.toDegrees(Math.atan2(-facing.x,facing.z)));
                current.yBodyRot=current.yHeadRot=current.getYRot();
            }
        }
        float forward = 0, strafe = 0;
        if (movementAdmitted && waypoint != null) {
            Vec3 offset = waypoint.subtract(current.position());
            if (offset.horizontalDistance() * UNITS <= 25) {
                if(waypoint==state.destination)state.destination = null;
                if(waypoint==state.directGoal)state.directGoal = null;
            }
            else {
                var facing = forward();
                double f = offset.dot(facing);
                double s = offset.dot(new Vec3(facing.z,0,-facing.x));
                forward = Math.abs(f) >= Math.abs(s)*.5 ? (float)Math.signum(f) : 0;
                strafe = Math.abs(s) >= Math.abs(f)*.5 ? (float)Math.signum(s) : 0;
            }
        }
        boolean jump = mobile && (now < state.jumpUntil || state.navigationJump && state.route!=null
                && waypoint!=null && waypoint.y-current.getY()>.5 && current.onGround());
        boolean jumpEdge = jump && !state.previousJump;
        state.previousJump = jump;
        state.observation = new SourceAiMatchController.AiObservation(program.id().value(), digest, state.selectedTarget,
                aim != null, aim == null ? null : aim.position(), fire ? "script attack" : "script update",
                decision.selection == null ? -1 : decision.selection, state.accepted, state.navigation.searches());
        int quickDash=movementAdmitted&&!defenceStopsMove?decision.quickDashDirection:0;
        int shakeDirection=advanceShakeMove();
        if (shakeDirection!=0 && movementAdmitted && quickDash==0 && !defensiveRoute && !defenceStopsMove) {
            forward=0;
            strafe=shakeDirection==3?-1:1;
        }
        return new PracticeBotPlanner.Plan(slot,forward,!defensiveRoute && state.mode==3 && (forward!=0 || strafe!=0),
                fire,strafe,jump,jumpEdge,quickDash);
    }

    /** The enable byte shares the side latch. Toggling it leaves the countdown intact. */
    private int advanceShakeMove() {
        if (state.shakeMoveLatch==0) return 0;
        if (state.shakeMoveUpdates<=0) {
            int roll=SourceCrtRandomStreams.next(current.getUUID(),SourceCrtRandomStreams.Consumer.SCRIPT_SHAKE_MOVE)
                    .roll().rawValue();
            state.shakeMoveUpdates=20+roll%20;
            state.shakeMoveLatch=state.shakeMoveLatch==1?2:1;
        }
        state.shakeMoveUpdates--;
        return state.shakeMoveLatch==1?4:3;
    }

    private boolean advanceScriptYaw(boolean admitted) {
        if (decision.stopYaw) state.yawUpdates=0;
        if (decision.yawOrder!=null) {
            state.yawRemaining=decision.yawOrder.degrees();
            state.yawUpdates=decision.yawOrder.updates();
            state.yawIncrement=state.yawRemaining/state.yawUpdates;
        }
        if (!admitted) return false;
        float degrees=decision.immediateYaw;
        if (state.yawUpdates>0) {
            float step=state.yawUpdates==1?state.yawRemaining:state.yawIncrement;
            state.yawRemaining-=step;
            degrees+=step;
            if (--state.yawUpdates==0) stop();
        }
        rotate(current,-degrees);
        return degrees!=0;
    }

    private boolean stockAttackInput(AttackFSM attack,WeaponSlot selected) {
        var effective=attack.getCurrentState();
        if (effective==AttackState.SPECIAL_MAP_WEAPON_ATTACK || effective==AttackState.SPECIAL_MAP_WEAPON_COMBO)
            state.attack=false;
        return state.attackCadence.advance(state.attack,stockAttackMovementOwnsState(selected),
                ()->SourceCrtRandomStreams.next(current.getUUID(),SourceCrtRandomStreams.Consumer.SCRIPT_ATTACK_PAUSE)
                        .roll().rawValue());
    }

    private Vec3 routeWaypoint() {
        if (state.transport != null)
            return state.navigation.waypoint(current,state.transport.entry(),now,repathMs);
        if (state.stockRouteFacing != 0) {
            Vec3 offset=state.route.subtract(current.position());
            double limit=BotNavigation.DIRECT_SWEEP_LIMIT;
            double scale=Math.min(1,limit/Math.max(limit,offset.horizontalDistance()));
            Vec3 next=current.position().add(offset.scale(scale));
            if (safe(next)) return next;
        }
        return state.navigation.waypoint(current,state.route,now,repathMs);
    }

    private boolean tryLaunchTransport() {
        if (state.transport == null || !state.transport.pad().overlaps(current)
                || !current.onGround() || !neutral(current.getAttackFSM())
                || current.isSourceCombatItemActionActive()) return false;
        var pad = state.transport.pad();
        var map = match.mapTransportsFor(current);
        var landing = map == null ? null : map.recheckDeparture(current, state.transport);
        boolean reachable = landing != null && (Double.isFinite(
                BotNavigation.supportedDistance(current, landing.support(), state.route))
                || map.shorterRoute(current, landing.support(), state.route) != null);
        if (!reachable || !match.admitMapFlight(current, pad, landing)) {
            state.transport = null;
            state.navigation.clear();
            return false;
        }
        state.flightLanding = landing;
        state.landingObservedAt = Long.MIN_VALUE;
        state.transport = null;
        state.navigation.clear();
        return true;
    }

    private boolean reconcileTransport() {
        if (state.flightLanding == null) return false;
        var status = current.sourceMapFlightStatus();
        if (status == SourceMapFlight.Status.ACTIVE || status == SourceMapFlight.Status.LANDING) return true;
        boolean complete = status == SourceMapFlight.Status.COMPLETED && canMove();
        var arrival = state.flightLanding.arrival();
        Vec3 target = state.flightLanding.support();
        if (arrival == null && complete && !current.onGround()) {
            if (state.landingObservedAt == Long.MIN_VALUE) state.landingObservedAt = now;
            if (current.getY() >= target.y - 1e-5 && now - state.landingObservedAt < 4000) return true;
        }
        state.flightLanding = null;
        boolean atSupport = arrival == null ? current.position().distanceToSqr(target) <= 1e-4
                : arrival.acceptsContact(current.position());
        if (!complete || !current.onGround() || !atSupport) {
            state.route = null;
        } else if (state.route != null) {
            // The route search may require another pad. Replan from the observed landing.
            state.transport = transportRoute(state.route, true);
        }
        state.navigation.clear();
        return false;
    }

    Vec3 constrainMotion(UnitEntity actor,Vec3 movement) {
        var active = states.get(actor.getUUID());
        if (active == null || active.life != actor.getSourceRespawnSequence()
                || !active.terrainBoundsEnabled || active.terrainBounds == null) return movement;
        var bounds = active.terrainBounds;
        double x = Mth.clamp(actor.getX()+movement.x,bounds.minX(),bounds.maxX())-actor.getX();
        double z = Mth.clamp(actor.getZ()+movement.z,bounds.minZ(),bounds.maxZ())-actor.getZ();
        return new Vec3(x,movement.y,z);
    }

    private boolean stockAttackMovementOwnsState(WeaponSlot selected) {
        if (selected==null) return false;
        int type=selected.getSourceProfile().rangeTypeRaw();
        if (type!=2 && type!=3 && type!=4 && type!=6 && type!=7) return false;
        var move=current.getMovementFSM();
        var effective=move.getPendingSourceState();
        if (effective==null) effective=move.getCurrentState();
        return switch (effective) {
            case BOOST_START,BOOST_END,THRUST_START,THRUST_DASH,THRUST_END -> true;
            default -> {
                int jump=current.getSourceJumpActionState();
                yield jump==dev.capsulearena.movement.SourceJumpActionRuntime.START
                        || jump==dev.capsulearena.movement.SourceJumpActionRuntime.LANDING;
            }
        };
    }

    private Map<String,Object> observe() {
        var result = new LinkedHashMap<String,Object>();
        var attack = current.getAttackFSM();
        var selected = attack.getWeaponSlot(current.getWeaponSlot());
        var currentAttack = attack.getCurrentState();
        var active = attack.getWeaponSlot(attack.getActiveSlot());
        var own = current.getAiCombatReceipts();
        var contact = own.contact();
        result.put("valid",1);
        result.put("id",current.getId());
        result.put("generation",state.life);
        result.put("unitId",current.getUnitId());
        result.put("alternate",bit(current.isSourceAlternateCombatMode()));
        result.put("formRevision",current.getSourceAttackControllerGeneration());
        result.put("transforming",bit(!current.getTransformAnimationAction().isBlank()));
        result.put("hp",rawDamage(current.getHealth()));
        result.put("pos",point(current.position()));
        result.put("selectedSlot",current.getWeaponSlot());
        result.put("nativeTarget",Math.max(0,current.getLockedTargetId()));
        result.put("attackNeutral",bit(neutral(attack)));
        result.put("meleeBusy",bit(melee(currentAttack)));
        result.put("meleeTracking",bit(tracking(currentAttack)));
        result.put("meleeSwinging",bit(currentAttack==AttackState.MELEE_ATTACK));
        result.put("specialBusy",bit(AttackFSM.isSpecialState(currentAttack)));
        result.put("specialAcknowledged",bit(state.specialStarted>0));
        result.put("specialAckSequence",state.specialStarted);
        result.put("specialFinished",state.specialFinished);
        result.put("rangedBusy",bit(attack.isEffectiveSourceOrdinaryRange()));
        result.put("moveCancelOpen",bit(attack.isEffectiveSourceOrdinaryRange() && attack.sourceRangeMovementOpen()));
        result.put("hurt",bit(current.isSourceReactionMovementLocked() || current.isSourceKnockdownAttackBlocked()));
        result.put("hurtRecently",bit(!own.incoming().isEmpty()));
        result.put("defenceMoving",bit(state.defence!=null && state.defence.moving()));
        result.put("meleePressure",bit(state.defence!=null && state.defence.pressured()));
        result.put("moving",bit(current.getDeltaMovement().horizontalDistanceSqr()>1e-8));
        result.put("routeActive",bit(state.route!=null));
        result.put("routePlanning",bit(state.navigation.routePlanning()));
        var goal=state.route!=null?state.route:state.destination;
        result.put("goalKnown",bit(goal!=null));
        if (goal!=null) result.put("goal",point(goal));
        result.put("movementRecovery",bit(state.recovering && now-state.recoveringAt<250));
        result.put("canJump",bit(state.navigationJump));
        var movement=current.getMovementFSM();
        result.put("movementState",movementMember(movement.getCurrentState()));
        result.put("movementPending",movementMember(movement.getPendingSourceState()));
        result.put("boostFraction",current.getBoostGauge()/Math.max(1,current.getBoostSystem().getMaxBoost()));
        result.put("selectedAttackStyle",selected==null?0:selected.getSourceProfile().attackStyleRaw());
        var special=attack.getWeaponSlot(3);
        boolean hasSpecial=special!=null && special.isEnabled() && special.getSpecialAttackFamily()!=SpecialAttackFamily.NONE;
        result.put("specialSelected",bit(hasSpecial && current.getWeaponSlot()==3));
        result.put("specialAvailable",bit(hasSpecial));
        result.put("specialRange",hasSpecial?current.getSourceEffectiveWeaponRange(special)*UNITS:0);
        result.put("specialControlAllowed",bit(canMove() && !current.isSourceSelectionMoveStopped()));
        result.put("spReady",bit(current.getSourceSp()>=SourceSpSystem.SPECIAL_REQUIRED_SP));
        result.put("actionHandle",current.getCombatActionSequence());
        result.put("comboKnown",bit(active!=null && active.comboMax>0));
        result.put("comboIndex",attack.getComboTracker().getCurrentCombo());
        result.put("comboMax",active==null?0:active.comboMax);
        result.put("chainWindow",bit(attack.getMeleeContinuationTicksRemaining()>0));
        UnitEntity victim = contact==null?null:find(contact.target());
        boolean currentContact = victim!=null && victim.getUUID().equals(contact.targetIdentity());
        result.put("contactTarget",currentContact?contact.target():0);
        result.put("contactCombo",currentContact?contact.combo():-1);
        result.put("contactAction",currentContact?contact.action():0);
        result.put("contactAt",currentContact?contact.atMs():0);
        result.put("shots",own.shots());
        result.put("shotAt",own.shotAtMs());
        var weapons = new ArrayList<Map<String,Object>>();
        for (int i=0; i<3; i++) {
            WeaponSlot slot = attack.getWeaponSlot(i);
            if (slot!=null && slot.isEnabled()) weapons.add(weapon(slot,i,attack.getCooldownTimer(i),true));
        }
        result.put("meleeRole",bit(meleeRole(attack)));
        result.put("weapons",weapons);
        var definition=current.getUnitDefinition();
        var edge=definition==null?null:definition.getTransformation();
        var other=edge==null?null:current.getSourceWeaponBank(edge.getTargetUnitId());
        if (other!=null && !dev.capsulearena.combat.SourceStageRules.managed(current.getUnitId())) {
            var parked=new ArrayList<Map<String,Object>>();
            for (int i=0;i<3;i++) {
                var slot=other.slot(i);
                if(slot!=null && slot.isEnabled())parked.add(weapon(slot,i,other.cooldown(i),false));
            }
            result.put("otherForm",Map.of("allowed",bit(canMove()&&neutral(attack)&&current.isSourceTransformInputReady()),
                    "unitId",other.formId(),"alternate",bit(other.alternate()),"weapons",parked));
        }
        var targets = new ArrayList<Map<String,Object>>();
        var allies = new ArrayList<Map<String,Object>>();
        for (var actor : roster) {
            if (actor==current) continue;
            if (match.areAllied(current,actor)) allies.add(ally(actor));
            else if (match.acceptsCombatTarget(current,actor)) targets.add(target(actor));
        }
        result.put("targets",targets);
        result.put("allies",allies);
        return result;
    }

    private Map<String,Object> weapon(WeaponSlot weapon,int slot,int cooldown,boolean live) {
        var profile = weapon.getSourceProfile();
        String kind = switch (weapon.getDeliveryKind()) {
            case MELEE -> "melee";
            case BEAM, RAPID_BEAM, SNIPER_BEAM -> "hitscan";
            case PHYSICAL_RANGED, LINEAR_UNGUIDED_PROJECTILE, RAPID_BALLISTIC, SNIPER_PHYSICAL -> "projectile";
            case HOMING_MISSILE, SCRIPTED_MISSILE, SPLIT_MISSILE -> "missile";
            default -> "opaque";
        };
        boolean ordinary = profile.attackStyleRaw()!=2;
        boolean ammo = weapon.hasAmmo();
        var output = new LinkedHashMap<String,Object>();
        output.put("slot",slot);output.put("id",weapon.getSourceWeaponId());output.put("valid",1);
        output.put("kind",kind);output.put("ordinary",bit(ordinary));output.put("ammoReady",bit(ammo));
        output.put("ready",bit(ammo && cooldown==0));
        output.put("range",(live?current.getSourceEffectiveWeaponRange(weapon):weapon.range)*UNITS);
        output.put("damage",rawDamage(weapon.baseDamage));
        output.put("cycleMs",profile.cooldownRaw()*1000.0/60);
        output.put("movingShot",profile.movingShot());
        output.put("attackStyle",profile.attackStyleRaw());output.put("rangeType",profile.rangeTypeRaw());
        output.put("active",bit(live && current.getWeaponSlot()==slot && current.getAttackFSM().isEffectiveSourceOrdinaryRange()));
        output.put("projectileSpeed",kind.equals("projectile") && profile.speedRateRaw()>0?profile.speedRateRaw()*60.0:0);
        return output;
    }

    static boolean meleeRole(AttackFSM attack) {
        double closeBurst=0, rangedBurst=0;
        boolean melee=false,ranged=false;
        for(int i=0;i<3;i++){
            var slot=attack.getWeaponSlot(i);
            if(slot==null || !slot.isEnabled())continue;
            var profile=slot.getSourceProfile();
            int style=profile.attackStyleRaw(),type=profile.rangeTypeRaw();
            if(style<1||style>3||style==2||type<1||type>8)continue;
            double damage=rawDamage(slot.baseDamage);
            if(type==1) {
                melee=true;
                closeBurst=Math.max(closeBurst,damage*Math.clamp(slot.comboMax,1,32));
            } else {
                ranged=true;
                double reach=Math.clamp(profile.rangeRaw()/2000.0,1,2);
                rangedBurst=Math.max(rangedBurst,damage*Math.clamp(slot.ammoMax,1,3)*reach);
            }
        }
        return melee && (!ranged || closeBurst>rangedBurst*2);
    }

    private Float npcAttackFacing(AttackFSM attack,WeaponSlot selected) {
        var profile=actorProfiles.get(current.getUUID());
        var rule=profile==null?null:profile.npcTargetAim();
        if (rule==null || rule.maximumTurnDegrees()==0 || rule.rayMode()>=2 || !state.attack
                || selected==null || selected.getSourceProfile().attackStyleRaw()==2
                || rule.fixedHeadingWeapons().contains(selected.getSourceWeaponId())
                || current.getMovementFSM().isEffectiveState(MovementState.WAIT) && neutral(attack))
            return null;
        var target=lockedNpcTarget(current);
        if (target==null) return null;
        Vec3 offset=target.position().subtract(current.position());
        if (offset.horizontalDistanceSqr()<=1e-8) return null;
        float targetYaw=(float)Math.toDegrees(Math.atan2(-offset.x,offset.z));
        float delta=Mth.wrapDegrees(targetYaw-current.getYRot());
        // The source accumulates the authored per-update increment in an integer
        // field and clears the budget when it reaches the requested orientation.
        state.npcTurnBudget=Math.min(rule.maximumTurnDegrees(),(int)(state.npcTurnBudget+rule.turnIncreaseDegrees()));
        if (Math.abs(delta)<=state.npcTurnBudget) {
            state.npcTurnBudget=0;
            return targetYaw;
        }
        return Mth.wrapDegrees(current.getYRot()+Math.copySign(state.npcTurnBudget,delta));
    }

    private UnitEntity lockedNpcTarget(UnitEntity actor) {
        return actor.level().getEntity(actor.getLockedTargetId()) instanceof UnitEntity unit
                && !protectedTarget(unit) && match.acceptsCombatTarget(actor,unit)?unit:null;
    }

    Vec3 npcAttackDirection(UnitEntity actor,WeaponSlot slot,Vec3 origin) {
        var profile=actorProfiles.get(actor.getUUID());
        var rule=profile==null?null:profile.npcTargetAim();
        var action=actor.getAttackFSM().getCurrentState();
        if (rule==null || slot==null || slot.weaponType.isMelee() || slot.getSourceProfile().attackStyleRaw()==2
                || action!=AttackState.RANGE_ATTACK && action!=AttackState.SNIPER_ATTACK) return null;
        var target=lockedNpcTarget(actor);
        var sphere=target==null?null:target.sourceAiSceneSphere();
        if (sphere==null) return null;
        var center=sphere.center();
        Vec3 delta=new Vec3(center.x(),center.y(),center.z()).subtract(origin);
        if (rule.rayMode()<2) {
            var heading=Vec3.directionFromRotation(0,actor.getYRot());
            double range=delta.horizontalDistance();
            delta=new Vec3(heading.x*range,delta.y,heading.z*range);
        }
        return delta.lengthSqr()>1e-12?delta.normalize():null;
    }

    Vec3 shotAim(UnitEntity actor,WeaponSlot slot,Vec3 muzzle) {
        Vec3 stock=npcAttackDirection(actor,slot,muzzle);
        if (stock!=null) return stock;
        if(slot==null || slot.getSourceProfile().attackStyleRaw()==2
                || slot.weaponType.isMelee() || actor.getAttackFSM().getCurrentState()!=AttackState.RANGE_ATTACK)
            return null;
        ActorState active=states.get(actor.getUUID());
        if(active==null || active.life!=actor.getSourceRespawnSequence())return null;
        UnitEntity target=active.aimTarget;
        if (!aimAssist || target==null || actor.sourceAiClockMillis()-active.aimAt>1000) {
            if (active.route==null || active.stockRouteFacing==0 || slot.getSourceProfile().movingShot()!=1
                    || !(actor.level().getEntity(actor.getLockedTargetId()) instanceof UnitEntity locked)) return null;
            target=locked;
        }
        if(target==null || protectedTarget(target) || !match.acceptsCombatTarget(actor,target) || !canObserve(actor,target))
            return null;
        Vec3 point=target.getSourceCombatOrigin();
        var profile=slot.getSourceProfile();
        boolean linear=switch(slot.getDeliveryKind()){
            case LINEAR_UNGUIDED_PROJECTILE, RAPID_BALLISTIC, PHYSICAL_RANGED -> true;
            default -> false;
        };
        double speed=projectileLead&&linear&&profile.speedRateRaw()>0
                ?dev.capsulearena.combat.ArenaCombatSpatialAdapter.toMinecraftProjectileSpeedWithAddition(
                profile.speedRateRaw(),actor.getSourceProjectileSpeedAddRaw(profile.attackStyleRaw(),profile.rangeTypeRaw()))*20:0;
        Vec3 velocity=target.getDeltaMovement().scale(20);
        var direction=SourceRangedAimRuntime.interceptDirection(aimVector(muzzle),aimVector(point),aimVector(velocity),speed,maxLeadSeconds);
        return direction.lengthSqr()>1e-12?new Vec3(direction.x(),direction.y(),direction.z()):null;
    }

    private static SourceRangedAimRuntime.Vec3 aimVector(Vec3 point) {
        return new SourceRangedAimRuntime.Vec3(point.x,point.y,point.z);
    }

    private Map<String,Object> target(UnitEntity actor) {
        boolean alive = actor.isAlive() && !actor.isSourceRespawning();
        boolean visible = alive && canObserve(current,actor);
        int shared=alive && !visible?teamSource(actor):0;
        var output = new LinkedHashMap<String,Object>();
        output.put("id",actor.getId());output.put("enemy",1);output.put("alive",bit(alive));
        output.put("damageProtected",bit(protectedTarget(actor)));
        output.put("visible",bit(visible));output.put("perceptionVisible",bit(visible));
        output.put("meleeVisible",bit(visible));output.put("rangedVisible",bit(visible));
        output.put("teamVisible",bit(shared!=0));output.put("teamSource",shared);
        output.put("attackable",bit(alive && !protectedTarget(actor)));
        output.put("hp",rawDamage(actor.getHealth()));output.put("maxHp",rawDamage(actor.getMaxHealth()));
        // Range/geometry are independent of scene visibility in the observation
        // ABI. A retained melee target can remain observed after loss of sight.
        var box=actor.getBoundingBox();
        Vec3 center=box.getCenter(),from=current.getSourceCombatOrigin();
        Vec3 nearest=new Vec3(Mth.clamp(from.x,box.minX,box.maxX),
                Mth.clamp(from.y,box.minY,box.maxY),Mth.clamp(from.z,box.minZ,box.maxZ));
        output.put("distance",center.distanceTo(from)*UNITS);
        output.put("rangedDistance",center.distanceTo(from)*UNITS);
        output.put("meleeDistance",nearest.distanceTo(from)*UNITS);
        if (visible || shared!=0) {
            output.put("pos",point(center));output.put("groundPos",point(actor.position()));
            output.put("forward",vector(Vec3.directionFromRotation(0,actor.getYRot())));
            output.put("velocity",point(actor.getDeltaMovement().scale(20)));
            var attack = actor.getAttackFSM().getCurrentState();
            output.put("selectedTarget",Math.max(0,actor.getLockedTargetId()));
            output.put("hurt",bit(actor.isSourceReactionMovementLocked()));
            output.put("meleeTracking",bit(tracking(attack)));
            output.put("meleeApproaching",bit(tracking(attack) && actor.getAttackFSM().getMeleeTargetId()==current.getId()));
            output.put("meleeSwinging",bit(attack==AttackState.MELEE_ATTACK));
            output.put("rangedFiring",bit(actor.getAttackFSM().isEffectiveSourceOrdinaryRange()));
        }
        return output;
    }

    private Map<String,Object> ally(UnitEntity actor) {
        var own = actor.getAiCombatReceipts();
        var attack = actor.getAttackFSM().getCurrentState();
        return Map.of("id",actor.getId(),"pos",point(actor.position()),"selectedTarget",Math.max(0,actor.getLockedTargetId()),
                "meleeTracking",bit(tracking(attack)),"meleeSwinging",bit(attack==AttackState.MELEE_ATTACK),
                "rangedTarget",own.rangedTarget(),"rangedAt",own.shotAtMs(),
                "contactTarget",own.contact()==null?0:own.contact().target(),"contactAt",own.contact()==null?0:own.contact().atMs());
    }

    private UnitEntity find(int id) {
        return roster.stream().filter(actor -> actor.getId()==id && actor!=current).findFirst().orElse(null);
    }
    private UnitEntity findVisible(int id) {
        UnitEntity target = find(id);
        return target!=null && !protectedTarget(target) && match.acceptsCombatTarget(current,target)
                && canObserve(current,target) ? target : null;
    }
    private int teamSource(UnitEntity target) {
        for (var ally : roster) {
            if (ally!=current && ally.isAlive() && !ally.isSourceRespawning() && match.areAllied(current,ally)
                    && canObserve(ally,target))return ally.getId();
        }
        return 0;
    }
    private static boolean canObserve(UnitEntity actor,UnitEntity target) {
        var definition=actor.getUnitDefinition();
        if(definition==null)return false;
        double range=dev.capsulearena.combat.SourceMeleeTrackingRuntime.acquisitionRangeBlocks(
                definition.getSourceSightRaw(),actor.getSourceSightRangeAdditionRaw());
        if(actor.distanceToSqr(target)>range*range)return false;
        return actor.canAiObserveTarget(target);
    }
    static boolean protectedTarget(UnitEntity target) {
        return target.isInvulnerable() || !target.isAlive() || target.isSourceRespawning()
                || target.getSourceServerHurtStateRaw()!=1;
    }
    void ordinaryAttackAccepted(UnitEntity actor) {
        ActorState active=states.get(actor.getUUID());
        if (active==null||active.life!=actor.getSourceRespawnSequence()) return;
        active.accepted++;
        if (difficulty==1) active.nextAttack=actor.sourceAiClockMillis()+mediumInterval;
    }
    void actionTransition(UnitEntity actor,AttackState previous,AttackState next) {
        ActorState active=states.get(actor.getUUID());
        if(active==null || active.life!=actor.getSourceRespawnSequence())return;
        // The ordinary melee Init/Release pair clears/sets the script-visible flag.
        // In-place combo transitions do not run either lifecycle callback.
        if ((previous == AttackState.MELEE_ATTACK) != (next == AttackState.MELEE_ATTACK)) {
            active.meleeAttackEnded = previous == AttackState.MELEE_ATTACK;
        }
        if(AttackFSM.isSpecialState(previous)==AttackFSM.isSpecialState(next))return;
        if(AttackFSM.isSpecialState(next))active.specialStarted++;
        else active.specialFinished++;
    }

    void trackingEntry(UnitEntity actor, WeaponSlot slot, long entryId, UnitEntity target) {
        ActorState active=states.get(actor.getUUID());
        if (active==null || active.quickSwing==null || active.life!=actor.getSourceRespawnSequence()) return;
        restoreCue(actor,active,true);
        var entry=trackingIdentity(actor,entryId,target);
        boolean eligible=quickSwingAllowed(actor,slot,target) && !active.suppressMelee;
        if (!active.quickSwing.needsRoll(entry)) return;
        boolean selected=eligible && actor.getRandom().nextInt(100)<active.quickSwing.chancePercent();
        float cue=active.quickSwing.entry(entry,actor.sourceAiClockMillis(),eligible,selected,
                selected && actor.getRandom().nextBoolean());
        rotate(actor,cue);
    }

    AttackFSM.TrackingInput trackingInput(UnitEntity actor,WeaponSlot slot,long entryId,
                                           UnitEntity target,boolean conflictingSelection) {
        ActorState active=states.get(actor.getUUID());
        if (active==null || active.life!=actor.getSourceRespawnSequence()) return AttackFSM.TrackingInput.FOLLOW;
        if (active.cancelTracking || target!=null && protectedTarget(target)) {
            active.cancelTracking=false;
            return AttackFSM.TrackingInput.RELEASE;
        }
        if (active.quickSwing==null) return AttackFSM.TrackingInput.FOLLOW;
        var directive=active.quickSwing.update(trackingIdentity(actor,entryId,target),actor.sourceAiClockMillis(),
                quickSwingAllowed(actor,slot,target) && !active.suppressMelee,
                conflictingSelection?QuickSwingAiControl.Pending.OTHER:QuickSwingAiControl.Pending.NONE);
        rotate(actor,active.quickSwing.consumeRestoration());
        return switch (directive) {
            case ORDINARY -> AttackFSM.TrackingInput.FOLLOW;
            case HOLD -> AttackFSM.TrackingInput.HOLD;
            case REQUEST_SWING -> {
                active.quickSwings++;
                yield AttackFSM.TrackingInput.SWING;
            }
        };
    }

    void trackingExit(UnitEntity actor,AttackState next) {
        ActorState active=states.get(actor.getUUID());
        if (active!=null) restoreCue(actor,active,next==AttackState.MELEE_ATTACK || !actor.isSourceReactionMovementLocked());
    }
    long quickSwings(UnitEntity actor) {
        ActorState active=states.get(actor.getUUID());
        return active==null?0:active.quickSwings;
    }
    private static void restoreCue(UnitEntity actor,ActorState active,boolean apply) {
        if (active.quickSwing==null) return;
        active.quickSwing.cancel();
        float restore=active.quickSwing.consumeRestoration();
        if (apply) rotate(actor,restore);
    }
    private boolean quickSwingAllowed(UnitEntity actor,WeaponSlot slot,UnitEntity target) {
        if (target==null || slot==null || slot.getSourceProfile().rangeTypeRaw()!=1
                || slot.getSourceProfile().attackStyleRaw()==2 || !actor.isAlive()
                || actor.isSourceReactionMovementLocked() || actor.isSourceKnockdownAttackBlocked()
                || !actor.getTransformAnimationAction().isBlank() || protectedTarget(target)
                || !match.acceptsCombatTarget(actor,target)) return false;
        return actor.distanceTo(target)<=actor.getSourceEffectiveWeaponRange(slot);
    }
    private static QuickSwingAiControl.Entry trackingIdentity(UnitEntity actor,long entryId,UnitEntity target) {
        return new QuickSwingAiControl.Entry(actor.getSourceAttackControllerGeneration(),entryId,
                target==null?-1:target.getId(),target==null?null:target.getUUID());
    }
    private static void rotate(UnitEntity actor,float delta) {
        if (delta==0) return;
        actor.setYRot(Mth.wrapDegrees(actor.getYRot()+delta));
        actor.yBodyRot=actor.yHeadRot=actor.getYRot();
    }
    private boolean canMove() {
        return !current.isSourceReactionMovementLocked() && !current.isSourceKnockdownAttackBlocked()
                && current.getTransformAnimationAction().isBlank();
    }
    private boolean movementAvailable(boolean ranged) {
        var attack=current.getAttackFSM();
        return canMove() && !melee(attack.getCurrentState()) && !AttackFSM.isSpecialState(attack.getCurrentState())
                && !current.isSourceSelectionMoveStopped() && !current.isSourceAttackMoveStopped()
                && (ranged || !attack.isEffectiveSourceOrdinaryRange());
    }
    private static int movementMember(MovementState state) {
        if(state==null || state.getStateId()<1 || state.getStateId()>19)return 0;
        return 0x20+0x14*(state.getStateId()-1);
    }
    private boolean safe(Vec3 point) { return BotNavigation.safeStep(current,point,400/UNITS); }
    private Vec3 forward() { return Vec3.directionFromRotation(0,current.getYRot()); }
    private Vec3 direction(int index) {
        var forward = forward();
        return switch (index) {
            case 1 -> forward;
            case 2 -> forward.scale(-1);
            case 3 -> new Vec3(-forward.z,0,forward.x);
            case 4 -> new Vec3(forward.z,0,-forward.x);
            default -> null;
        };
    }
    private static int validMode(int mode) {
        if (mode!=2 && mode!=3) throw new IllegalArgumentException("AI movement mode");
        return mode;
    }
    private static boolean neutral(AttackFSM attack) { return attack.getCurrentState()==AttackState.IDLE && !attack.hasPendingSourceOrdinaryRange(); }
    private static boolean tracking(AttackState attack) { return attack==AttackState.LOCK_ON || attack==AttackState.MELEE_TRACKING; }
    private static boolean melee(AttackState attack) { return tracking(attack) || attack==AttackState.MELEE_ATTACK; }
    private static int bit(boolean value) { return value?1:0; }
    private static int rawDamage(float value) { return dev.capsulearena.data.ArenaStatAdapter.toSourceDamage(value); }
    private static Map<String,Double> point(Vec3 value) { return vector(value.scale(UNITS)); }
    private static Vec3 point(List<Object> args,int start) {
        return new Vec3(number(args,start)/UNITS,number(args,start+1)/UNITS,number(args,start+2)/UNITS);
    }
    private static Vec3 point(Object value) {
        if(!(value instanceof Map<?,?> vector))throw new IllegalArgumentException("Script AI move goal requires a source vector");
        return new Vec3(coordinate(vector,"x")/UNITS,coordinate(vector,"y")/UNITS,coordinate(vector,"z")/UNITS);
    }
    private static double coordinate(Map<?,?> vector,String axis) {
        if(vector.get(axis) instanceof Number number && Double.isFinite(number.doubleValue()))
            return number.doubleValue();
        throw new IllegalArgumentException("Expected finite source move-goal coordinate "+axis);
    }
    private static Map<String,Double> vector(Vec3 value) { return Map.of("x",value.x,"y",value.y,"z",value.z); }
    private static boolean flag(List<Object> args,int index) {
        Object value=args.get(index);
        return value instanceof Boolean b?b:value instanceof Number n && n.doubleValue()!=0;
    }
    private static double number(List<Object> args,int index) {
        if (args.get(index) instanceof Number n && Double.isFinite(n.doubleValue())) return n.doubleValue();
        throw new IllegalArgumentException("expected finite script AI argument "+index);
    }
    private static int index(List<Object> args,int index) {
        double n=number(args,index);int i=(int)n;
        if (i!=n) throw new IllegalArgumentException("expected integral script AI argument "+index);
        return i;
    }
    @Override public void close() {
        try {
            session.close();
        } finally {
            states.keySet().forEach(SourceCrtRandomStreams::clearSession);
            states.clear();
            actorProfiles.clear();
        }
    }
}
