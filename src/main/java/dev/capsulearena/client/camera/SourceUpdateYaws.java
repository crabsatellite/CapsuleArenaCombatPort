package dev.capsulearena.client.camera;

/** The three latest source headings to consume in the next host movement tick. */
final class SourceUpdateYaws {
    private final float[] recent = new float[3];
    private int count;
    private float priorHeading;

    void record(float heading) {
        if (count == recent.length) {
            priorHeading = recent[0];
            System.arraycopy(recent, 1, recent, 0, recent.length - 1);
            recent[recent.length - 1] = heading;
        } else {
            recent[count++] = heading;
        }
    }

    float[] consume(float heading) {
        var angles = new float[recent.length];
        for (int step = 0; step < angles.length; step++) {
            int index = step - (angles.length - count);
            angles[step] = index < 0 ? priorHeading : recent[index];
        }
        reset(heading);
        return angles;
    }

    void reset(float heading) {
        count = 0;
        priorHeading = heading;
    }
}
