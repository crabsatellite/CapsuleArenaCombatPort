package dev.capsulearena.battle;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import dev.capsulearena.ModEntities;
import dev.capsulearena.combat.SourceUnitSkillStats;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Minecraft scene bridge shared by authenticated kernels only. Explicit raw
 * UnitData carriers and explicit MC arena anchors are required. No guessed DB /
 * current-client join, automatic original map spawn, or public mode UI is implied.
 * Only units CREATED by this controller, and their projectiles, are removed.
 */
public class SourceBattleMatchController implements AutoCloseable {
    private record Seat(UUID pilotId, UnitEntity entity, Vec3 anchor, float yaw,
                        Map<String, SourceBattleLifeRuntime.UnitCarrier> forms) {}
    private static final Map<ServerLevel, Map<UUID, SourceBattleMatchController>> ACTIVE = new IdentityHashMap<>();
    private final ServerLevel level;
    private final SourceBattleSession session;
    private final Map<UUID, Seat> seats = new LinkedHashMap<>();
    private record PendingSpawn(SourceBattleLifeRuntime.Allocation allocation, boolean atSeatAnchor) {}
    private final Map<UUID, PendingSpawn> pendingSpawns = new LinkedHashMap<>();
    private final Map<UUID, Set<Integer>> activeGroupSkills = new HashMap<>();
    public record ReceivedSkill(int id, boolean linkedToCaster) {}
    private final Map<UUID, Map<Integer, ReceivedSkill>> receivedGroupSkills = new HashMap<>();
    private final Set<UUID> disadvantagedPilots = new java.util.HashSet<>();
    private final Map<UUID, Boolean> observedDisadvantage = new HashMap<>();
    private boolean settled;

    protected SourceBattleMatchController(ServerLevel level, SourceBattleSession session) {
        this.level = java.util.Objects.requireNonNull(level);
        this.session = java.util.Objects.requireNonNull(session);
        if (session.phase() != SourceBattleSession.Phase.PREPARING)
            throw new IllegalArgumentException("controller needs a fresh round");
        ACTIVE.computeIfAbsent(level, unused -> new LinkedHashMap<>()).put(session.authorityId(), this);
    }

    public UnitEntity spawn(UUID pilotId, int teamRaw, String unitId,
                              SourceBattleLifeRuntime.UnitCarrier unit, Vec3 anchor, float yaw) {
        return spawn(pilotId, teamRaw, unitId, unit == null ? Map.of() : Map.of(unitId, unit), anchor, yaw);
    }

    public UnitEntity spawn(UUID pilotId, int teamRaw, String unitId,
                              Map<String, SourceBattleLifeRuntime.UnitCarrier> formCarriers, Vec3 anchor, float yaw) {
        if (pilotId == null || (session.roomTypeRaw() == 1 ? teamRaw != 0 : teamRaw < 1 || teamRaw > 2) || unitId == null || formCarriers == null
                || formCarriers.entrySet().stream().anyMatch(entry -> entry.getKey() == null
                    || UnitRegistry.getUnit(entry.getKey()) == null || !session.acceptsUnit(entry.getValue()))) return null;
        var unit = formCarriers.get(unitId);
        if (session.phase() != SourceBattleSession.Phase.PREPARING || seats.containsKey(pilotId)
                || UnitRegistry.getUnit(unitId) == null || anchor == null
                || !Double.isFinite(anchor.x) || !Double.isFinite(anchor.y) || !Double.isFinite(anchor.z)
                || !Float.isFinite(yaw) || unit == null) return null;
        var entity = new UnitEntity(ModEntities.UNIT_ENTITY.get(), level);
        entity.setUnitId(unitId);
        entity.moveTo(anchor.x, anchor.y, anchor.z, yaw, 0);
        if (!entity.bindSourceBattleRespawnCarrier(unit.respawnRoom(session.authorityId(), session.roomModeRaw()))) {
            entity.discard();
            return null;
        }
        entity.bindSourceBattleMatchController(this);
        if (!level.addFreshEntity(entity)) { entity.discard(); return null; }
        if (!session.join(pilotId, teamRaw, unit)) { entity.discard(); return null; }
        entity.bindSourceMatchPresentation(this,teamRaw);
        seats.put(pilotId, new Seat(pilotId, entity, anchor, yaw, Map.copyOf(formCarriers)));
        return entity;
    }

