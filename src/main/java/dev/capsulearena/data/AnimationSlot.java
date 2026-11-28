package dev.capsulearena.data;

/**
 * Animation slots matching original OBS (Object Behavior Script) action labels.
 * <p>
 * Each enum value corresponds to an OBS action name from the original game's
 * model files. The JSON unit definition maps these labels to .ani file IDs.
 * <p>
 * Naming convention follows the original original OBS labels:
 * <ul>
 *   <li>{@code wait_01} = idle pose</li>
 *   <li>{@code run_forward/backward/left/right} = walking directions</li>
 *   <li>{@code boost_*_01/02/03} = boost start/loop/end phases</li>
 *   <li>{@code atk01_*} = melee weapon (beam saber)</li>
 *   <li>{@code atk02_*} = ranged weapon (beam rifle)</li>
 *   <li>{@code atk03_*} = heavy weapon (bazooka)</li>
 *   <li>{@code atk0_*} = special combo attack</li>
 * </ul>
 */
public enum AnimationSlot {

    // ---- Idle / Wait ----
    WAIT_01("wait_01"),

    // ---- Running (walking) in four directions ----
    RUN_FORWARD("run_forward"),
    RUN_BACKWARD("run_backward"),
    RUN_LEFT("run_left"),
    RUN_RIGHT("run_right"),

    // ---- Boost movement: start(01), loop(02), end(03) x 4 directions ----
    BOOST_FORWARD_01("boost_forward_01"),
    BOOST_FORWARD_02("boost_forward_02"),
    BOOST_FORWARD_03("boost_forward_03"),
    BOOST_BACKWARD_01("boost_backward_01"),
    BOOST_BACKWARD_02("boost_backward_02"),
    BOOST_BACKWARD_03("boost_backward_03"),
    BOOST_LEFT_01("boost_left_01"),
    BOOST_LEFT_02("boost_left_02"),
    BOOST_LEFT_03("boost_left_03"),
    BOOST_RIGHT_01("boost_right_01"),
    BOOST_RIGHT_02("boost_right_02"),
    BOOST_RIGHT_03("boost_right_03"),

    // ---- Jump: start(01), loop(02), end(03) ----
    JUMP_01("jump_01"),
    JUMP_02("jump_02"),
    JUMP_03("jump_03"),

    // ---- Melee attacks (weapon slot 1, e.g., beam saber) ----
    ATK01_STAY1("atk01_stay1"),
    ATK01_STAY2("atk01_stay2"),
    ATK01_STAY3("atk01_stay3"),
    ATK01_DASH01("atk01_dash01"),
    ATK01_DASH02("atk01_dash02"),
    ATK01_DASH03("atk01_dash03"),

    // ---- Ranged attacks (weapon slot 2, e.g., beam rifle) ----
    ATK02_STAY("atk02_stay"),
    ATK02_DASH_FORWARD("atk02_dash_forward"),
    ATK02_DASH_BACKWARD("atk02_dash_backward"),
    ATK02_DASH_LEFT("atk02_dash_left"),
    ATK02_DASH_RIGHT("atk02_dash_right"),
    ATK02_RUN_FORWARD("atk02_run_forward"),
    ATK02_RUN_BACKWARD("atk02_run_backward"),
    ATK02_RUN_LEFT("atk02_run_left"),
    ATK02_RUN_RIGHT("atk02_run_right"),
    ATK02_JUMP("atk02_jump"),

    // ---- Heavy weapon attacks (weapon slot 3, e.g., bazooka) ----
    ATK03_STAY("atk03_stay"),
    ATK03_DASH_FORWARD("atk03_dash_forward"),
    ATK03_DASH_BACKWARD("atk03_dash_backward"),
    ATK03_DASH_LEFT("atk03_dash_left"),
    ATK03_DASH_RIGHT("atk03_dash_right"),
    ATK03_RUN_FORWARD("atk03_run_forward"),
    ATK03_RUN_BACKWARD("atk03_run_backward"),
    ATK03_RUN_LEFT("atk03_run_left"),
    ATK03_RUN_RIGHT("atk03_run_right"),
    ATK03_JUMP("atk03_jump"),

    // ---- Special combo (SP attack) ----
    ATK0_STAY01("atk0_stay01"),
    ATK0_STAY02("atk0_stay02"),
    ATK0_STAY03("atk0_stay03"),
    ATK0_DASH01("atk0_dash01"),
    ATK0_DASH02("atk0_dash02"),
    ATK0_DASH03("atk0_dash03"),

    // ---- Guard: start(01), loop(02), end(03) ----
    GUARD_01("guard_01"),
    GUARD_02("guard_02"),
    GUARD_03("guard_03"),

    // ---- Hurt reactions ----
    HURT_MELEE("hurt_melee"),
    HURT_SPECIAL("hurt_special"),

    // ---- Knockdown variants ----
    KNOCKDOWN("knockdown"),
    KNOCKDOWN_BACK("knockdown_back"),
    KNOCKDOWN_SPLASH("knockdown_splash"),

    // ---- Lifecycle ----
    WIN("win"),
    LOSE("lose"),

    // ---- Miscellaneous ----
    CHOICE_01("choice_01"),
    SWAP01("swap01"),
    ITEM_THROW("item_throw");

    private final String id;

    AnimationSlot(String id) {
        this.id = id;
    }

    /** OBS action label used as JSON key in unit definition files. */
    public String getId() {
        return id;
    }

    public static AnimationSlot fromId(String id) {
        for (AnimationSlot slot : values()) {
            if (slot.id.equals(id)) return slot;
        }
        return null;
    }
}
