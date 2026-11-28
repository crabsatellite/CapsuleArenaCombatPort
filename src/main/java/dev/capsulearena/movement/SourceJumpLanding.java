package dev.capsulearena.movement;

/**
 * Ground contact of the unit's jump controller ({@code CUnit+0x9D4}, vtable
 * 0xE748EC) while it is in its airborne state 3.
 *
 * <p>The state 3 update 0x6D6490 passes the held jump key to 0x6D5BB0, which on
 * contact calls 0x6D44B0 with it. A held key (1) leaves the controller in state
 * 3. A released key (0) runs {@link #releasedContact}. Requests made through
 * 0xBE3920 replace any earlier pending request; the dispatcher 0xBE38A0 runs
 * exit, init and update of the requested state in its next call.
 *
 * <p>State 4 ({@code +0x5C}) is the landing: its init 0x6D6CD0/0x6D6AC0 plays
 * {@code jump_03} (no loop, rate {@code CUnit+0xC18 + CUnit+0xC1C}, command 2)
 * and its update 0x6D58A0 requests state 1 on the first status-1 animation
 * receipt of the update, whatever its handle ({@code +0xCC} is always 0 there).
 */
public final class SourceJumpLanding {
    private SourceJumpLanding() {}

    public enum Outcome {
        /** No request: the controller stays in state 3 and decides on its next contact. */
        STAY,
        /** State 1 ({@code +0x20}) without a landing action. */
        GROUND,
        /** State 4 ({@code +0x5C}), the landing action. */
        LANDING,
        /** An input is not known, so the decision cannot be made. */
        UNKNOWN
    }

    /**
     * Move {@code +0x29C}, written only by the Move state inits (registry 0x6DD980,
     * vtable 0xE75904). Wait 0x6DA740, Run 0x6D77F0, Stop 0x6D6FA0 and SuperBoost
     * 0x6DD010 write 1. BoostStart 0x6DA9A0, BoostDash 0x6DF480, BoostEnd 0x6DB1C0,
     * ThrustStart 0x6DB630, ThrustDash 0x6DB7C0, ThrustEnd 0x6DBA20, Appear 0x6DD330,
     * Burrow 0x6DD410 and Hide 0x6DD4F0 write 1, then 0 when UnitSpec {@code +0x131}
     * is 1. Transform (0x6D8CC0, 0x6DBB90), Knockdown 0x6DC0E0 and KnockUp 0x6D7FF0
     * write 0. Hurt 0x6DBD90 skips its write for two Attack states, and Death and
     * TagWait do not write, so an earlier init's value remains: {@code null}.
     *
     * @param executedMoveState the source id of the Move state whose init ran last
     */
    public static Boolean moveContactFlag(int executedMoveState, int transformIndexRaw) {
        return switch (executedMoveState) {
            case 0x01, 0x02, 0x09, 0x0E -> Boolean.TRUE;
            case 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x11, 0x12, 0x13 -> transformIndexRaw != 1;
            case 0x0A, 0x0C, 0x0D -> Boolean.FALSE;
            default -> null;
        };
    }

    /**
     * 0x6D44B0 with a released jump key. Move {@code +0x29C} and Attack
     * {@code +0xB38} are checked first and end the call when 0. Move states
     * 3..8 and 10 (pending first, 0xBE38F0) request state 1. The released key has
     * cleared {@code CUnit+0xDCC} (0x672E40), so the contact branch follows: it
     * requests state 4 unless terrain {@code +0xD48} has bit 0x400.
     *
     * @param moveContactFlag Move {@code +0x29C}, or {@code null} when not known
     * @param attackContactFlag Attack {@code +0xB38}, or {@code null} when not known
     * @param effectiveMoveState the source id of the pending, else current, Move state
     * @param terrainFlags {@code +0xD48}, or {@code null} when not known
     */
    public static Outcome releasedContact(Boolean moveContactFlag, Boolean attackContactFlag,
                                          int effectiveMoveState, Integer terrainFlags) {
        if (Boolean.FALSE.equals(moveContactFlag) || Boolean.FALSE.equals(attackContactFlag)) return Outcome.STAY;
        if (moveContactFlag == null || attackContactFlag == null) return Outcome.UNKNOWN;
        // Source ids end at 0x13; a later id is a port-only state with no native entry.
        if (effectiveMoveState < 0x01 || effectiveMoveState > 0x13) return Outcome.UNKNOWN;
        if (effectiveMoveState >= 0x03 && effectiveMoveState <= 0x08 || effectiveMoveState == 0x0A)
            return Outcome.GROUND;
        if (terrainFlags == null) return Outcome.UNKNOWN;
        return (terrainFlags & 0x400) != 0 ? Outcome.STAY : Outcome.LANDING;
    }
}
