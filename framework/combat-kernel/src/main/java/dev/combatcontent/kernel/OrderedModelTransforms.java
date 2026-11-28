package dev.combatcontent.kernel;

/** Explicit binary32 row-vector composition in declared node order; no clock or topology reorder. */
public final class OrderedModelTransforms {
    private OrderedModelTransforms() { }

    /** Destination is a distinct 16-word buffer. Operation grouping intentionally uses float accumulation. */
    public static void multiply(float[] local, float[] parent, float[] destination) {
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) {
                float sum = 0;
                for (int k = 0; k < 4; k++) sum += local[row * 4 + k] * parent[k * 4 + col];
                destination[row * 4 + col] = sum;
            }
        }
    }

    /** Earlier parents supply this evaluation; later parents supply the preceding model state. */
    public static float[][] evaluate(int[] parents, float[][] locals, float[][] previous) {
        if (parents == null || locals == null || previous == null || parents.length != locals.length
                || parents.length != previous.length || parents.length > 4096)
            throw new IllegalArgumentException("complete ordered transform inputs required");
        float[][] current = new float[parents.length][];
        for (int i = 0; i < parents.length; i++) {
            if (parents[i] < -1 || parents[i] >= parents.length || parents[i] == i
                    || locals[i] == null || locals[i].length != 16 || previous[i] == null || previous[i].length != 16)
                throw new IllegalArgumentException("ordered parent/matrix domain differs");
            current[i] = previous[i].clone();
        }
        for (int i = 0; i < parents.length; i++) {
            if (parents[i] < 0) System.arraycopy(locals[i], 0, current[i], 0, 16);
            else multiply(locals[i], current[parents[i]], current[i]);
        }
        return current;
    }
}
