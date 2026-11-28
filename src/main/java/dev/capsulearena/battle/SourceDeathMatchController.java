package dev.capsulearena.battle;

import net.minecraft.server.level.ServerLevel;
import java.util.UUID;

/** Authenticated raw3/14 rules bound to the shared owned-world lifecycle. */
public final class SourceDeathMatchController extends SourceBattleMatchController {
    public SourceDeathMatchController(ServerLevel level, int modeRaw, int durationSeconds, int joinedCountRaw) {
        super(level, new SourceDeathMatchSession(UUID.randomUUID(), modeRaw, durationSeconds, joinedCountRaw));
    }
    @Override public SourceDeathMatchSession session() { return (SourceDeathMatchSession) super.session(); }
}
