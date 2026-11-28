package dev.capsulearena.client.render;

/** Previous-update CNode +10 matrices belong to one live CModel, not one active clip.
 * Forward parent references consume this snapshot in serialized update order.
 * Parking never clears it; a new asset instance gets a new owner from the model bank. */
public final class SourceModelNodeHistory {
    public enum Origin { SERIALIZED_MODEL_LOAD, ANIMATION_EVALUATION, WORLD_ONLY }
    private final dev.combatcontent.kernel.ModelPoseHistory state=new dev.combatcontent.kernel.ModelPoseHistory();
    public long revisions() { return state.revisions(); }
    public Origin origin() { return state.origin()==null?null:switch(state.origin()) {
        case LOAD_REFERENCE -> Origin.SERIALIZED_MODEL_LOAD;
        case EVALUATION -> Origin.ANIMATION_EVALUATION;
        case WORLD_ONLY -> Origin.WORLD_ONLY;
    }; }
    public boolean present() { return state.present(); }
    public float[][] copyWorld() { return state.copyWorld(); }
    public float[][] copySourceSqt() { return state.copySqt(); }
    /** C133A0 copies serialized WorldTM and S/Q/T without running an ANI.
     * This is a new-generation seed, never a reset/park/recovery operation.
     * Preserve literal float bits, including signed zero and NaN payloads. */
    public void seedLoadedPose(float[][] matrices, float[][] sqt) {
        state.seed(matrices,sqt);
    }
    /** BF27B0: empty slots do not blend; control1 on the same ANI is not a
     * new play. This does not implement parked raw-slot clocks/OBS cursors. */
    public float[][] snapshotForAnimationPlay(Object next, boolean retainSame) {
        return state.snapshotForPlay(next,retainSame);
    }
    /** Occupancy belongs to the selected playback slot, not to whichever ANI
     * last evaluated these shared nodes. Caller supplies its actual previous
     * slot clip (null means empty). This does not authenticate native raw slots. */
    public float[][] snapshotForAnimationPlay(Object next, boolean retainSame, Object previousSlotAnimation) {
        // A serialized seed is not an occupied raw slot. BF27B0 cannot blend
        // the first play from it; it is still the preceding node-world state.
        return state.snapshotForPlay(next,retainSame,previousSlotAnimation);
    }
    public void capturePose(float[][] matrices, float[][] sqt, Object clip) {
        state.capture(matrices,sqt,clip);
    }
    public void captureWorld(float[][] value) {
        state.captureWorld(value);
    }
}
