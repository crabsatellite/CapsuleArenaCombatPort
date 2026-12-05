package dev.capsulearena.combat;

/**
 * One unit's charge shot: the key sampler's hold count (unit +0x2FFC) and the
 * Attack FSM's charging (+0xC34), shot-in-flight (+0xC35), stage (+0xC38),
 * stage count (+0xC3C) and block (+0xC40) fields, for a weapon that charges.
 *
 * <p>{@link #sample} is the sampler 0x672FD0 for key 9 in one update;
 * {@link #charge} is ChargingWeaponProc 0x6BA330, which Idle's update runs
 * after its attack head. The derived Ranged init 0x6B5CE0 fires the reached
 * stage ({@link #rangeInit}); the derived Ranged exit 0x6B5D30, Idle's init
 * 0x68F130, the weapon selection 0x6B9600 and Transform's init 0x6D8CE0
 * reset it as below.
 */
public final class SourceChargeShot {
    /** 0x672FD0: the charge is held from the 11th held update (+0x2FFC < 0xB before). */
    public static final int CHARGE_HELD_UPDATES = 11;

    /** The release edge is the shot's command (+0xDDB); the charge is held (+0xDDA). */
    public record Input(boolean releaseCommand, boolean chargeHeld) { }

    public enum Event { NONE, STARTED, STAGE_REACHED, STOPPED }

    /**
     * The presentation calls 0x6BA330 makes, in its order: the start effect of
     * the stage now charging (0x6B6340), the reached stage's one-time effect
     * (0x6B6470) and the removal of the start effect (0x6B5560).
     */
    public interface Presentation {
        Presentation NONE = new Presentation() {
            @Override public void start(SourceChargeWeapons.Stage stage) { }
            @Override public void reached(SourceChargeWeapons.Stage stage) { }
            @Override public void stop() { }
        };
        void start(SourceChargeWeapons.Stage stage);
        void reached(SourceChargeWeapons.Stage stage);
        void stop();
    }

    private boolean previousHeld;
    private int heldUpdates;
    private boolean charging;
    private boolean shotInFlight;
    private int stage;
    private int stageUpdates;
    private boolean blocked;
    private boolean pendingRelease;

    public void setPendingRelease(boolean pending) {
        this.pendingRelease = pending;
    }

    /**
     * 0x672FD0 for an unconfigured weapon, in one update. It starts charging
     * on the 11th held update. Until then, the stage resets unless a shot is
     * in flight (0x670080).
     */
    public Input sample(boolean held) {
        return sample(held, CHARGE_HELD_UPDATES);
    }

    public Input sample(boolean held, SourceChargeWeapons.Charge charge) {
        return sample(held, charge.holdStartUpdates());
    }

    private Input sample(boolean held, int holdStartUpdates) {
        boolean pressed = held && !previousHeld;
        boolean released = previousHeld && !held;
        previousHeld = held;
        boolean chargeHeld = false;
        if (held && !blocked) {
            heldUpdates++;
            if (pressed || heldUpdates < holdStartUpdates) resetUnlessInFlight();
            chargeHeld = heldUpdates >= holdStartUpdates;
        } else heldUpdates = 0;
        return new Input(released, chargeHeld);
    }

    /**
     * 0x6BA330 in one Idle update. A held charge with slot ammo starts at stage
     * 0; a release stops it but keeps the reached stage; while charging the
     * stage count grows by one each update and moves to the next stage once it
     * reaches the current stage's hold, up to the last stage. A slot without
     * stages (an invalid charge record) never charges.
     */
    public Event charge(boolean chargeHeld, SourceChargeWeapons.Charge charge, boolean slotHasAmmo) {
        return charge(chargeHeld, charge, slotHasAmmo, Presentation.NONE);
    }

