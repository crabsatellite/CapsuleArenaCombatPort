package dev.capsulearena.test;

/**
 * Notices a frozen client from its game time. A frozen client runs no ticks; when it resumes it
 * applies the server's time and jumps by the ticks it missed. A client test case whose window
 * the client missed cannot be judged on what the client drew, so the case is repeated.
 */
final class ClientStallObserver {
    /** One second of server ticks: ordinary time corrections stay far below it. */
    private static final long STALL_TICKS = 20;
    private long lastGameTime = Long.MIN_VALUE;
    private boolean stalled;

    /** Call once per client tick of the case. */
    void observe(long gameTime) {
        if (lastGameTime != Long.MIN_VALUE && gameTime - lastGameTime > STALL_TICKS) stalled = true;
        lastGameTime = gameTime;
    }

    /** Call when a case starts. */
    void reset(long gameTime) {
        stalled = false;
        lastGameTime = gameTime;
    }

    boolean stalled() {
        return stalled;
    }
}
