package dev.capsulearena.battle;

import net.minecraft.server.level.ServerLevel;
import dev.capsulearena.combat.SourceAttackRandom;
import dev.capsulearena.entity.UnitEntity;
import java.util.*;

/** Raw9 scene bridge with explicit MC round RNG seed, NOT an original server
 * launch seed/cross-system schedule. No public room or original mark HUD claim. */
public final class SourceLeaderMatchController extends SourceBattleMatchController {
    private record Contact(int sequence, UUID killer) {}
    private final Map<UUID, Contact> contacts = new LinkedHashMap<>();
    public SourceLeaderMatchController(ServerLevel level, int duration, int occupied, int sourceSeed) {
        super(level, create(duration, occupied, sourceSeed));
    }
    private static SourceLeaderMatchSession create(int duration, int occupied, int seed) {
        var random = new SourceAttackRandom(seed);
        return new SourceLeaderMatchSession(UUID.randomUUID(), duration, occupied, () -> random.nextAttackScalar().rawValue());
    }
    @Override public SourceLeaderMatchSession session() { return (SourceLeaderMatchSession) super.session(); }
    public boolean tryTakeMark(UnitEntity actor) {
        var pilot = pilotFor(actor); var p = session().participant(pilot);
        if (p == null || entityFor(pilot) != actor || !eligibleItemActor(actor)) return false;
        var old = entityFor(session().leader(p.teamRaw()));
        if (old == null || !eligibleItemActor(old)) return false;
        session().observeHp(session().authorityId(), pilot,
                Math.round(Math.clamp((double) actor.getHealth() / actor.getMaxHealth(), 0, 1) * p.unit().fullHpRaw()));
        if (!session().takeMark(session().authorityId(), pilot)) return false;
        publishState(); return session().phase() == SourceBattleSession.Phase.RUNNING;
    }
    private static boolean eligibleItemActor(UnitEntity entity) {
        // Native state9=4 and previous1CDB cinematic flag reject transfer.
        // MC conservatively also excludes executing specials; exact native
        // producer interleaving remains distinct from this safe scene adapter.
        return entity.isAlive() && !entity.isSourceRespawning() && entity.isSourceMatchCombatActive()
                && entity.getCurrentSourceUnitStatus() != dev.capsulearena.combat.SourceUnitHurtState.SPECIAL_HURT
                && !dev.capsulearena.combat.AttackFSM.isSpecialState(entity.getAttackFSM().getCurrentState());
    }
    @Override public void onSourceContactDestroyed(UnitEntity victim, UnitEntity attacker) {
        var pilot = pilotFor(victim); var killer = pilotFor(attacker);
        if (pilot != null && killer != null && !victim.isAlive() && !victim.isSourceRespawning()
                && session().phase() == SourceBattleSession.Phase.RUNNING && session().enemies(pilot, killer))
            contacts.put(pilot, new Contact(victim.getSourceRespawnSequence() + 1, killer));
    }
    @Override protected void observeActiveEntity(UUID pilot, UnitEntity entity, SourceBattleLifeRuntime.UnitCarrier unit) {
        if (entity.isSourceRespawning()) {
            var contact = contacts.get(pilot); int sequence = entity.getSourceRespawnSequence();
            UUID killer = contact != null && contact.sequence() == sequence ? contact.killer() : null;
            if (session().death(session().authorityId(), pilot, sequence, killer, level().getGameTime())) contacts.remove(pilot);
        } else session().observeHp(session().authorityId(), pilot,
                Math.round(Math.clamp((double) entity.getHealth() / entity.getMaxHealth(), 0, 1) * unit.fullHpRaw()));
    }
    @Override protected void publishState() {
        if (session().phase() != SourceBattleSession.Phase.RUNNING) return;
        for (var change : session().drainMarkChanges()) {
            var entity = entityFor(change.choice().pilot()); var p = session().participant(change.choice().pilot());
            if (entity == null || p == null) { close(); return; }
            if (change.choice().healed() && entity.isAlive() && !entity.isSourceRespawning())
                entity.setHealth((float) (entity.getMaxHealth() * change.choice().hp() / p.unit().fullHpRaw()));
        }
        for (var pilot : session().pilotIds()) {
            var entity = entityFor(pilot); var p = session().participant(pilot);
            boolean leader = pilot.equals(session().leader(p.teamRaw()));
            if (entity != null && entity.isSourceLeader() != leader && !entity.setSourceLeader(leader)) { close(); return; }
        }
    }
    @Override public void close() { super.close(); contacts.clear(); }
}
