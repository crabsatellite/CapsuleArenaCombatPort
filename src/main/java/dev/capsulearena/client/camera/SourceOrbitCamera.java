package dev.capsulearena.client.camera;

/** Ordinary CPlayerCamera 00493F30 / 00495490, in source world units per update. */
public final class SourceOrbitCamera {
    public static final double DISTANCE_FACTOR = 1.08695650100708;
    public static final float DEFAULT_PITCH = Float.intBitsToFloat(0xBEC90FDB);
    public static final float DEFAULT_FOV = Float.intBitsToFloat(0x3F490FDB);
    public static final float SNIPER_FOV = Float.intBitsToFloat(0x3E060A92);
    public static final float NEAR_RAW = 100.0f;
    public static final float TAU = Float.intBitsToFloat(0x40C90FDB);
    private float height, orbitZ, baseZ, targetFocus, focus, radius;
    private float boostVelocity, boostAcceleration, boostMaximum, boostMinimumZ, boostRecovery, boostMinimumSpeed;
    private float push;
    private int boostPhase;
    private float fov=DEFAULT_FOV, targetFov=DEFAULT_FOV;
    private Profile profile;
    private float scale;

    public record Profile(float heightRaw, float distanceRaw, float focusRaw) {
        public Profile {
            if (!Float.isFinite(heightRaw) || !Float.isFinite(distanceRaw) || !Float.isFinite(focusRaw)
                    || heightRaw <= 0 || distanceRaw >= 0 || focusRaw <= 0)
                throw new IllegalArgumentException("unresolved source camera profile");
        }
    }
    public record Vector(float x, float y, float z) {}
    public record Snapshot(float height, float orbitZ, float focus, float radius, float push, int boostPhase, float fov) {
        public Snapshot(float height,float orbitZ,float focus,float radius,float push,int boostPhase) {
            this(height,orbitZ,focus,radius,push,boostPhase,DEFAULT_FOV);
        }
    }
    public record Pose(Vector position, Vector direction, Vector focus) {}

    public record Angles(float yaw, float pitch) {
        /** 493420 writes the float half-turn consumed by the ordinary view at 4942DF. */
        public Angles frontView() { return new Angles(yaw + Float.intBitsToFloat(0x40490FDB), pitch); }

        public Angles interpolate(Angles next, float fraction) {
            return new Angles(yaw + shortestYaw(yaw, next.yaw) * fraction,
                    lerp(pitch, next.pitch, fraction));
        }
    }

    /**
     * 4933C0 latches the camera's lock mode separately from unit facing.
     * 493F30 decrements the resume counter before applying the ordinary
     * 4976F0 yaw/pitch coefficient to the actual camera angles.
     */
    public static final class LockFollow {
        private static final float RATE = 0.1f;
        private static final int RELEASE_UPDATES = 30;
        private Angles angles;
        private boolean held;
        private int releaseUpdates;

        public LockFollow(Angles initial) {
            angles = initial;
        }

        public Angles angles() { return angles; }
        public boolean filtering() { return held || releaseUpdates > 0; }

        public void observeFreeView(Angles visible) {
            if (!filtering()) angles = visible;
        }

        public Angles update(Angles command, boolean lockHeld) {
            if (held != lockHeld) releaseUpdates = lockHeld ? 0 : RELEASE_UPDATES;
            held = lockHeld;
            if (releaseUpdates > 0) releaseUpdates--;
            angles = filtering() ? angles.interpolate(command, RATE) : command;
            return angles;
        }
    }

    /** 6EA040 preserves the sign of an exact half-turn. */
    private static float shortestYaw(float from, float to) {
        float delta = normalizeYaw(to) - normalizeYaw(from);
        if (delta > TAU * .5f) delta -= TAU;
        if (delta < -TAU * .5f) delta += TAU;
        return delta;
    }

    private static float normalizeYaw(float angle) {
        if (angle >= 0 && angle <= TAU) return angle;
        float wrapped = angle % TAU;
        return wrapped < 0 ? wrapped + TAU : wrapped;
    }

    public SourceOrbitCamera(Profile profile, float scale) { setProfile(profile,scale); focus=targetFocus; }

    public void setProfile(Profile profile, float scale) {
        if (!Float.isFinite(scale) || scale <= 0) throw new IllegalArgumentException("invalid source camera scale");
        this.profile=profile;this.scale=scale;
        height=profile.heightRaw()*scale;
        orbitZ=(float)(profile.distanceRaw()*DISTANCE_FACTOR)*scale;
        targetFocus=profile.focusRaw()*scale;
        float dy=targetFocus-height;
        radius=(float)Math.sqrt((float)((double)dy*dy+(double)orbitZ*orbitZ));
        baseZ=orbitZ;
        float factor=Math.max(1f,Math.min(1.5f,(float)(orbitZ/-230.0*DISTANCE_FACTOR)));
        boostAcceleration=(float)(factor*6.0); boostMaximum=(float)(factor*22.0);
        boostMinimumZ=(float)(factor*-430.0); boostRecovery=(float)(factor*7.0);
        boostMinimumSpeed=(float)(factor*1.399999976158142);
    }

