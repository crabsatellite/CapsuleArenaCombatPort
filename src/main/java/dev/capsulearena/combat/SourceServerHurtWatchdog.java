package dev.capsulearena.combat;

/** Stateless current BattleServer486EE0 predicate. The server record+9/+30
 * has a different owner from the client unit+9D8 status/ANI. */
public final class SourceServerHurtWatchdog {
    /** Server ticks per second of the battle timeline. */
    private static final long TICKS_PER_SECOND = 20L;
    private SourceServerHurtWatchdog() {}
    /**
     * The watchdog's integer seconds. BattleServer486EE0 reads the server's own clock, which runs
     * with its battle timeline; here the battle timeline (cinematics, captures, hurt actions)
     * runs on server ticks, so the matching clock is the level's game time. Wall-clock seconds
     * kept running while a lagging server stretched a cinematic, and released its captured
     * victims (states 3/4, 10 s) before the final message (2026-11-21 full GameTest run).
     */
    public static int gameSeconds(long gameTime) { return (int)(gameTime / TICKS_PER_SECOND); }
    public static boolean restoresNormal(int state,int since,int now) {
        int limit=switch(state){case 2 -> 5;case 3,4 -> 10;case 5 -> 2;default -> -1;};
        return limit>=0 && dev.combatcontent.kernel.Elapsed32.exceeds(since,now,limit);
    }
}
