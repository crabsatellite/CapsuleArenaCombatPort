package dev.capsulearena.format;

import java.util.List;

/**
 * Parsed .ani animation file from the ZOA engine.
 * <p>
 * Contains per-bone rest pose data and keyframe animation tracks
 * (scale, rotation, position) with inclusive held intervals and interpolated gaps.
 */
public final class ZoaAniFile {

    /**
     * A single keyframe with an inclusive frame range and associated values.
     * The value is held within [startFrame, endFrame]. Gap sampling belongs to
     * the animation consumer, not this binary data record.
     *
     * @param startFrame inclusive start frame
     * @param endFrame   inclusive end frame
     * @param values     3 floats (scale/pos) or 4 floats (quaternion xyzw)
     */
    public record AniKeyframe(int startFrame, int endFrame, float[] values) {}

    /**
     * A single bone's animation data within the .ani file.
     */
    public static final class AniBone {
        private final int index;
        private final String name;
        private final float[] restLocalTM;   // 16 floats (4x4 stored local transform)
        private final float[] restWorldTM;   // 16 floats (4x4 matrix from rest pose)
        private final float[] restScale;     // 3 floats
        private final float[] restQuat;      // 4 floats (x, y, z, w)
        private final float[] restPos;       // 3 floats
        private final List<AniKeyframe> scaleKeys;
        private final List<AniKeyframe> rotKeys;
        private final List<AniKeyframe> posKeys;

        public AniBone(int index, String name,
                       float[] restLocalTM, float[] restWorldTM,
                       float[] restScale, float[] restQuat, float[] restPos,
                       List<AniKeyframe> scaleKeys,
                       List<AniKeyframe> rotKeys,
                       List<AniKeyframe> posKeys) {
            this.index = index;
            this.name = name;
            this.restLocalTM = restLocalTM;
            this.restWorldTM = restWorldTM;
            this.restScale = restScale;
            this.restQuat = restQuat;
            this.restPos = restPos;
            this.scaleKeys = scaleKeys;
            this.rotKeys = rotKeys;
            this.posKeys = posKeys;
        }

        public int getIndex() { return index; }
        public String getName() { return name; }
        public float[] getRestLocalTM() { return restLocalTM; }
        public float[] getRestWorldTM() { return restWorldTM; }
        public float[] getRestScale() { return restScale; }
        public float[] getRestQuat() { return restQuat; }
        public float[] getRestPos() { return restPos; }
        public List<AniKeyframe> getScaleKeys() { return scaleKeys; }
        public List<AniKeyframe> getRotKeys() { return rotKeys; }
        public List<AniKeyframe> getPosKeys() { return posKeys; }

        /** True if this bone has more than one keyframe in any channel. */
        public boolean isAnimated() {
            return scaleKeys.size() > 1 || rotKeys.size() > 1 || posKeys.size() > 1;
        }
    }

    private final int version;
    private final int numFrames;
    private final List<AniBone> bones;
    private final String filename;

    public ZoaAniFile(int version, int numFrames, List<AniBone> bones, String filename) {
        this.version = version;
        this.numFrames = numFrames;
        this.bones = bones;
        this.filename = filename;
    }

    public int getVersion() { return version; }
    public int getNumFrames() { return numFrames; }
    public List<AniBone> getBones() { return bones; }
    public int getBoneCount() { return bones.size(); }
    public String getFilename() { return filename; }
}
