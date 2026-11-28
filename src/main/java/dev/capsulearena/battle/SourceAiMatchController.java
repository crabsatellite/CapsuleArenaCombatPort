package dev.capsulearena.battle;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.combat.SourceEquipmentSkillRegistry;
import dev.capsulearena.movement.InputState;
import dev.combatcontent.protocol.NavigationMeshDocument;
import dev.combatcontent.protocol.ScriptAiDamageItems;
import dev.combatcontent.protocol.ScriptAiLoadout;
import java.util.*;

/** Independent raw11 scene + opt-in MC practice bots. Bots are owned actors,
 * not FakePlayers or connected clients. Native decision/difficulty remains OPEN. */
public final class SourceAiMatchController extends SourceBattleMatchController {
    private final Map<UUID,UnitEntity> actors=new LinkedHashMap<>();
    private final Set<UUID> bots=new LinkedHashSet<>();
    private final Map<UUID,Vec3> spawnAnchors = new LinkedHashMap<>();
    private boolean practiceSpecials;
    private boolean practiceDecisionsPaused;
    private dev.combatcontent.protocol.TacticalAiPolicy policy;
    private ScriptBotDriver scripted;
    private ScriptAiDamageItems damageItemRules;
    private ScriptAiLoadout loadout;
    private final Map<UUID, ScriptAiLoadout.Part> equipment = new HashMap<>();
    private final Map<UUID, ScriptBotDamageItems> damageItems = new HashMap<>();
    private ScriptTerrainBounds authoredTerrainBounds;
    private NavigationPlacement navigation;
    record NavigationPlacement(NavigationMeshDocument mesh,Vec3 origin) {}
    private final Map<UUID,TacticalBotBrain> brains = new HashMap<>();
    private final Map<UUID,Long> aiFaults = new HashMap<>();
    public void configureAi(dev.combatcontent.protocol.TacticalAiPolicy selected) {
        if (session().phase() != SourceBattleSession.Phase.PREPARING)
            throw new IllegalStateException("AI policy is selected before the match starts");
        policy = Objects.requireNonNull(selected);
        brains.clear();
    }
    public dev.combatcontent.protocol.TacticalAiPolicy aiPolicy() { return policy; }
    public void configureScriptAi(dev.combatcontent.protocol.ScriptAiProgram selected,int difficulty,int mediumInterval) {
        if (session().phase() != SourceBattleSession.Phase.PREPARING || scripted != null)
            throw new IllegalStateException("Script AI is selected once before the match starts");
        if (difficulty < 0 || difficulty > 2 || mediumInterval < 0 || mediumInterval > 10000)
            throw new IllegalArgumentException("Script AI difficulty rules");
        if (!selected.actorProfiles().isEmpty() && !bots.isEmpty())
            throw new IllegalStateException("Script actor profiles must be selected before bot spawn");
        var importedLoadout = difficulty == 0 ? null : ScriptAiLoadout.fromGlobals(selected.globals());
        if (importedLoadout != null) {
            if (!bots.isEmpty()) throw new IllegalStateException("Loadout must be selected before bot spawn");
            if (importedLoadout.ranged() != null) {
                requireSupportedPart(importedLoadout.ranged());
                requireSupportedPart(importedLoadout.melee());
            }
        }
        scripted = new ScriptBotDriver(this, Objects.requireNonNull(selected), difficulty, mediumInterval);
        loadout = importedLoadout;
        damageItemRules = difficulty == 2 ? ScriptAiDamageItems.fromGlobals(selected.globals()) : null;
    }
    int selectPracticeBotUnit(int requested, net.minecraft.util.RandomSource random) {
        return scripted == null ? requested : scripted.selectUnit(requested, random);
    }
    public boolean usesScriptAi() { return scripted != null; }
    public record ScriptTerrainBounds(double minX,double maxX,double minZ,double maxZ) {
        public ScriptTerrainBounds {
            if (!Double.isFinite(minX) || !Double.isFinite(maxX) || !Double.isFinite(minZ) || !Double.isFinite(maxZ)
                    || minX > maxX || minZ > maxZ) throw new IllegalArgumentException("Invalid script terrain rectangle");
        }

