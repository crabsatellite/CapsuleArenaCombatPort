package dev.capsulearena.movement;

import dev.capsulearena.combat.AttackState;

/**
 * Attack +0xAE0: an attack begun in the air makes Jump's air entries keep the air state's
 * clock (+0xB8). SnipingInit 0x698B90, GuardStartInit 0x698E50 and FunnelShootingOutInit
 * 0x6B1A70 set it when Jump has no terrain contact (+0xBC) and the unit no object contact
 * (+0xD8C); terrain contact (the vertical integration 0x6D5240) and Ground's init 0x6D5900
 * clear it.
 *
 * <p>While it is set the air state's init 0x6D68A0 leaves +0xB4 and the clock alone (it zeroes
 * both otherwise), its exit 0x6D4A40 keeps +0xB6/+0xB7, and an entry without +0xB5 keeps them
 * too. Every way into Ground clears +0xB6/+0xB7 (the air exit without the latch, Ground's init
 * with it), Start's init and the hold's release clear +0xB4, and an entry with +0xB5 writes the
 * key gate itself, so the clock is the latch's one effect. Only the air states write the clock
 * (the init, a second jump and the held curve in 0x6D6490, the remote update 0x6D69C0); Ground,
 * Start and the landing leave it, so an air entry under the latch resumes the clock where the
 * last air state left it.</p>
 */
public final class SourceAirAttackJumpClock {
    private SourceAirAttackJumpClock() {}

    /** Whether entering {@code entered} sets the latch. */
    public static boolean latches(AttackState entered, boolean terrainContact, boolean objectContact) {
        if (terrainContact || objectContact) return false;
        return switch (entered) {
            case SNIPING, GUARD_START, FUNNEL_DEPLOY -> true;
            default -> false;
        };
    }
}
