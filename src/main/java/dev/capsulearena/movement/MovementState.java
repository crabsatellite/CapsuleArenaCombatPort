package dev.capsulearena.movement;

/**
 * Enumeration of all CUnitMoveFSM movement states, ported from the original's state transition table.
 *
 * <p>State IDs match the original original enum from {@code CUnitMoveFSM::InitEnumNames()} at
 * 0x00E1B760 (chunk_057.c).6D7030 is the bounded explicit command router;
 * BE3920/BE38A0 own queued Init/Update lifecycle.6DC800 processes ANI/VFX events.
 *
 * <p>Full original enum (20 entries, 0x00-0x13):
 * <pre>
 *   0x00 Unknown     0x01 Wait        0x02 Run
 *   0x03 BoostStart  0x04 BoostDash   0x05 BoostEnd
 *   0x06 ThrustStart 0x07 ThrustDash  0x08 ThrustEnd
 *   0x09 Stop        0x0A Transform   0x0B Hurt
 *   0x0C Knockdown   0x0D KnockUp     0x0E SuperBoost
 *   0x0F Death       0x10 TagWait     0x11 Appear
 *   0x12 Burrow      0x13 Hide
 * </pre>
 *
 * <p>Reference: {@code client/chunk_057.c} address 0x00E1B760,
 * {@code client/chunk_014.c} addresses 0x006D9910 - 0x006DFAD0,
 * state transition constants from {@code MC-IMPLEMENTATION-REFERENCE.md} section 1.1.
 */
public enum MovementState {

    // =========================================================================
    // Core states (matching original enum IDs 0x00 - 0x13)
    // =========================================================================

    /**
     * ID 0x00 -- Uninitialized/unknown state.
     * original uses this as the default pre-init state before the FSM enters WAIT.
     * Distinct from WAIT (0x01) to detect uninitialized FSM instances.
     */
    UNKNOWN(0x00) {
        @Override
        public String animationName() { return "wait_01"; }

        @Override
        public boolean canTransitionTo(MovementState target) { return true; }

        @Override
        public String getAnimationSuffix() { return "unknown"; }
    },

    /**
     * ID 0x01 -- Idle/wait state.
     * Entry plays {@code wait_01} on the ground, or {@code jump_02} when airborne.
     * Init: FUN_006da740 (WaitInit). Update: FUN_006de3e0 (WaitUpdate).
     */
    WAIT(0x01) {
        @Override
        public String animationName() { return "wait_01"; }

        @Override
        public boolean isGrounded() { return true; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case RUN, BOOST_START, BOOST_DASH, THRUST_START, DASH,
                     TRANSFORM, HURT, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "wait"; }
    },

    /**
     * ID 0x02 -- 8-directional ground movement.
     * Plays {@code run_forward}, {@code run_backward}, {@code run_left}, {@code run_right}.
     * Init: (inlined). Update: FUN_006de800 (RunUpdate).
     */
    RUN(0x02) {
        @Override
        public String animationName() { return "run_forward"; }

        @Override
        public boolean isGrounded() { return true; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, BOOST_START, BOOST_DASH, THRUST_START, DASH,
                     TRANSFORM, HURT, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "run"; }
    },

    /**
     * ID 0x03 -- Thruster boost start phase (burst animation).
     * Plays {@code boost_*_01}. Transitions to BOOST_DASH when animation ends.
     * Init: FUN_006da9a0 (BoostInit). Phase 1 of the 3-phase boost system.
     */
    BOOST_START(0x03) {
        @Override
        public String animationName() { return "boost_forward_01"; }

        @Override
        public float boostEnergyRequired() { return 10.0f; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case BOOST_DASH, BOOST_END, HURT, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "boost_start"; }
    },

    /**
     * ID 0x04 -- Thruster boost dash (sustain/loop phase).
     * Ground velocity: {@code vel = vel * 0.6 + liveHeadingInput}
     * (FUN_006df7b9, three 60 Hz source updates per Minecraft tick).
     * FUN_006d9f40 is the knockdown callback, not this state's update.
     * Plays {@code boost_*_02}. Transitions to BOOST_END on release or energy depletion.
     * Update: FUN_006df560 (BoostDashUpdate).
     */
    BOOST_DASH(0x04) {
        @Override
        public String animationName() { return "boost_forward_02"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, BOOST_END, THRUST_START, THRUST_DASH,
                     TRANSFORM, HURT, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "boost_dash"; }
    },

    /**
     * ID 0x05 -- Deceleration phase after boost ends.
     * Applies terrain friction without entry-direction acceleration.
     * Plays {@code boost_*_03} animations.
     * Init: FUN_006db1c0 (BoostEndInit). Update: FUN_006d9910
     * (vtable +0x44); matching ANI completion returns to the wait state.
     */
    BOOST_END(0x05) {
        @Override
        public String animationName() { return "boost_forward_03"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, RUN, BOOST_START, BOOST_DASH, DASH,
                     HURT, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "boost_end"; }
    },

