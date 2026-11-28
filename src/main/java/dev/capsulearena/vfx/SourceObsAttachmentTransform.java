package dev.capsulearena.vfx;

/**
 * OBS ROTATION is (pitch X, yaw Y, roll Z), in unreflected source coordinates.
 * ChildEvent 100082B0 calls mat4_rot_yawpitchroll(Y, X, Z), then SetRotation;
 * GetMatrix 1002BD10 scales the three matrix rows without discarding signs.
 * Z reflection belongs after local * parent, never inside this child rotation.
 * Independent native dispatcher fixtures: <research>obs-attachment-transform.json.
 */
public final class SourceObsAttachmentTransform {
    private SourceObsAttachmentTransform() {}

    public record Vector(float x, float y, float z) {}

    public static Vector transform(float x, float y, float z,
                                   float pitchDegrees, float yawDegrees, float rollDegrees) {
        // The original event dispatcher multiplies float degrees by this float.
        float pitch = pitchDegrees * 0.017453292f;
        float yaw = yawDegrees * 0.017453292f;
        float roll = rollDegrees * 0.017453292f;
        float cosZ = (float) Math.cos(roll), sinZ = (float) Math.sin(roll);
        float x1 = cosZ * x - sinZ * y;
        float y1 = sinZ * x + cosZ * y;
        float cosX = (float) Math.cos(pitch), sinX = (float) Math.sin(pitch);
        float y2 = cosX * y1 - sinX * z;
        float z2 = sinX * y1 + cosX * z;
        float cosY = (float) Math.cos(yaw), sinY = (float) Math.sin(yaw);
        return new Vector(cosY * x1 + sinY * z2, y2, -sinY * x1 + cosY * z2);
    }
}