    public boolean start() {
        if (!session.start(level.getGameTime())) return false;
        for (var seat : seats.values()) seat.entity().setSourceMatchCombatActive(this, true);
        return true;
    }

    public boolean areAllied(UnitEntity first, Entity other) {
        UUID a = pilotFor(first), b = other instanceof UnitEntity unit ? pilotFor(unit) : null;
        return a != null && b != null && !session.enemies(a, b);
    }

    /** Explicit MC scene admission, separate from as-yet-unknown original target packet rules. */
    public boolean acceptsCombatTarget(UnitEntity attacker, Entity target) {
        return target instanceof UnitEntity victim && pilotFor(attacker) != null
                && acceptsDamage(victim, attacker);
    }

    public boolean acceptsDamage(UnitEntity victim, Entity attacker) {
        if (session.phase() != SourceBattleSession.Phase.RUNNING || pilotFor(victim) == null
                || Math.floorDiv(level.getGameTime(), 20) > Math.floorDiv(session.deadlineTick(), 20)) return false;
        if (attacker == null) return true; // environment/void still consumes a source sortie
        if (victim.isSourceMapDefeatDeferred()) return false;
        if (attacker instanceof net.minecraft.world.entity.player.Player player) attacker = player.getVehicle();
        // A removed/destroyed pilot remains a declared seat for stock/results,
        // but that identity must not authorize new attacks. Check live entity
        // state before the post-tick death fence too; do not infer it from a
        // stale native presentation status or last-hit weapon id.
        return attacker instanceof UnitEntity unit && unit.isAlive() && !unit.isSourceRespawning()
                && !unit.isSourceMapDefeatDeferred() && session.enemies(pilotFor(unit), pilotFor(victim));
    }

    protected final UUID pilotFor(UnitEntity entity) {
        for (var seat : seats.values()) if (seat.entity() == entity) return seat.pilotId();
        return null;
    }
    protected final ServerLevel level() { return level; }

    private SourceMapStartPlacement mapStarts;
    private SourceMapTransports mapTransports;
    private SourceMapHazards mapHazards;
    private SourceMapSupports mapSupports;

    public final void bindMapSupports(SourceMapSupports placement) {
        if (session.phase()!=SourceBattleSession.Phase.PREPARING || mapSupports!=null)
            throw new IllegalStateException("map support bindings are fixed before the match");
        mapSupports=Objects.requireNonNull(placement);
    }

    final SourceMapSupports mapSupportsFor(UnitEntity actor) {
        return session.phase()==SourceBattleSession.Phase.RUNNING && pilotFor(actor)!=null ? mapSupports : null;
    }
    private SourceMapSpace mapSpace;

    public final void bindMapSpace(SourceMapSpace placement) {
        if (session.phase() != SourceBattleSession.Phase.PREPARING || mapSpace != null)
            throw new IllegalStateException("space map is bound once before activation");
        mapSpace = Objects.requireNonNull(placement);
    }

    public final SourceMapSpace mapSpace() {
        return session.phase() == SourceBattleSession.Phase.RUNNING ? mapSpace : null;
    }

    public final void bindMapHazards(SourceMapHazards placement) {
        if (session.phase() != SourceBattleSession.Phase.PREPARING || mapHazards != null)
            throw new IllegalStateException("map hazards are bound once before activation");
        mapHazards = Objects.requireNonNull(placement);
    }

    public final boolean hasMapHazards() {
        return session.phase() == SourceBattleSession.Phase.RUNNING && mapHazards != null;
    }

    public final boolean blocksMapHazard(Vec3 travel, net.minecraft.world.phys.AABB body) {
        return hasMapHazards() && mapHazards.blocks(body, travel);
    }

    public final void bindMapTransports(SourceMapTransports placement) {
        if (session.phase() != SourceBattleSession.Phase.PREPARING || mapTransports != null)
            throw new IllegalStateException("map transports are bound once before activation");
        mapTransports = Objects.requireNonNull(placement);
    }