    /**
     * ID 0x06 -- Lateral side-thrust start (initiation burst).
     * Entry6DB630/update6D9A70. Command4 requires>=15; entryP2 usesBA4.
     */
    THRUST_START(0x06) {
        @Override
        public String animationName() { return "boost_right_01"; }

        @Override
        public float boostEnergyRequired() { return 15.0f; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case THRUST_DASH, HURT, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "thrust_start"; }
    },

    /**
     * ID 0x07 -- Lateral side-thrust dash (deceleration/sustain).
     * Entry6DB7C0/update6D8FE0: exactly20 quick-speed recurrence updates.
     */
    THRUST_DASH(0x07) {
        @Override
        public String animationName() { return "boost_right_02"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case THRUST_END, HURT, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "thrust_dash"; }
    },

    /**
     * ID 0x08 -- Lateral side-thrust end (recovery).
     * Entry6DBA20/update6D9910: side end ANI and terrain friction.
     */
    THRUST_END(0x08) {
        @Override
        public String animationName() { return "boost_right_03"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, RUN, HURT, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "thrust_end"; }
    },

    /**
     * ID 0x09 -- Stop/transition state (original "Stop").
     * The enum name is legacy: current-client transforms release directly to
     * WAIT. Shooting-out uses this STOP to remove acceleration, not momentum.
     */
    TRANSFORM_RECOVERY(0x09) {
        @Override
        public String animationName() { return "wait_01"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, RUN, HURT, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "stop"; }
    },

    /**
     * ID 0x0A -- MA-MS mode transformation.
     * Plays {@code change_ma} (MS to MA) or {@code change_ms} (MA to MS).
     * Init: FUN_006dbb90 (TransformInit). Update: FUN_006d9ad0 (TransformUpdate_Flight).
     */
    TRANSFORM(0x0A) {
        @Override
        public String animationName() { return "change_ms"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case TRANSFORM_RECOVERY, WAIT, HURT, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "transform"; }
    },

    /**
     * ID 0x0B -- Knockback/flinch (hurt) state.
     * Velocity applied as: {@code vel = vel * 0.6 + kbDir * kbSpeed}
     * (from HurtInit at 0x006DBD90, field +0x1C8 = knockback speed).
     * Update: FUN_006d9d50 (HurtUpdate) -- checks input for recovery cancel.
     */
    HURT(0x0B) {
        @Override
        public String animationName() { return "hurt"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, RUN, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "hurt"; }
    },

    /**
     * ID 0x0C -- Full knockdown state.
     * Velocity: {@code vel = vel * 0.6 + kbDir * kbSpeed * 3.0} (3x multiplier vs HURT).
     * Animation: {@code knockdown_back} if dot(facing, kbDir) >= 0.3, else {@code knockdown}.
     * Pauses the actual clip at MESSAGE(4), then holds at most 120 source updates.
     * Init: FUN_006dc0e0 (KnockdownInit).
     */
    KNOCKDOWN(0x0C) {
        @Override
        public String animationName() { return "knockdown"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case KNOCK_UP, KNOCKDOWN_RECOVERY, WAIT, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "knockdown"; }
    },

    /**
     * ID 0x0D -- Native "KnockUp": stand back up, resuming the SAME KO ANI.
     * 6D7FF0 writes rate one; 6DA420 waits for matching completion. The old
     * aerial-launch interpretation of this enum name was incorrect.
     */
    KNOCK_UP(0x0D) {
        @Override
        public String animationName() { return "knockdown"; }

        @Override
        public boolean isAirborne() { return false; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case KNOCKDOWN, KNOCKDOWN_RECOVERY, WAIT, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "knock_up"; }
    },

    /**
     * ID 0x0E -- SuperBoost: the drag toward an attacker requested by message
     * 0x1E (status Feature 33). Init 0x6DD010 plays jump_02; update 0x6D8860
     * moves without the boost gauge.
     */
    SUPER_BOOST(0x0E) {
        @Override
        public String animationName() { return "jump_02"; }

        @Override
        public float boostEnergyRequired() { return 10.0f; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, BOOST_END, HURT, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "super_boost"; }
    },

    /**
     * ID 0x0F -- Unit destroyed (death state).
     * Terminal state. No transitions out.
     */
    DEATH(0x0F) {
        @Override
        public String animationName() { return "death"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            // Death is a terminal state -- only WAIT (respawn) can follow
            return target == WAIT;
        }

        @Override
        public String getAnimationSuffix() { return "death"; }
    },

    /**
     * ID 0x10 -- Waiting to tag in (tag battle mode).
     * Unit is off-screen waiting for the active unit to be defeated or swapped.
     */
    TAG_WAIT(0x10) {
        @Override
        public String animationName() { return "wait_01"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, APPEAR, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "tag_wait"; }
    },

    /**
     * ID 0x11 -- Spawning/appearing animation.
     * Played when a unit first enters the battlefield or tags in.
     */
    APPEAR(0x11) {
        @Override
        public String animationName() { return "appear"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, RUN, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "appear"; }
    },

    /**
     * ID 0x12 -- Underground/burrowed state.
     * Unit is beneath the terrain surface.
     */
    BURROW(0x12) {
        @Override
        public String animationName() { return "burrow"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, APPEAR, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "burrow"; }
    },

