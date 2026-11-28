package dev.capsulearena.battle;

import net.minecraft.server.level.ServerLevel;
import java.util.UUID;

/** Team raw1/13 only. Not an item, personal, AI or arbitrary default mode. */
public final class SourceTimeMatchController extends SourceBattleMatchController {
    public SourceTimeMatchController(ServerLevel level, int mode, int duration, int joinedCount) {
        super(level, new SourceTimeMatchSession(UUID.randomUUID(), mode, duration, joinedCount));
    }
    @Override public SourceTimeMatchSession session() { return (SourceTimeMatchSession) super.session(); }
}