    final SourceMapTransports mapTransportsFor(UnitEntity actor) {
        return session.phase() == SourceBattleSession.Phase.RUNNING && pilotFor(actor) != null ? mapTransports : null;
    }
    public final void bindMapStarts(SourceMapStartPlacement placement) {
        if (session.phase() != SourceBattleSession.Phase.PREPARING || mapStarts != null)
            throw new IllegalStateException("a battle's start poses are bound once before activation");
        mapStarts = Objects.requireNonNull(placement);
    }
    public final SourceMapStartPlacement mapStartsFor(UnitEntity actor) {
        return session.phase() == SourceBattleSession.Phase.RUNNING && pilotFor(actor) != null ? mapStarts : null;
    }
    protected final UnitEntity entityFor(UUID pilot) { var seat=seats.get(pilot); return seat == null ? null : seat.entity(); }

    /** Server 47A580 type 4: raw1/13 score hysteresis or raw3/14 sortie reserve. */
    public boolean admitDisadvantageSkill(UnitEntity unit) {
        if (session.phase() != SourceBattleSession.Phase.RUNNING || !unit.isAlive() || unit.isSourceRespawning()) return false;
        UUID pilot = pilotFor(unit);
        var participant = pilot == null ? null : session.participant(pilot);
        if (participant == null || participant.destroyed() || participant.teamRaw() == 0) return false;
        if (session instanceof SourceTimeMatchSession time) {
            int own = participant.teamRaw();
            int difference = time.teamStars(own) - time.teamStars(3 - own);
            if (difference >= 5) disadvantagedPilots.remove(pilot);
            else if (difference <= -14) disadvantagedPilots.add(pilot);
            return disadvantagedPilots.contains(pilot);
        }
        return session instanceof SourceDeathMatchSession
                && participant.life().remainingBudgetWordRaw() == 0;
    }
    public int roomModeRaw() { return session.roomModeRaw(); }

    public boolean supportsForm(UnitEntity entity, String unitId) {
        UUID pilot = pilotFor(entity);
        var seat = pilot == null ? null : seats.get(pilot);
        return seat != null && unitId != null && !unitId.isBlank()
                && activeFormCarrier(pilot, unitId, seat.forms()) != null;
    }

    /** Mode-specific outbound views run after the authoritative scene fence. */
    protected void publishState() {}

    /** Resolve BEFORE tickDeath computes its deadline, not one world post-tick
     * later. A transformed unit must consume its own bank bytes, not spawn-form bytes. */
    public SourceBattleRespawnRuntime.RoomCarrier respawnCarrierFor(UnitEntity entity) {
        var seat = seats.get(pilotFor(entity));
        var unit = seat == null ? null : activeFormCarrier(seat.pilotId(), entity.getUnitId(), seat.forms());
        return unit == null || session.phase() != SourceBattleSession.Phase.RUNNING ? null
                : unit.respawnRoom(session.authorityId(), session.roomModeRaw());
    }

    private void tick() {
        if (session.phase() != SourceBattleSession.Phase.RUNNING) return;
        // Collect EVERY observed death before victory/tie adjudication. A result
        // must not depend on iteration order when two final units die this tick.
        for (var seat : seats.values()) {
            var entity = seat.entity();
            if (entity.isRemoved()) { close(); return; }
            var unit = activeFormCarrier(seat.pilotId(), entity.getUnitId(), seat.forms());
            if (unit == null) { close(); return; } // unresolved transformed bank cannot inherit base stats
            session.updateActiveUnit(session.authorityId(), seat.pilotId(), unit);
            observeActiveEntity(seat.pilotId(), entity, unit);
            entity.syncSourceMapTerrainFlags(this);
            if (entity.isSourceMapDefeatDeferred()) {
                entity.retryDeferredSourceMapDefeat(this);
            } else if (entity.isAlive() && !entity.isSourceRespawning()
                    && (mapHazards != null && mapHazards.touches(entity.getBoundingBox())
                        || mapSpace != null && mapSpace.reachesFloor(entity))
                    && entity.applySourceMapDefeat(this)) {
                // The server records the death and starts the respawn clock at
                // acknowledgement, even if the old model is still in a cinematic.
                session.death(session.authorityId(), seat.pilotId(), entity.getSourceRespawnSequence() + 1);
            }
            if (entity.isSourceRespawning()) {
                session.death(session.authorityId(), seat.pilotId(), entity.getSourceRespawnSequence());
            }
        }
        session.tick(level.getGameTime());
        if (session.phase() == SourceBattleSession.Phase.RESULTS) {
            settle();
            return;
        }
        for (var seat : seats.values()) {
            var entity = seat.entity();
            if (!entity.isAlive() || entity.isSourceRespawning()) {
                observedDisadvantage.remove(seat.pilotId());
                continue;
            }
            boolean disadvantaged = admitDisadvantageSkill(entity);
            Boolean previous = observedDisadvantage.put(seat.pilotId(), disadvantaged);
            if (previous == null ? disadvantaged : previous != disadvantaged) {
                entity.onSourceBattleDisadvantageChanged(this);
            }
        }
        syncGroupSkills();
        for (var seat : seats.values()) {
            var entity = seat.entity();
            if (!entity.isSourceRespawning() || level.getGameTime() < entity.getSourceBattleRespawnDeadlineGameTick()
                    || pendingSpawns.containsKey(seat.pilotId())) continue;
            var allocation = session.admitRespawn(session.authorityId(), seat.pilotId(), entity.getSourceRespawnSequence());
            if (allocation == null) continue; // eliminated units remain dead, even after the deadline
            entity.teleportTo(seat.anchor().x, seat.anchor().y, seat.anchor().z);
            entity.setYRot(seat.yaw());
            entity.setDeltaMovement(Vec3.ZERO);
            if (!entity.authorizeSourceBattleRespawn(session.authorityId(), entity.getSourceRespawnSequence())) {
                close(); return; // never consume a life while the entity rejects its owner
            }
            pendingSpawns.put(seat.pilotId(), new PendingSpawn(allocation, true));
        }
    }