        ScriptTerrainBounds expand(double blocks) {
            return new ScriptTerrainBounds(minX-blocks,maxX+blocks,minZ-blocks,maxZ+blocks);
        }
    }

    public void configureScriptTerrainBounds(ScriptTerrainBounds bounds) {
        if (session().phase() != SourceBattleSession.Phase.PREPARING)
            throw new IllegalStateException("Terrain rectangle is configured before the match starts");
        authoredTerrainBounds = Objects.requireNonNull(bounds);
    }

    public void configureScriptNavigation(NavigationMeshDocument mesh,Vec3 origin) {
        if (session().phase() != SourceBattleSession.Phase.PREPARING)
            throw new IllegalStateException("Navigation mesh is configured before the match starts");
        if (!Double.isFinite(origin.x) || !Double.isFinite(origin.y) || !Double.isFinite(origin.z))
            throw new IllegalArgumentException("Invalid navigation mesh origin");
        navigation = new NavigationPlacement(Objects.requireNonNull(mesh),origin);
    }

    NavigationPlacement scriptNavigation() { return navigation; }

    ScriptTerrainBounds scriptTerrainBounds() {
        if (authoredTerrainBounds != null) return authoredTerrainBounds;
        var border = level().getWorldBorder();
        return new ScriptTerrainBounds(border.getMinX(),border.getMaxX(),border.getMinZ(),border.getMaxZ());
    }

    public Vec3 constrainScriptMotion(UnitEntity actor,Vec3 movement) {
        return scripted == null ? movement : scripted.constrainMotion(actor,movement);
    }

    public void onAiOrdinaryAttackAccepted(UnitEntity actor) {
        if(scripted!=null && ownsPracticeBot(actor)) scripted.ordinaryAttackAccepted(actor);
    }
    public void onAiActionTransition(UnitEntity actor,dev.capsulearena.combat.AttackState previous,
                                     dev.capsulearena.combat.AttackState next) {
        if(scripted!=null && ownsPracticeBot(actor))scripted.actionTransition(actor,previous,next);
    }
    public void onAiTrackingEntry(UnitEntity actor,dev.capsulearena.combat.WeaponSlot slot,long entry,UnitEntity target) {
        if(scripted!=null && ownsPracticeBot(actor)) scripted.trackingEntry(actor,slot,entry,target);
    }
    public void onAiTrackingExit(UnitEntity actor,dev.capsulearena.combat.AttackState next) {
        if(scripted!=null && ownsPracticeBot(actor)) scripted.trackingExit(actor,next);
    }
    public dev.capsulearena.combat.AttackFSM.TrackingInput aiTrackingInput(UnitEntity actor,
            dev.capsulearena.combat.WeaponSlot slot,long entry,UnitEntity target,boolean conflictingSelection) {
        if(scripted!=null && ownsPracticeBot(actor))return scripted.trackingInput(actor,slot,entry,target,conflictingSelection);
        return dev.capsulearena.combat.AttackFSM.TrackingInput.FOLLOW;
    }
    public long observeAiQuickSwings(UnitEntity actor) {
        return scripted==null?0:scripted.quickSwings(actor);
    }
    public boolean hasAiDecisionFault(UnitEntity actor) { return aiFaults.containsKey(actor.getUUID()); }
    public Vec3 aiShotAim(UnitEntity actor,dev.capsulearena.combat.WeaponSlot slot,Vec3 muzzle) {
        return scripted!=null && ownsPracticeBot(actor)?scripted.shotAim(actor,slot,muzzle):null;
    }
    public Vec3 aiNpcAttackDirection(UnitEntity actor,dev.capsulearena.combat.WeaponSlot slot,Vec3 origin) {
        return scripted!=null && ownsPracticeBot(actor)?scripted.npcAttackDirection(actor,slot,origin):null;
    }
    public SourceAiMatchController(ServerLevel level,int duration,int count) {
        super(level,new SourceAiMatchSession(UUID.randomUUID(),duration,count));
    }
    @Override public SourceAiMatchSession session(){return (SourceAiMatchSession)super.session();}
    @Override public UnitEntity spawn(UUID pilot,int team,String unit,
            Map<String,SourceBattleLifeRuntime.UnitCarrier> forms,Vec3 anchor,float yaw) {
        var actor=super.spawn(pilot,team,unit,forms,anchor,yaw);
        if(actor!=null){actors.put(pilot,actor);spawnAnchors.put(pilot,anchor);}
        return actor;
    }
    public UnitEntity spawnPracticeBot(UUID pilot,int team,String unit,
            Map<String,SourceBattleLifeRuntime.UnitCarrier> forms,Vec3 anchor,float yaw) {
        if (scripted != null && !scripted.acceptsUnit(unit))
            throw new IllegalArgumentException("Script AI has no actor profile for unit " + unit);
        var actor=spawn(pilot,team,unit,forms,anchor,yaw);
        if (actor != null) {
            bots.add(pilot);
            if (scripted != null) scripted.bindProfile(actor, unit);
            actor.bindPracticeBotController(this);
            initializeLoadout(actor);
            actor.setNoAi(true);
        }
        return actor;
    }
    private static void requireSupportedPart(ScriptAiLoadout.Part part) {
        var profile = SourceEquipmentSkillRegistry.getProfile(part.skillId());
        if (profile == null || !profile.runtimeSupported())
            throw new IllegalArgumentException("Script AI equipment skill unavailable: " + part.skillId());
    }

