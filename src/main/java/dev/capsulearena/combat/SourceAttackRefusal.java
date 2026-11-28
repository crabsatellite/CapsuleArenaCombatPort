package dev.capsulearena.combat;

/**
 * The refusal sound of an ordinary attack command. The local player's input reaches
 * the attack head 0x6B8DE0 only from Idle's update 0x6BA6D0 ({@link #localCommand});
 * for a non-special weapon ({@code +0x69} != 2) AttackBranch 0x6B11F0 dispatches on
 * the range type ({@code +0x6A}) and each type routine first asks the attack FSM's
 * admission: {@code +0xAC} (0x6903B0) for types 2..7, {@code +0xB0} (0x6904F0)
 * for type 1. On refusal the local player's FSM plays a 2D sound (the engine
 * resource sounds {@code attackRefusalEmpty} at volume 1.0 and
 * {@code attackRefusalCooling} at 0.3, pan 0.5) through the shared four-sample bank; a weapon of hit type
 * ({@code +0x6B}) 2 takes a fresh sample, any other restarts the play id kept
 * from its previous refusal of the same kind. Ranged's update 0x6B6F00 plays the
 * same cooling sound at every press edge with a fresh sample and no admission
 * ({@link #rangedPressPlaysCooling}). The admission itself is decided elsewhere;
 * this only names the refusal.
 */
public final class SourceAttackRefusal {
    public static String emptyPath() { return dev.capsulearena.content.SourceEngineResources.get().sound("attackRefusalEmpty"); }
    public static String coolingPath() { return dev.capsulearena.content.SourceEngineResources.get().sound("attackRefusalCooling"); }
    public static final float EMPTY_GAIN = 1.0f;
    public static final float COOLING_GAIN = 0.3f;
    public static final float PAN = 0.5f;
    public static final int FRESH_SAMPLE_HIT_TYPE = 2;
    /** The hit type whose held attack key repeats the command (0x6BA6D0). */
    public static final int HELD_COMMAND_HIT_TYPE = 2;

    /** What the admission refuses with. */
    public enum Kind { NONE, EMPTY, COOLING }

    private SourceAttackRefusal() { }

    /**
     * @param attackStyleRaw   the weapon's {@code +0x69} (2 = special: no ordinary admission)
     * @param rangeTypeRaw     the weapon's {@code +0x6A}
     * @param magazine         whether the weapon has a magazine ({@code +0x7C} != 0)
     * @param ammo             rounds left (the slot's short {@code +0}; the item's charge)
     * @param cooling          whether the slot's cooldown ({@code +8}) is at least 1
     * @param itemSlot         whether the command fires slot 4 (the combat item)
     */
    public static Kind decide(int attackStyleRaw, int rangeTypeRaw, boolean magazine, int ammo,
                              boolean cooling, boolean itemSlot) {
        if (attackStyleRaw == 2) return Kind.NONE;
        if (rangeTypeRaw >= 2 && rangeTypeRaw <= 7) {
            // 0x6903B0: ammo above 0 and cooldown below 1 admit; empty is checked first.
            if (ammo < 1) return Kind.EMPTY;
            return cooling ? Kind.COOLING : Kind.NONE;
        }
        if (rangeTypeRaw == 1) {
            // 0x6904F0: outside slot 4, a magazine weapon below one round is refused; no cooldown check.
            return !itemSlot && magazine && ammo < 1 ? Kind.EMPTY : Kind.NONE;
        }
        return Kind.NONE;
    }

    /** Whether the refusal takes a fresh sample instead of restarting its kept play id. */
    public static boolean freshSample(int hitTypeRaw) { return hitTypeRaw == FRESH_SAMPLE_HIT_TYPE; }

    /**
     * Whether the local player's attack input issues a command. 0x672FD0 samples the key
     * as {@code +0xDCD} (the press edge, for a weapon whose {@code +0x90} is 0) and
     * {@code +0xDCE} (pressed or held); Idle's update 0x6BA6D0 calls the head for
     * {@code +0xDCD}, or for {@code +0xDCE} when the current weapon's hit type
     * ({@code +0x6B}) is 2. No other attack state's update calls the head.
     *
     * @param press      the request carries the key's press edge
     * @param hitTypeRaw the requested weapon's {@code +0x6B}
     */
    public static boolean localCommand(AttackState state, boolean press, int hitTypeRaw) {
        return state == AttackState.IDLE && (press || hitTypeRaw == HELD_COMMAND_HIT_TYPE);
    }

    /**
     * Whether the press plays Ranged's cooling sound. 0x6B6F00, the Ranged state's update,
     * plays {@code +0xBB0} (volume 0.3, pan 0.5, play id 0, result discarded) whenever
     * {@code +0xDCD} is set, whatever the weapon's ammo or cooldown; it never calls the head.
     */
    public static boolean rangedPressPlaysCooling(AttackState state, boolean press) {
        return press && state == AttackState.RANGE_ATTACK;
    }
}