    /** Type13 +161 and 66B160/66C580 dispatch admission/release across the
     * battle roster. The recipient E74 rejects duplicate skill IDs and
     * release removes the ID, including a duplicate cast by an ally. */
    private void syncGroupSkills() {
        for (var caster : seats.values()) {
            var admitted = new LinkedHashSet<Integer>();
            if (caster.entity().isAlive() && !caster.entity().isSourceRespawning()) {
                for (int id : caster.entity().getSourceActiveUnitSkillIds()) {
                    if (SourceUnitSkillStats.isMatchDispatched(id)) admitted.add(id);
                }
            }
            var prior = activeGroupSkills.put(caster.pilotId(), admitted);
            if (prior == null) prior = Set.of();
            for (int id : prior) if (!admitted.contains(id)) dispatchGroupSkill(caster, id, false);
            for (int id : admitted) if (!prior.contains(id)) dispatchGroupSkill(caster, id, true);
        }
        for (var seat : seats.values()) {
            seat.entity().setSourceMatchSkillEffects(
                    this, List.copyOf(receivedGroupSkills.getOrDefault(seat.pilotId(), Map.of()).values()));
        }
    }

    private void dispatchGroupSkill(Seat caster, int id, boolean admitted) {
        var profile = SourceUnitSkillStats.profile(id);
        int scope = profile.recipient();
        int linked = profile.linkedSkillId();
        for (var target : seats.values()) {
            if (scope == 1 ? session.enemies(caster.pilotId(), target.pilotId())
                    : caster == target || !session.enemies(caster.pilotId(), target.pilotId())) continue;
            var effects = receivedGroupSkills.computeIfAbsent(target.pilotId(), ignored -> new LinkedHashMap<>());
            if (admitted) effects.putIfAbsent(id, new ReceivedSkill(id, false));
            else effects.remove(id);
            // 6D0641 compares the recipient with the original caster. The
            // group release removes the parent on teammates, and removes the
            // linked record separately within that caster's own effect bank.
            if (target != caster || linked == 0) continue;
            if (admitted) {
                effects.putIfAbsent(linked, new ReceivedSkill(linked, true));
            } else {
                effects.remove(linked);
                effects.remove(SourceUnitSkillStats.profile(linked).linkedSkillId());
            }
        }
    }

    /** Raw6 explicit dead selection bypasses the automatic7-second deadline,
     * after its own source2-second admission. Retain the synchronous HP fence. */
    protected final boolean completeSelectedGridRespawn(UUID pilot,SourceBattleLifeRuntime.Allocation allocation) {
        var seat=seats.get(pilot);
        if(!(this instanceof SourceGridMatchController grid) || seat==null || allocation==null
                || !seat.entity().isSourceRespawning() || pendingSpawns.containsKey(pilot))return false;
        pendingSpawns.put(pilot,new PendingSpawn(allocation,false));
        if(!seat.entity().completeSourceGridSelection(grid,session.authorityId(),seat.entity().getSourceRespawnSequence())){
            pendingSpawns.remove(pilot);return false;
        }
        return session.phase()==SourceBattleSession.Phase.RUNNING && seat.entity().isAlive() && !seat.entity().isSourceRespawning();
    }