    private void initializeLoadout(UnitEntity actor) {
        if (loadout == null || !ownsPracticeBot(actor)) return;
        var part = loadout.part(ScriptBotDriver.meleeRole(actor.getAttackFSM()));
        if (part == null) equipment.remove(actor.getUUID());
        else equipment.put(actor.getUUID(), part);
        onAiSpCommitted(actor);
    }

    /** Publish only an SP-admitted part to the existing skill consumers. */
    public void onAiSpCommitted(UnitEntity actor) {
        if (loadout == null || !ownsPracticeBot(actor)) return;
        var part = equipment.get(actor.getUUID());
        int admitted = part != null && actor.getSourceSp() >= part.minimumSp() ? part.skillId() : 0;
        if (actor.getSourceEquipmentSkillId() != admitted && !actor.setSourceEquipmentSkillId(admitted))
            throw new IllegalStateException("Script AI equipment became unavailable: " + admitted);
    }

    @Override public void onRespawnCompleted(UnitEntity actor) {
        super.onRespawnCompleted(actor);
        if (session().phase() == SourceBattleSession.Phase.RUNNING) initializeLoadout(actor);
    }

    public record LoadoutObservation(int level, int part, int minimumSp, int admittedPart) {}

    public LoadoutObservation observeAiLoadout(UnitEntity actor) {
        if (loadout == null || !ownsPracticeBot(actor)) return null;
        var part = equipment.get(actor.getUUID());
        return new LoadoutObservation(loadout.level(), part == null ? 0 : part.skillId(),
                part == null ? 0 : part.minimumSp(), actor.getSourceEquipmentSkillId());
    }

    /** Called only after the ordinary combat receiver confirms a loss of HP. */
    public void onAiHealthDamage(UnitEntity victim, UnitEntity attacker, int rangeType) {
        if (damageItemRules == null || session().phase() != SourceBattleSession.Phase.RUNNING
                || !ownsPracticeBot(victim)) return;
        UUID pilot = pilotFor(attacker);
        UUID target = pilotFor(victim);
        if (pilot == null || !session().enemies(target, pilot)) return;
        damageItems.computeIfAbsent(target, unused -> new ScriptBotDamageItems(damageItemRules))
                .onHealthDamage(pilot, rangeType, Math.floorDiv(level().getGameTime(), 20));
    }

