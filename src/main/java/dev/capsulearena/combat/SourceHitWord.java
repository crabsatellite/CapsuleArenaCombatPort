package dev.capsulearena.combat;

/** original client 00690A00. modeRaw is its effect-mode argument, not WeaponType.id. */
public final class SourceHitWord {
    private SourceHitWord() {}
    /** CUnit vtable+28 / 6702C0 rejects ordinary targets before the contact
     * word producer. The cinematic victim is eligible only for its owner. */
    public static boolean ordinaryContactWordAllowed(SourceUnitHurtState status, boolean cinematicOwner) {
        return status == SourceUnitHurtState.NORMAL
                || status == SourceUnitHurtState.SPECIAL_HURT && cinematicOwner;
    }

    /** 6C5380 and6BE28D test CUnit+9D8==1, not merely alive or a hit-animation category. */
    public static boolean statusOneDirectWordAllowed(int unitStatusRaw){return unitStatusRaw==1;}
    /** MC accepted shield-damage boundary for native message0x20/2F76 admission. */
    public static boolean shieldCrashTransition(float before,float after,boolean hasSourceShield){
        return hasSourceShield&&Float.isFinite(before)&&Float.isFinite(after)&&before>0&&after<=0;
    }
    public static boolean cinematicEligible(java.util.Set<Integer> participants,int owner,int target){
        return participants.contains(owner)&&participants.contains(target);
    }
    /** 690A00 nonzero param3 bypasses distance/FOV but still applies the scoped branch. */
    public static float scaleWithOverride(int power,double distance,float fov,boolean scoped,float override){
        if(!Float.isFinite(override)||override<0)throw new IllegalArgumentException("invalid source word scale override");
        return override==0?scale(power,distance,fov,scoped):scoped?override*.3f:override;
    }
    /** Native world X is reflected by the common Minecraft spatial adapter. */
    public record Offset(double x,double y,double z) {}
    public static Offset minecraftOffset(float xRaw,float yRaw) {
        float units=dev.capsulearena.movement.ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        return new Offset(-xRaw/(double)units,yRaw/(double)units,0);
    }
    public record Pose(float xRaw,float yRaw,float scale,float alpha,boolean alive,int sourceUpdates) {}
    /** Keep all three 60-Hz update boundaries; do not interpolate a pulse over an entire 20-Hz tick. */
    public static final class FrameHistory {
        private final Motion motion;
        private final Pose[] frames=new Pose[4];
        public FrameHistory(Motion value){motion=java.util.Objects.requireNonNull(value);java.util.Arrays.fill(frames,motion.pose());}
        public void advance(float randomX,float randomY) {
            frames[0]=motion.pose();
            for(int i=1;i<=3;i++){
                motion.update(randomX,randomY);frames[i]=motion.pose();
            }
        }
        public Pose sample(float partialTick) {
            if(!Float.isFinite(partialTick))throw new IllegalArgumentException("non-finite word clock");
            float step=Math.clamp(partialTick,0f,1f)*3;
            int index=Math.min(3,(int)step);var a=frames[index];var b=frames[Math.min(3,index+1)];float t=step-index;
            return new Pose(lerp(a.xRaw(),b.xRaw(),t),lerp(a.yRaw(),b.yRaw(),t),lerp(a.scale(),b.scale(),t),
                    lerp(a.alpha(),b.alpha(),t),a.alive(),a.sourceUpdates());
        }
        public boolean terminal(){return !motion.alive();}
        public int sourceUpdates(){return motion.sourceUpdates();}
        private static float lerp(float a,float b,float t){return a+(b-a)*t;}
    }
    public static int select(int modeRaw, boolean healing, boolean guard, boolean crash,
                             float attackPowerScale, float targetMultiplier) {
        if(!Float.isFinite(attackPowerScale)||!Float.isFinite(targetMultiplier))
            throw new IllegalArgumentException("non-finite hit-word source input");
        boolean weak=targetMultiplier<1f;
        if(healing)return 110006;
        if(guard)return weak?110015:110007;
        if(crash)return weak?110016:110008;
        if(modeRaw==3)return 110005;
        int id=modeRaw<1?(attackPowerScale<=1f?110001:110002):110003;
        return weak?id+11:id;
    }
    /** C690A00/C6958E0: source camera field11C is the existing orbit FOV in radians. */
    public static float scale(int weaponPowerRaw,double cameraDistanceRaw,float sourceFovRadians,boolean scoped) {
        if(!Double.isFinite(cameraDistanceRaw)||cameraDistanceRaw<0||!Float.isFinite(sourceFovRadians)||sourceFovRadians<=0)
            throw new IllegalArgumentException("invalid billboard camera");
        float base=Math.clamp(weaponPowerRaw/1500f+1f,1f,3f);
        float result=((float)cameraDistanceRaw-1000f)*.0009f+base;
        result=Math.clamp(result/(.7853982f/sourceFovRadians),1f,10f);
        return scoped?result*.3f:result;
    }

    /** C6375C0 after constructor C637480; random inputs are original raw X/Y offsets. */
    public static final class Motion {
        private final int type;
        private int phase,wait,fade=255,updates;
        private float t,alpha=1f,factor=1f,x,y,scale;
        private boolean alive=true;
        public Motion(int type,float scale){if(type<0||type>3||!Float.isFinite(scale)||scale<=0)throw new IllegalArgumentException();this.type=type;this.scale=scale;}
        public void update(float randomX,float randomY) {
            if(!alive)return;
            updates++;
            if(type==0||type==1) {
                if(phase==0){x+=randomX;y+=randomY;phase=1;return;}
                t=Math.clamp(t+.1f,0f,2f);
                if(t>=2f){alpha-=type==0?.015f:.03f;if(type==0){alive=alpha>0;return;}}
                y+=t*4f-t*t;alive=alpha>0;return;
            }
            if(phase==0){scale*=factor;phase=1;if(type==2){x+=randomX;y+=randomY;}else alpha=.3f;}
            else if(phase==1) {
                if(type==2){if(wait>3)phase=2;wait++;}
                else {factor+=.02f;scale*=factor;if(Math.sqrt(3d*scale*scale)>=3d){phase=2;wait=3;}}
            } else if(phase==2){factor=1.8f;scale*=factor;phase=3;fade=255;}
            else if(phase==3){fade-=2;fade=Math.clamp(fade,0,255);if(fade==0){alive=false;return;}}
            t=Math.clamp(t+.1f,0f,.3f);
            if(t>=.3f){alpha-=type==2?.015f:.005f;if(alpha<=0){alive=false;return;}}
            // Type3 has no Y translation. Type2 adds the capped polynomial each update.
            if(type==2)y+=t*5f-t*t;
        }
        public boolean alive(){return alive;}
        public float alpha(){return Math.max(0,alpha);}
        public float scale(){return scale;}
        public float xRaw(){return x;}
        public float yRaw(){return y;}
        public int sourceUpdates(){return updates;}
        public Pose pose(){return new Pose(x,y,scale,alpha(),alive,updates);}
    }
}