    /** Synchronous entity reset fence: no one-tick full-HP exposure on a partial life. */
    public void onRespawnCompleted(UnitEntity entity) {
        var pilot = pilotFor(entity);
        var pending = pendingSpawns.remove(pilot);
        var participant = session.participant(pilot);
        if (session.phase() != SourceBattleSession.Phase.RUNNING || pending == null
                || participant == null || participant.deathSequence() != entity.getSourceRespawnSequence()) {
            close(); return;
        }
        String nextUnit = respawnUnitId(pilot, entity.getUnitId());
        if (nextUnit == null || UnitRegistry.getUnit(nextUnit) == null) { close(); return; }
        if (!nextUnit.equals(entity.getUnitId())) entity.setUnitId(nextUnit);
        entity.setHealth((float) (entity.getMaxHealth() * pending.allocation().hpRaw() / participant.unit().fullHpRaw()));
        // Teleport at the reset fence, since a ridden vehicle can still receive
        // positions between admission and the next entity death update.
        if (pending.atSeatAnchor() && entity.getControllingPassenger()!=null) {
            var seat=seats.get(pilot);
            entity.teleportTo(seat.anchor().x, seat.anchor().y, seat.anchor().z);
            entity.setYRot(seat.yaw());
            entity.setDeltaMovement(Vec3.ZERO);
        }
        entity.publishSourceBattleRespawnAnchor(this);
    }

    /** Mode-specific banks must not be flattened into a form-id union. */
    protected SourceBattleLifeRuntime.UnitCarrier activeFormCarrier(UUID pilot, String unitId,
            Map<String, SourceBattleLifeRuntime.UnitCarrier> knownForms) { return knownForms.get(unitId); }
    protected void observeActiveEntity(UUID pilot, UnitEntity entity, SourceBattleLifeRuntime.UnitCarrier unit) {}
    /** Causal accepted source-contact death, not a stale weapon-id inference.
     * Only rulesets with a different environment path need to consume this. */
    public void onSourceContactDestroyed(UnitEntity victim) {}
    /** Accepted lethal contact retains its actual source creator. Existing
     * origin-only modes keep their callback; leader scoring needs both IDs. */
    public void onSourceContactDestroyed(UnitEntity victim, UnitEntity attacker) {
        onSourceContactDestroyed(victim);
    }
    /** Synchronous reset fence permits a signed next-sortie profile before HP
     * is exposed, retaining the same entity/owner/death sequence. */
    protected String respawnUnitId(UUID pilot, String previousUnitId) { return previousUnitId; }

    private void settle() {
        if (settled) return;
        settled = true;
        pendingSpawns.clear();
        activeGroupSkills.clear();
        receivedGroupSkills.clear();
        disadvantagedPilots.clear();
        observedDisadvantage.clear();
        for (var seat : seats.values()) seat.entity().setSourceMatchCombatActive(this, false);
        discardOwnedProjectiles();
    }

    private void discardOwnedProjectiles() {
        for (var entity : level.getAllEntities()) {
            if (entity instanceof ArenaProjectileEntity projectile
                    && projectile.getOwner() instanceof UnitEntity owner && pilotFor(owner) != null) projectile.discard();
        }
    }

    @Override public void close() {
        if (session.phase() == SourceBattleSession.Phase.CLOSED) return;
        session.close();
        settle();
        discardOwnedProjectiles();
        for (var seat : seats.values()) { seat.entity().ejectPassengers(); seat.entity().discard(); }
        var matches = ACTIVE.get(level);
        if (matches != null) {
            matches.remove(session.authorityId());
            if (matches.isEmpty()) ACTIVE.remove(level);
        }
    }

    public static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var matches = ACTIVE.get(level);
            if (matches != null) for (var match : List.copyOf(matches.values())) {
                match.tick(); match.publishState();
            }
        }
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var matches = ACTIVE.get(level);
            if (matches != null) for (var match : List.copyOf(matches.values())) match.close();
        }
    }

    public SourceBattleSession session() { return session; }
}