    @Override protected void publishState() {
        if (session().phase() != SourceBattleSession.Phase.RUNNING) return;
        long seconds = Math.floorDiv(level().getGameTime(), 20);
        damageItems.forEach((pilot, items) -> items.drain(actors.get(pilot), seconds));
    }

    boolean admitMapFlight(UnitEntity actor, SourceMapTransports.Pad pad, SourceMapTransports.Landing landing) {
        var map = mapTransportsFor(actor);
        return map != null && ownsPracticeBot(actor) && map.pads().contains(pad) && pad.overlaps(actor)
                && actor.beginSourceMapFlight(this, pad.velocity(), pad.updates(), landing.arrival());
    }

    public boolean ownsPracticeBot(UnitEntity actor) {
        UUID pilot=pilotFor(actor);return pilot!=null && bots.contains(pilot);
    }
    public List<UnitEntity> practiceBots(){return bots.stream().map(actors::get).toList();}
    int registeredPilotCount(){return actors.size()-bots.size();}
    List<Vec3> explorationAnchors(UnitEntity actor) {
        return actors.entrySet().stream().filter(e -> e.getValue() != actor && !areAllied(actor,e.getValue()))
                .map(e -> spawnAnchors.get(e.getKey())).filter(Objects::nonNull).toList();
    }
    public record AiObservation(String policy,String policySha256,int target,boolean visible,Vec3 lastSeen,
                                String decision,int requestedSlot,long acceptedActions,int pathSearches) {}
    public AiObservation observeAi(UnitEntity actor) {
        if (scripted != null) return scripted.observation(actor);
        var brain = brains.get(actor.getUUID());
        var view = brain == null ? null : brain.observation();
        return view == null ? null : new AiObservation(view.policy(),view.policySha256(),view.target(),view.visible(),
                view.lastSeen(),view.decision(),view.requestedSlot(),view.acceptedActions(),view.pathSearches());
    }
    /** Opt-in MC demo/practice decision policy. No HP/ammo/SP/cooldown grants.
     * Normal room bots retain their previous policy. Source FSM admission and
     * the literal SP consumer remain authoritative. */
    public void enablePracticeSpecials() {practiceSpecials=true;}
    /** Stop requesting NEW actions; normal FSM actions and effect tails finish.
     * Used for an opt-in recording boundary, never grants or resets resources. */
    public void pausePracticeDecisions() {practiceDecisionsPaused=true;}
    /** Called from the actor's normal server tick, once per update. */
    public PracticeBotPlanner.Plan planFor(UnitEntity actor) {
        if(practiceDecisionsPaused || !ownsPracticeBot(actor) || session().phase()!=SourceBattleSession.Phase.RUNNING
                || !actor.isAlive() || actor.isSourceRespawning() || actor.isSourceMapDefeatDeferred())
            return PracticeBotPlanner.Plan.NEUTRAL;
        // Give an eligible defensive item the idle boundary before Lua
        // requests the next ordinary action. Both owners use player admission.
        var response = damageItems.get(pilotFor(actor));
        if (response != null) response.drain(actor, Math.floorDiv(level().getGameTime(), 20));
        if (actor.isSourceCombatItemActionActive()) return PracticeBotPlanner.Plan.NEUTRAL;
        if (policy != null || scripted != null) {
            try {
                if (scripted != null) return scripted.plan(actor, actors.values());
                return brains.computeIfAbsent(actor.getUUID(), unused -> new TacticalBotBrain(policy))
                        .plan(actor, actors.values(), this);
            } catch (RuntimeException failedDecision) {
                long now = actor.level().getGameTime();
                var prior = aiFaults.get(actor.getUUID());
                if (prior == null || now - prior >= 100) {
                    aiFaults.put(actor.getUUID(),now);
                    dev.capsulearena.CapsuleArena.LOGGER.error("AI decision failed actor={} policy={}",
                            actor.getUUID(),policy == null ? "script" : policy.id(),failedDecision);
                }
                return PracticeBotPlanner.Plan.NEUTRAL;
            }
        }
        UnitEntity target=actors.values().stream().filter(v->v!=actor && v.isAlive() && !v.isSourceRespawning()
                && acceptsCombatTarget(actor,v)).min(Comparator.comparingDouble(actor::distanceToSqr)).orElse(null);
        if(target==null)return PracticeBotPlanner.Plan.NEUTRAL;
        Vec3 aim=target.getBoundingBox().getCenter().subtract(actor.getEyePosition());
        if(aim.lengthSqr()<1e-8)return PracticeBotPlanner.Plan.NEUTRAL;
        actor.setYRot((float)Math.toDegrees(Math.atan2(-aim.x,aim.z)));
        actor.setXRot((float)-Math.toDegrees(Math.atan2(aim.y,aim.horizontalDistance())));
        actor.yBodyRot=actor.yHeadRot=actor.getYRot();
        if(practiceSpecials) {
            var special=actor.getAttackFSM().getWeaponSlot(3);
            var state=actor.getAttackFSM().getCurrentState();
            if(dev.capsulearena.combat.AttackFSM.isSpecialState(state))return PracticeBotPlanner.Plan.NEUTRAL;
            if(special!=null&&special.isEnabled()
                    &&special.getSpecialAttackFamily()!=dev.capsulearena.combat.SpecialAttackFamily.NONE
                    &&actor.getSourceSp()>=dev.capsulearena.combat.SourceSpSystem.SPECIAL_REQUIRED_SP
                    &&(state==dev.capsulearena.combat.AttackState.IDLE||state==dev.capsulearena.combat.AttackState.WEAPON_CHANGE)
                    &&actor.getAttackFSM().getCooldownTimer(3)==0&&actor.hasLineOfSight(target)
                    &&actor.distanceTo(target)<=actor.getSourceEffectiveWeaponRange(special))
                return new PracticeBotPlanner.Plan(3,0,false,true);
        }
        List<PracticeBotPlanner.Weapon> weapons=new ArrayList<>();
        for(int slot=0;slot<3;slot++) {
            var w=actor.getAttackFSM().getWeaponSlot(slot);
            float range=actor.getSourceEffectiveWeaponRange(w);
            if(w!=null && w.isEnabled() && range>0)weapons.add(new PracticeBotPlanner.Weapon(slot,
                    w.weaponType.isMelee() || w.weaponType==dev.capsulearena.combat.WeaponType.RUSH,
                    range,w.hasAmmo()));
        }
        return PracticeBotPlanner.choose(actor.distanceTo(target),actor.hasLineOfSight(target),actor.getWeaponSlot(),weapons);
    }
    public InputState movement(PracticeBotPlanner.Plan plan) {
        if (plan.quickDashDirection() != 0)
            return InputState.fromSourceDirection(plan.quickDashDirection(),plan.jump(),false,true,false,plan.jumpEdge());
        int direction = direction(plan.forward(), plan.strafe());
        return new InputState(plan.forward(), plan.strafe(), plan.jump(), plan.boost(), false,
                false, direction, plan.jumpEdge());
    }
    static int direction(float forward, float strafe) {
        if (forward > 0) return strafe > 0 ? 7 : strafe < 0 ? 5 : 1;
        if (forward < 0) return strafe > 0 ? 8 : strafe < 0 ? 6 : 2;
        return strafe > 0 ? 4 : strafe < 0 ? 3 : 0;
    }
    @Override public void close() {
        for(var bot:practiceBots())bot.clearPracticeBotController(this);
        try {
            if (scripted != null) scripted.close();
        } finally {
            scripted = null;
            super.close();bots.clear();actors.clear();brains.clear();spawnAnchors.clear();aiFaults.clear();damageItems.clear();equipment.clear();
        }
    }
}
