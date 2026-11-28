package dev.capsulearena.client.camera;

/**
 * Ordinary camera-input numerical core from original client 006729B0 / pitch 00673630.
 * Input device/state producers, source update clock, yaw scene rotation and
 * Minecraft mouse/camera binding remain separate obligations. No live camera
 * is changed merely by loading this class.
 */
public final class SourceCameraInputKernel {
    // These are widened FLOAT values in the native double constant pool.
    public static final double OLD_WEIGHT = (double) Float.intBitsToFloat(0x3ECCCCCD);
    public static final double NEW_WEIGHT = (double) Float.intBitsToFloat(0x3F19999A);
    public static final float PITCH_MIN = Float.intBitsToFloat(0xBFC90FDB);
    public static final float PITCH_MAX = Float.intBitsToFloat(0x3F060A92);
    public static final int CAMERA_ACTIONS = (1 << 21) | (1 << 22) | (1 << 23) | (1 << 24);

    private SourceCameraInputKernel() {}

    public record State(float yawRate, float pitchRate) {
        public static final State ZERO = new State(0, 0);
    }

    /** Literal, required inputs; auxiliary yaw producer is not silently inferred. */
    public record Input(int mouseX, int mouseY, int mouseSettingRaw208, int keyboardSettingRaw20C,
                        int actionMask, int axisX, int axisY,
                        int action21Binding, int action22Binding, int action23Binding, int action24Binding,
                        float scaleRawEB0, int flagsRawE90, boolean invertMouseY, boolean invertKeyboardY,
                        boolean enabledRawEAC, boolean pausedRaw833C, int lockRawDEB,
                        boolean lockExempt, int auxiliaryYawRaw) {}

    public record Result(State state, boolean advancesController) {}

    public static Result update(State previous, Input input) {
        float oldYaw = input.enabledRawEAC() ? previous.yawRate() : 0.0f;
        float oldPitch = input.enabledRawEAC() ? previous.pitchRate() : 0.0f;
        float rawYaw = 0.0f, rawPitch = 0.0f;
        if (input.enabledRawEAC()) {
            if (!Float.isFinite(input.scaleRawEB0()) || input.scaleRawEB0() <= 0) {
                throw new IllegalArgumentException("camera scale producer must be finite and positive");
            }
            int x = input.mouseX(), y = input.mouseY();
            if (held(input,23)) x -= input.action23Binding()==5 ? Math.abs(input.axisX()/50) : 20;
            if (held(input,24)) x += input.action24Binding()==7 ? Math.abs(input.axisX()/50) : 20;
            if (held(input,21)) y -= input.action21Binding()==6 ? Math.abs(input.axisY()/50) : 20;
            if (held(input,22)) y += input.action22Binding()==8 ? Math.abs(input.axisY()/50) : 20;
            x += input.auxiliaryYawRaw();
            boolean keyboard = (input.actionMask() & CAMERA_ACTIONS) != 0;
            int setting = keyboard ? input.keyboardSettingRaw20C() : input.mouseSettingRaw208();
            float settingTerm = (float) (setting * 30.0 + 150.0);
            // Native x87 keeps this product in a register, not a float store.
            double denominator = (double) input.scaleRawEB0() * settingTerm;
            if (!(denominator > 0)) throw new IllegalArgumentException("invalid camera setting producer");
            if ((input.flagsRawE90() & 2) != 0) { x = -x; y = -y; }
            rawYaw = (float) (x / denominator);
            rawPitch = (float) (y / denominator);
            if (keyboard ? input.invertKeyboardY() : input.invertMouseY()) rawPitch = -rawPitch;
        }
        float yaw = (float) (oldYaw * OLD_WEIGHT + rawYaw * NEW_WEIGHT);
        float pitch = (float) (oldPitch * OLD_WEIGHT + rawPitch * NEW_WEIGHT);
        // Pause returns before the DEB/9CC+70 rate-clearing branch.
        if (!input.pausedRaw833C() && input.lockRawDEB()==1 && !input.lockExempt()) {
            yaw = 0; pitch = 0;
        }
        return new Result(new State(yaw,pitch), !input.pausedRaw833C());
    }

    public static float applyPitch(float pitch, float rate, boolean enabledRaw31E9) {
        if (!enabledRaw31E9 || rate==0) return pitch;
        float next = pitch + rate;
        return Math.max(PITCH_MIN, Math.min(PITCH_MAX,next));
    }

    /** 00673630 -> 006E9FF0: one float addition, then at most one wrap (inclusive TAU). */
    public static float applyYaw(float yaw, float rate, boolean enabledRaw31E9) {
        if (!enabledRaw31E9 || rate==0) return yaw;
        float next=yaw+rate;
        float tau=Float.intBitsToFloat(0x40C90FDB);
        if (next>tau) return next-tau;
        if (next<0) return next+tau;
        return next;
    }

    private static boolean held(Input input, int action) { return (input.actionMask() & (1 << action)) != 0; }
}