    /**
     * ID 0x13 -- Hidden/invisible state.
     * Unit is not visible to opponents.
     */
    HIDE(0x13) {
        @Override
        public String animationName() { return "hide"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, APPEAR, HURT, KNOCKDOWN, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "hide"; }
    },

    /**
     * ID 0x14 (20) -- Quick step/dodge. Higher energy cost than boost.
     * Lateral quick movement with brief invincibility frames in the original.
     *
     * <p>original does not have a separate DASH entry in the CUnitMoveFSM enum
     * (chunk_057). The original ID 6 collides with THRUST_START (0x06).
     * Retained for legacy serialized ids/API compatibility only. New physical
     * Q/E input queues the actual source state6, not this fabricated state.
     */
    DASH(0x14) {
        @Override
        public String animationName() { return "boost_forward_01"; }

        @Override
        public float boostEnergyRequired() { return 15.0f; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, RUN, BOOST_END, HURT, KNOCKDOWN, KNOCK_UP, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "dash"; }
    },

    /**
     * ID 12 -- Getting up after full knockdown.
     * Velocity damping applied with recovery over time.
     * Update: FUN_006da420 (post-knockdown recovery with velocity damping).
     *
     * <p>Note: KNOCKDOWN_RECOVERY uses the old FSM dispatch ID 12; it is not
     * part of the chunk_057 enum but is a sub-state of the knockdown system.
     */
    KNOCKDOWN_RECOVERY(0x15) {
        @Override
        public String animationName() { return "knockdown"; }

        @Override
        public boolean canTransitionTo(MovementState target) {
            return switch (target) {
                case WAIT, RUN, HURT, DEATH -> true;
                default -> false;
            };
        }

        @Override
        public String getAnimationSuffix() { return "knockdown_recovery"; }
    };

    // =========================================================================
    // Fields and constructor
    // =========================================================================

    /** original state transition ID matching the vtable dispatch index. */
    private final int stateId;

    MovementState(int stateId) {
        this.stateId = stateId;
    }

    // =========================================================================
    // Abstract and default methods
    // =========================================================================

    /**
     * Returns the primary OBS animation label for this state.
     * For directional states (RUN, BOOST), the caller appends a directional
     * suffix (e.g., "_forward", "_backward") based on {@link InputState} input.
     *
     * <p>Known original animation names (from section 1.10):
     * {@code wait_01, jump_02, run_forward, run_backward, run_left, run_right,
     * boost_forward_01/02/03, boost_backward_01/02/03,
     * boost_left_01/02/03, boost_right_01/02/03,
     * change_ma, change_ms, knockdown, knockdown_back}
     */
    public abstract String animationName();

    /**
     * Returns whether a transition from this state to {@code target} is allowed
     * per the original CUnitMoveFSM transition rules.
     *
     * @param target the state to transition into
     * @return true if the transition is permitted
     */
    public abstract boolean canTransitionTo(MovementState target);

    /**
     * Returns a short suffix string identifying this state for animation lookups.
     * Used by the animation system to resolve state-specific animation variants.
     */
    public abstract String getAnimationSuffix();

    /**
     * Minimum boost energy required to enter this state, in the original boost units.
     * 0.0 means no energy requirement (free to enter).
     * Thresholds from section 1.6: BOOST = 10.0, DASH = 15.0.
     */
    public float boostEnergyRequired() {
        return 0.0f;
    }

    /**
     * Whether this state is primarily airborne (unit leaves ground geometry).
     * In the original, BOOST can be both ground and airborne depending on capability flags.
     */
    public boolean isAirborne() {
        return false;
    }

    /**
     * Whether this state expects ground contact.
     * Default false; overridden by WAIT and RUN.
     */
    public boolean isGrounded() {
        return false;
    }

    // =========================================================================
    // Utility
    // =========================================================================

    /** The numeric state ID used by the original vtable dispatch. */
    public int getStateId() {
        return stateId;
    }

    /**
     * Look up a state by its original numeric ID.
     *
     * @param id the state ID
     * @return the matching state, or {@code WAIT} if the ID is unknown
     */
    public static MovementState fromId(int id) {
        for (MovementState state : values()) {
            if (state.stateId == id) return state;
        }
        return UNKNOWN; // unrecognized IDs default to uninitialized state
    }

    // =========================================================================
    // Legacy ID mapping
    // =========================================================================

    /** Original6DD980 record identity; port-only states have no source member. */
    public Integer sourceMemberOffset(){return stateId>=1&&stateId<=0x13?0x20+(stateId-1)*0x14:null;}

    /** @deprecated Use fromId for MC ids or sourceMemberOffset for raw source
     * identity. The early port's shifted/"closest state" aliases were not original
     * states and are no longer produced or guessed here. */
    @Deprecated(forRemoval=true)
    public static MovementState fromLegacyId(int legacyId) {
        return fromId(legacyId);
    }

    /** @deprecated Identity-preserving MC id only. Never collapse a source
     * state into a guessed nearby state; use sourceMemberOffset for source calls. */
    @Deprecated(forRemoval=true)
    public int toLegacyId() {
        return stateId;
    }
}
