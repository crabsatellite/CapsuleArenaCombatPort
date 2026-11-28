package dev.capsulearena.battle;

import net.minecraft.server.level.ServerLevel;
import dev.capsulearena.entity.UnitEntity;
import java.util.*;

/** Personal scene adapter. Every distinct declared pilot is an opponent;
 * original target packets/maps/rewards remain a separate reverse/differential lane. */
public final class SourcePersonalMatchController extends SourceBattleMatchController {
    private record Contact(int sequence, UUID creator) {}
    private final Map<UUID, Contact> contacts = new HashMap<>();
    public SourcePersonalMatchController(ServerLevel level, int duration, int occupied) {
        super(level, new SourcePersonalMatchSession(UUID.randomUUID(), duration, occupied));
    }
    @Override public SourcePersonalMatchSession session() { return (SourcePersonalMatchSession) super.session(); }
    @Override public void onSourceContactDestroyed(UnitEntity victim, UnitEntity attacker) {
        var v = pilotFor(victim); var a = pilotFor(attacker);
        if (!victim.isAlive() && !victim.isSourceRespawning() && session().phase() == SourceBattleSession.Phase.RUNNING
                && session().enemies(v, a)) contacts.put(v, new Contact(victim.getSourceRespawnSequence() + 1, a));
    }
    @Override protected void observeActiveEntity(UUID pilot, UnitEntity entity, SourceBattleLifeRuntime.UnitCarrier unit) {
        if (!entity.isSourceRespawning()) return;
        var contact = contacts.get(pilot); int sequence = entity.getSourceRespawnSequence();
        UUID creator = contact != null && contact.sequence == sequence ? contact.creator : null;
        if (session().death(session().authorityId(), pilot, sequence, creator)) contacts.remove(pilot);
    }
    @Override public void close() { super.close(); contacts.clear(); }
}
