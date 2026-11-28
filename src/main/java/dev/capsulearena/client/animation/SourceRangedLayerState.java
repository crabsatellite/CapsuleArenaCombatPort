package dev.capsulearena.client.animation;

import dev.capsulearena.movement.MovementState;

/** Common ordinary RangeInit slot boundary, not a replacement for every wrapper
 * caller. 694640 tests BoostDash before the jump member. C571F0 type3 selects
 * full when movement handle+400 is zero; WaitInit type1 clears that handle.
 * A later RUN/boost type2 or WAIT type1 only replaces the secondary slot while
 * the distinct ranged overlay exists. Full original CModel parity stays open. */
public final class SourceRangedLayerState {
    private int sequence = Integer.MIN_VALUE;
    private boolean secondaryReplaced;
    public record Snapshot(int sequence,boolean secondaryReplaced) { }
    public Snapshot snapshot(){return new Snapshot(sequence,secondaryReplaced);}
    public void restore(Snapshot value){
        if(value==null)throw new IllegalArgumentException("live ranged layer state required");
        sequence=value.sequence();secondaryReplaced=value.secondaryReplaced();
    }

    public static boolean overlayCommand(boolean admittedGrounded, MovementState admittedMovement) {
        return admittedGrounded || admittedMovement == MovementState.BOOST_DASH;
    }

    public static boolean overlayCommand(boolean admittedGrounded,MovementState admittedMovement,int jumpState){
        if(admittedMovement==MovementState.BOOST_DASH)return true;
        if(jumpState==dev.capsulearena.movement.SourceJumpActionRuntime.JUMP)return false;
        return overlayCommand(admittedGrounded,admittedMovement);
    }

    public boolean observe(int actionSequence, MovementState admittedMovement, String liveMovementAction) {
        if (sequence != actionSequence) {
            sequence = actionSequence;
            secondaryReplaced = hasMovementHandle(admittedMovement);
        }
        // At stationary admission both raw slots take the attack. Until a real
        // locomotion command arrives, do not substitute wait_01 for its legs.
        if (!"wait_01".equals(liveMovementAction)) secondaryReplaced = true;
        return secondaryReplaced;
    }

    private static boolean hasMovementHandle(MovementState state) {
        return switch (state) {
            case RUN, BOOST_START, BOOST_DASH, BOOST_END,
                 THRUST_START, THRUST_DASH, THRUST_END -> true;
            default -> false;
        };
    }

    public void clear() { sequence = Integer.MIN_VALUE; secondaryReplaced = false; }
}
