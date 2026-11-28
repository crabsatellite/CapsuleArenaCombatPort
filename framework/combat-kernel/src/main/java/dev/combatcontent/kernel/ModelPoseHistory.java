package dev.combatcontent.kernel;

/** One model instance's preceding matrices and local S/Q/T, independent of its playback slots. */
public final class ModelPoseHistory {
    public enum Origin { LOAD_REFERENCE, EVALUATION, WORLD_ONLY }
    private float[][] world;
    private float[][] sqt;
    private Object animation;
    private Origin origin;
    private long revisions;

    public long revisions() { return revisions; }
    public Origin origin() { return origin; }
    public boolean present() { return world != null; }
    public float[][] copyWorld() { return copy(world); }
    public float[][] copySqt() { return copy(sqt); }

    /** Stored reference bits are copied literally; loading does not occupy a playback slot. */
    public void seed(float[][] matrices, float[][] localSqt) {
        if (revisions != 0) throw new IllegalStateException("load reference belongs to a new model generation");
        paired(matrices, localSqt, null, Origin.LOAD_REFERENCE);
    }

    public float[][] snapshotForPlay(Object next, boolean retainSame) {
        return snapshotForPlay(next, retainSame, animation);
    }

    /** Slot occupancy is supplied separately from the clip that last evaluated the shared nodes. */
    public float[][] snapshotForPlay(Object next, boolean retainSame, Object previousSlot) {
        if (next == null) throw new IllegalArgumentException("playback identity required");
        return sqt == null || previousSlot == null || retainSame && previousSlot == next ? null : copy(sqt);
    }

    public void capture(float[][] matrices, float[][] localSqt, Object clip) {
        if (clip == null) throw new IllegalArgumentException("playback identity required");
        paired(matrices, localSqt, clip, Origin.EVALUATION);
    }
    /** Explicit paired checkpoint adoption. It neither evaluates an animation nor occupies a playback slot. */
    public void restorePaired(long revision, Origin origin, float[][] matrices, float[][] localSqt) {
        if(revision<1||origin!=Origin.LOAD_REFERENCE&&origin!=Origin.EVALUATION
                ||origin==Origin.LOAD_REFERENCE&&revision!=1||origin==Origin.EVALUATION&&revision<2)
            throw new IllegalArgumentException("paired model checkpoint origin/revision differs");
        paired(matrices,localSqt,null,origin);
        revisions=revision;
    }

    private void paired(float[][] matrices, float[][] localSqt, Object clip, Origin nextOrigin) {
        if (localSqt == null || matrices == null || localSqt.length != matrices.length)
            throw new IllegalArgumentException("paired complete model state required");
        for (float[] node : localSqt) if (node == null || node.length != 10)
            throw new IllegalArgumentException("complete scale/quaternion/translation required");
        validateWorld(matrices);
        var nextWorld = copy(matrices);
        var nextSqt = copy(localSqt);
        world = nextWorld; sqt = nextSqt; animation = clip; origin = nextOrigin; revisions++;
    }

    public void captureWorld(float[][] matrices) {
        validateWorld(matrices);
        world = copy(matrices); sqt = null; animation = null; origin = Origin.WORLD_ONLY; revisions++;
    }

    private void validateWorld(float[][] matrices) {
        if (matrices == null || world != null && matrices.length != world.length)
            throw new IllegalArgumentException("one complete node vector per model generation required");
        for (float[] node : matrices) if (node == null || node.length != 16)
            throw new IllegalArgumentException("complete model-space matrix required");
    }

    private static float[][] copy(float[][] values) {
        if (values == null) return null;
        float[][] result = new float[values.length][];
        for (int i = 0; i < values.length; i++) result[i] = values[i].clone();
        return result;
    }
}
