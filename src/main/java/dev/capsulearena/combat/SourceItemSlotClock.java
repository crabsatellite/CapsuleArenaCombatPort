package dev.capsulearena.combat;

/**
 * The combat item's slot in the original weapon system: slot 8 of
 * {@code CUnitAttackFSM}'s 200-byte slot array ({@code +0x88C} charge,
 * {@code +0x890} recharge accumulator, {@code +0x894} cooldown, {@code +0x898}
 * the item's use weapon). Values are in source updates.
 * <ul>
 * <li>Equip (0x692FD0, from the battle's unit setup 0x67EBF0): charge 1,
 *     recharge 0, cooldown 0. Respawn and tag do not touch it.</li>
 * <li>Update (6B6570's item block, skipped with the rest while Move is in
 *     Transform): the cooldown counts down to 0; while the charge is below 1
 *     the accumulator gains 1.0 and, on reaching the weapon's {@code +0x7E}
 *     (compared as integers), the charge grows by one (clamped to 0..1).</li>
 * <li>Ready: the item admissions test the cooldown (0x6BA6D0 {@code < 1},
 *     0x6AD680 {@code == 0}); the charge is not a gate there.</li>
 * <li>Consume (each item factory, e.g. 0x644F6C and 0x6A3BE1): the charge
 *     drops by one, clamped to 0..{@code +0x7C}, and the cooldown becomes the
 *     weapon's {@code +0x82}.</li>
 * </ul>
 */
public final class SourceItemSlotClock {
    private short charge;
    private float recharge;
    private short cooldown;

    /** 0x692FD0. */
    public void equip() {
        charge = 1;
        recharge = 0f;
        cooldown = 0;
    }

    /** One 6B6570 item-block update against the use weapon's {@code +0x7E}. */
    public void update(int reloadThresholdRaw) {
        cooldown--;
        if (cooldown < 0) cooldown = 0;
        if (charge >= 1) return;
        recharge = recharge + 1.0f;
        if ((int) (short) reloadThresholdRaw > (int) recharge) return;
        short next = (short) (charge + 1);
        charge = next;
        recharge = 0f;
        if (next < 0) charge = 0;
        else if (next > 1) charge = 1;
    }

    /** 0x6BA6D0: {@code (short)+0x894 < 1}. */
    public boolean ready() {
        return cooldown < 1;
    }

    /** An item factory: charge minus one within 0..{@code +0x7C}, cooldown {@code +0x82}. */
    public void consume(int ammoRaw, int cooldownRaw) {
        short next = (short) (charge - 1);
        if (next < 0) next = 0;
        else if (next > (short) ammoRaw) next = (short) ammoRaw;
        charge = next;
        cooldown = (short) cooldownRaw;
    }

    /** Saved state; an invalid triple is ignored and the equipped state kept. */
    public void restore(short savedCharge, float savedRecharge, short savedCooldown) {
        if (savedCharge < 0 || savedCooldown < 0 || !Float.isFinite(savedRecharge) || savedRecharge < 0) return;
        charge = savedCharge;
        recharge = savedRecharge;
        cooldown = savedCooldown;
    }

    public short charge() { return charge; }
    public float recharge() { return recharge; }
    public short cooldown() { return cooldown; }
}
