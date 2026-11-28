package dev.capsulearena.combat;

import java.util.*;

/** Ordinary source point cursor, retaining1/7/8 modes and ordinals. The
 * historical class name does not authorize aliasing secondary as damage. */
public final class SourcePrimaryAttackCursor {
    private final SourceActionTiming.Plan plan;
    private int sourceUpdate, nextMessage;
    private boolean cancelled;
    public SourcePrimaryAttackCursor(SourceActionTiming.Plan plan) {
        if (!eligible(plan)) throw new IllegalArgumentException("missing ordinary source action plan");
        this.plan = plan;
    }
    public static boolean eligible(SourceActionTiming.Plan plan) {
        // The source declaration is checked by the caller. Its point can be
        // outside the ANI terminal domain, yielding a legitimate empty plan.
        return plan != null;
    }
    public List<SourceActionTiming.Message> advanceMinecraftTick() {
        return advanceSourceUpdates(3);
    }
    public List<SourceActionTiming.Message> advanceSourceUpdate() {
        return advanceSourceUpdates(1);
    }
    public List<SourceActionTiming.Message> advanceSourceUpdateWithMovement() {
        return advanceSourceUpdates(1,true);
    }
    /** The actual live/MODEL owner's receipts, never a parallel plan prediction. */
    public List<SourceActionTiming.Message> consumeModelReceipt(SourceOwnerAxisMotionCursor.Receipt receipt){
        return consumeModelReceipt(receipt,false);
    }
    List<SourceActionTiming.Message> consumeModelReceipt(SourceOwnerAxisMotionCursor.Receipt receipt,boolean movement){
        if(cancelled)return List.of();
        if(receipt.sourceUpdate()!=sourceUpdate+1)throw new IllegalStateException("owner receipt skipped/repeated an action update");
        sourceUpdate=receipt.sourceUpdate();
        return receipt.messages().stream().filter(m->isOwnedMessage(m.value(),movement)).toList();
    }
    private List<SourceActionTiming.Message> advanceSourceUpdates(int count) {
        return advanceSourceUpdates(count,false);
    }
    private List<SourceActionTiming.Message> advanceSourceUpdates(int count,boolean movement) {
        if (cancelled) return List.of();
        sourceUpdate = Math.min(plan.terminalSourceUpdate(), sourceUpdate + count);
        var result = new ArrayList<SourceActionTiming.Message>();
        while (nextMessage < plan.messages().size() && plan.messages().get(nextMessage).sourceUpdate() <= sourceUpdate) {
            var message = plan.messages().get(nextMessage++);
            if (isOwnedMessage(message.value(),movement)) result.add(message);
        }
        return List.copyOf(result);
    }
    private static boolean isOwnedMessage(int value, boolean movement) {
        return value==1 || value==7 || value==8 || movement && value==3;
    }

    /** C59700/ThisEvent finishes this model update before the matching
     * 6B41A0 receipt reads current pose/position and consumes1/7/8. Three source
     * updates in one MC tick are not permission to apply future movement first.
     * The epoch guard also prevents a callback from advancing a replaced action. */
    public void advanceMinecraftTick(SourceOwnerAxisMotionCursor modelClock,
            java.util.function.Consumer<SourceOwnerAxisMotionCursor.Receipt> applyModelUpdate,
            java.util.function.Consumer<SourceActionTiming.Message> dispatch,
            java.util.function.BooleanSupplier currentEpoch) {
        Objects.requireNonNull(modelClock);Objects.requireNonNull(applyModelUpdate);
        Objects.requireNonNull(dispatch);Objects.requireNonNull(currentEpoch);
        for(int update=0;update<3&&!cancelled&&currentEpoch.getAsBoolean();update++) {
            if(sourceUpdate!=(modelClock.receiptOwnsMessages()?modelClock.sourceUpdate():Math.min(modelClock.sourceUpdate(),plan.terminalSourceUpdate())))
                throw new IllegalStateException("ordinary model/message source clocks diverged");
            var receipt=modelClock.advanceSourceUpdateReceipt();
            applyModelUpdate.accept(receipt);
            if(cancelled||!currentEpoch.getAsBoolean())return;
            for(var message:modelClock.receiptOwnsMessages()?consumeModelReceipt(receipt):advanceSourceUpdate()) {
                if(cancelled||!currentEpoch.getAsBoolean())return;
                dispatch.accept(message);
            }
        }
    }
    public void cancel() { cancelled = true; }
    public int sourceUpdate() { return sourceUpdate; }
    public boolean cancelled() { return cancelled; }
}