    /**
     * {@link #charge(boolean, SourceChargeWeapons.Charge, boolean)} with its
     * presentation: the start shows stage 0's start effect; the release removes
     * it; a reached stage plays its one-time effect and, unless it is the last
     * stage, replaces the start effect with its own. The last stage keeps the
     * previous stage's start effect until the release.
     */
    public Event charge(boolean chargeHeld, SourceChargeWeapons.Charge charge, boolean slotHasAmmo,
                        Presentation presentation) {
        if (charge == null || charge.stages().isEmpty()) return Event.NONE;
        Event event = Event.NONE;
        if (!charging) {
            if (chargeHeld && slotHasAmmo) {
                charging = true;
                stage = 0;
                stageUpdates = 0;
                event = Event.STARTED;
                presentation.start(charge.stages().get(0));
            }
        } else if (!chargeHeld) {
            presentation.stop();
            charging = false;
            event = Event.STOPPED;
        }
        if (!charging) {
            stageUpdates = 0;
            return event;
        }
        stageUpdates++;
        if (charge.stages().get(stage).holdUpdates() <= stageUpdates && stage < charge.lastStage()) {
            stageUpdates = 0;
            stage++;
            event = Event.STAGE_REACHED;
            var reached = charge.stages().get(stage);
            presentation.reached(reached);
            if (stage < charge.lastStage()) {
                presentation.stop();
                presentation.start(reached);
            }
        }
        return event;
    }

    /** 0x6B5CE0: a charging weapon's shot is in flight and fires the reached stage. */
    public int rangeInit(boolean weaponCharges) {
        pendingRelease = false;
        if (weaponCharges) shotInFlight = true;
        return stage;
    }

    /** 0x6B5D30: every Ranged exit clears the shot, the stage, its count and the block. */
    public void rangeExit() {
        pendingRelease = false;
        shotInFlight = false;
        stage = 0;
        stageUpdates = 0;
        blocked = false;
    }

    /** 0x68F130 (Idle's init), 0x6B9600 (weapon selection) and 0x670080. */
    public void resetUnlessInFlight() {
        if (shotInFlight || pendingRelease) return;
        stage = 0;
        stageUpdates = 0;
        blocked = false;
    }

    /** 0x672FD0 on a non-charging slot clears held latch without emitting a release shot. */
    public void clearHeldOnNonChargeSlot() {
        previousHeld = false;
        heldUpdates = 0;
        pendingRelease = false;
    }

    /** 0x6B9600 ChangeWeapon clears active charge state and detach status immediately. */
    public void resetOnWeaponChange() {
        charging = false;
        shotInFlight = false;
        pendingRelease = false;
        stage = 0;
        stageUpdates = 0;
        blocked = false;
        previousHeld = false;
        heldUpdates = 0;
    }

    /** 0x6D8CE0: Transform's init blocks the charge and returns to stage 0. */
    public void transformInit() {
        block();
    }

    /** Attack +0xC40 = 1 and +0xC38 = 0, written by Transform's init 0x6D8CE0 and
     * by Move's Hurt (0x6DBD90) and Knockdown (0x6DC0E0) inits. */
    public void block() {
        blocked = true;
        pendingRelease = false;
        stage = 0;
    }

    /** Move's Hurt (0x6DBD90) and Knockdown (0x6DC0E0) inits block the charge and queue
     * Attack's Idle, whose init 0x68F130 runs in the same update (the unit dispatches
     * Attack after Move) and clears +0xC38, +0xC3C and +0xC40 unless a shot is in flight. */
    public void reactionInit() {
        block();
        resetUnlessInFlight();
    }

    /** HurtRelease 0x6D7E70 and KnockUpRelease 0x6D8040: +0xC40 = 0 and +0xC38 = 0. */
    public void reactionRelease() {
        blocked = false;
        pendingRelease = false;
        stage = 0;
    }

    public boolean charging() { return charging; }
    public int stage() { return stage; }
    public int stageUpdates() { return stageUpdates; }
    public boolean shotInFlight() { return shotInFlight; }
    public boolean blocked() { return blocked; }
}