    /** Source movement state 4, +1A8 direction 1; all other states take release path. */
    public void update(boolean forwardBoostDash) {
        if (forwardBoostDash) boostPhase=1;
        else if (boostPhase==2) boostPhase=3;
        if (boostPhase==1) {
            boostVelocity=Math.max(0,Math.min(boostMaximum,boostVelocity+boostAcceleration));
            orbitZ=Math.max(boostMinimumZ,Math.min(1000f,orbitZ-boostVelocity));
            if (orbitZ==boostMinimumZ) boostPhase=2;
        } else if (boostPhase==3) {
            boostVelocity=nativeClamp(boostVelocity-boostRecovery,boostMinimumSpeed,boostMaximum);
            orbitZ=nativeClamp(orbitZ+boostVelocity,boostMinimumZ,baseZ);
            if (orbitZ==baseZ) boostPhase=0;
        }
        focus=(float)(focus+(double)0.1f*(targetFocus-focus));
        // 494858..49489B stores subtraction and product to float before addition.
        float delta=(targetFov-fov)*0.1f;
        fov=fov+delta;
    }

    /** Camera vtable+58 (4934B0) samples unit+D18 once, via the +54 reset. */
    public void enterSniper(float multiplier) {
        if(!Float.isFinite(multiplier)||multiplier<=0)throw new IllegalArgumentException("invalid source sniper multiplier");
        leaveSniper();targetFov=SNIPER_FOV/multiplier;
    }
    /** 4976F0 refreshes geometry and target only: current FOV must not snap. */
    public void leaveSniper() {setProfile(profile,scale);targetFov=DEFAULT_FOV;}
    public float targetFov() {return targetFov;}

    /** Preserve source immediate push-in / four-unit return with a strict deadband. */
    public void updateObstruction(float requiredPushRaw) {
        if (!Float.isFinite(requiredPushRaw) || requiredPushRaw < 0) throw new IllegalArgumentException("invalid camera obstruction");
        if (requiredPushRaw > push) push=requiredPushRaw;
        else if (requiredPushRaw+4.0 < push) push=Math.max(0,push-4.0f);
    }

    public Snapshot snapshot() { return new Snapshot(height,orbitZ,focus,radius,push,boostPhase,fov); }

    public static Snapshot interpolate(Snapshot a, Snapshot b, float t) {
        return new Snapshot(lerp(a.height,b.height,t),lerp(a.orbitZ,b.orbitZ,t),lerp(a.focus,b.focus,t),
                lerp(a.radius,b.radius,t),lerp(a.push,b.push,t),b.boostPhase,lerp(a.fov,b.fov,t));
    }

    public static Pose pose(Snapshot state, float yaw, float pitch, Vector origin) {
        if (yaw < 0) yaw+=TAU; else if (yaw > TAU) yaw-=TAU;
        float sy=(float)Math.sin(yaw),cy=(float)Math.cos(yaw),sp=(float)Math.sin(pitch),cp=(float)Math.cos(pitch);
        // Preserve the native RotationX * RotationY matrix's float stores before
        // TransformCoord, not a reassociated orbit-vector shortcut.
        float m4=sp*sy,m6=sp*cy,m8=cp*sy,m10=cp*cy;
        float x=(float)((double)state.height*m4+(double)state.orbitZ*m8)+origin.x;
        float y=(float)((double)state.height*cp+(double)state.orbitZ*-sp)+origin.y;
        float z=(float)((double)state.height*m6+(double)state.orbitZ*m10)+origin.z;
        Vector focus=new Vector(origin.x,origin.y+state.focus,origin.z);
        float dx=focus.x-x,dy=focus.y-y,dz=focus.z-z;
        double length=Math.sqrt((double)dx*dx+(double)dy*dy+(double)dz*dz);
        Vector direction=new Vector((float)(dx/length),(float)(dy/length),(float)(dz/length));
        return new Pose(new Vector(x+direction.x*state.push,y+direction.y*state.push,z+direction.z*state.push),direction,focus);
    }
    private static float lerp(float a,float b,float t) { return a+(b-a)*t; }
    // 00409840 returns after its lower test. Large scaled camera profiles can
    // have reversed bounds: Math.max(min,Math.min(max,value)) is NOT equivalent.
    private static float nativeClamp(float value,float min,float max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }
}
