package dev.capsulearena.combat;

/**
 * Tag-mode carry reload of the original weapon system ({@code CUnitAttackFSM}
 * {@code +0xAFC..+0xB10}). One instance per unit for the whole battle: the
 * constructor at 0x6BC020..0x6BC056 runs once from unit creation (0x67F170), so
 * the state survives tags and respawns.
 * <ul>
 * <li>Arm (0x6B9213..0x6B928C): in tag mode ({@code CUnit+0x2F08}, game mode
 *     6), right after AttackBranch, when the selected weapon's special feature
 *     is one of {@link #armsCarry the four ids} and its slot holds ammo: the
 *     flag is set, the threshold becomes the weapon's reload threshold and the
 *     count the slot's ammo minus one. Counter and accumulator are kept.</li>
 * <li>Advance (0x6B6895..0x6B68FE): each standard-bank slot iteration that
 *     passes the reload gates increments the counter; every third one adds that
 *     slot's increment to the accumulator, and on reaching the threshold the
 *     count grows by one and flag, accumulator and threshold clear.</li>
 * <li>Threshold (0x6B6939..0x6B6982 and 0x6B69EB..0x6B6A32): in tag mode a
 *     standard slot whose weapon arms the carry reloads against the carry's
 *     threshold instead of its own.</li>
 * <li>Deck entry (0x665CC0 → 0x663E10): an entry is marked when a weapon of its
 *     base form, else of its transform form, has a special feature of kind
 *     0x13, 0x15 or 0x23; the first such slot (0–3) is the entry's {@code +0x604}.</li>
 * <li>Put back (0x666FEE, 0x6671E0..0x66724F): on a deck change, when the
 *     last tag request ({@code +0x2F14}, set only by 0x663970) named a marked
 *     entry, the new standard bank's slot {@code +0x604} takes the accumulator
 *     and the count as reload accumulator and ammo.</li>
 * </ul>
 */
public final class SourceTagCarryReload {
    private boolean armed;      // +0xB10
    private int counter;        // +0xAFC
    private float accumulator;  // +0xB00
    private float threshold;    // +0xB04
    private short count = 1;    // +0xB08, 0x6BC04F

    /** 0x6B922E..0x6B9248 and 0x6B6947..0x6B6967: ids 0xE682, 0xE686, 0xE68A, 0xE68F. */
    public static boolean armsCarry(int specialFeatureId) {
        return specialFeatureId == 0xE682 || specialFeatureId == 0xE686
                || specialFeatureId == 0xE68A || specialFeatureId == 0xE68F;
    }

    /** 0x663FC5..0x663FE5: kind byte {@code +0xCA} of the type-0x0C record. */
    public static boolean marksDeckEntry(int featureKind) {
        return featureKind == 0x13 || featureKind == 0x15 || featureKind == 0x23;
    }

    /** 0x6B9213..0x6B928C. {@code ammo} is the selected slot's signed ammo word. */
    public void arm(int specialFeatureId, float reloadThreshold, int ammo) {
        if (!armsCarry(specialFeatureId) || ammo <= 0) return;
        armed = true;
        threshold = reloadThreshold;
        count = (short) (ammo - 1);
    }

    /** 0x6B6895..0x6B68FE: one gated standard-slot iteration with its increment. */
    public void observe(float increment) {
        if (!armed) return;
        counter++;
        if (counter % 3 != 0) return;
        counter = 0;
        accumulator = accumulator + increment;
        if (threshold <= accumulator) {
            count++;
            armed = false;
            accumulator = 0f;
            threshold = 0f;
        }
    }

    /** {@code +0xB0C} for a standard slot in tag mode. */
    public float slotThreshold(int specialFeatureId, float ownThreshold) {
        return armsCarry(specialFeatureId) ? threshold : ownThreshold;
    }

    public boolean armed() { return armed; }
    public int counter() { return counter; }
    public float accumulator() { return accumulator; }
    public float threshold() { return threshold; }
    public short count() { return count; }
}
