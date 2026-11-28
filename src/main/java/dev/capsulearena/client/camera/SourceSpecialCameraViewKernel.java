package dev.capsulearena.client.camera;

/** Source eye/target construction after one CPlayerCamera 60 Hz update. */
public final class SourceSpecialCameraViewKernel {
    private static final float PI = Float.intBitsToFloat(0x40490FDB);
    private static final float TAU = Float.intBitsToFloat(0x40C90FDB);
    private float baseYaw, basePitch;
    private float currentYaw, currentPitch, currentFov;
    private Vector smoothedDestination;
    private int normalResetSequence;

    public SourceSpecialCameraViewKernel(float baseYaw, float basePitch,
                                         SourceSpecialCameraStateMachine.Snapshot initial) {
        if (!Float.isFinite(baseYaw) || !Float.isFinite(basePitch) || initial == null) {
            throw new IllegalArgumentException("invalid source special camera view state");
        }
        this.baseYaw=baseYaw;this.basePitch=basePitch;
        this.currentYaw=baseYaw;this.currentPitch=basePitch;
        this.currentFov=(float)Math.toRadians(45.0);
        this.smoothedDestination=vector(initial.destination());
        this.normalResetSequence=initial.normalResetSequence();
    }

    public void setBaseAngles(float yaw,float pitch) {
        if(!Float.isFinite(yaw)||!Float.isFinite(pitch))
            throw new IllegalArgumentException("invalid source special camera base angles");
        baseYaw=yaw;basePitch=pitch;
    }

    public View advance(SourceSpecialCameraStateMachine.Snapshot camera, Frame frame) {
        if (camera == null || frame == null || !frame.valid()) {
            throw new IllegalArgumentException("invalid source special camera view input");
        }
        synchronizeNormalReset(camera);
        float targetYaw=wrap(baseYaw+camera.rotationRadians());
        currentYaw=camera.smoothCamera()
                ? wrap(currentYaw+shortest(targetYaw-currentYaw)*camera.rotationRate())
                : targetYaw;
        currentPitch=basePitch;
        smoothedDestination=new Vector(
                smoothedDestination.x()+(camera.destination().x()-smoothedDestination.x())*camera.rotationRate(),
                smoothedDestination.y()+(camera.destination().y()-smoothedDestination.y())*camera.rotationRate(),
                smoothedDestination.z()+(camera.destination().z()-smoothedDestination.z())*camera.rotationRate());
        currentFov=currentFov+(camera.fovRadians()-currentFov)*camera.rotationRate();

        Vector local=rotateXThenY(vector(camera.position()),currentPitch,currentYaw);
        Vector eye=frame.origin().add(local);
        Vector target=frame.origin()
                .add(frame.right().scale(smoothedDestination.x()))
                .add(frame.up().scale(smoothedDestination.y()))
                .add(frame.forward().scale(smoothedDestination.z()));
        Vector direction=target.subtract(eye).normalize();
        return new View(eye,target,direction,currentYaw,currentPitch,currentFov,
                smoothedDestination);
    }

    private void synchronizeNormalReset(SourceSpecialCameraStateMachine.Snapshot camera) {
        if (normalResetSequence == camera.normalResetSequence()) return;
        normalResetSequence=camera.normalResetSequence();
        currentYaw=baseYaw;currentPitch=basePitch;
        smoothedDestination=vector(camera.destination());
    }
    private static Vector rotateXThenY(Vector value,float pitch,float yaw) {
        float sp=(float)Math.sin(pitch),cp=(float)Math.cos(pitch);
        float sy=(float)Math.sin(yaw),cy=(float)Math.cos(yaw);
        float m4=sp*sy,m6=sp*cy,m8=cp*sy,m10=cp*cy;
        float x=(float)((double)value.x()*cy+(double)value.y()*m4+(double)value.z()*m8);
        float y=(float)((double)value.y()*cp+(double)value.z()*-sp);
        float z=(float)((double)value.x()*-sy+(double)value.y()*m6+(double)value.z()*m10);
        return new Vector(x,y,z);
    }
    private static float shortest(float value) {
        while(value>PI)value-=TAU;while(value<-PI)value+=TAU;return value;
    }
    private static float wrap(float value) {
        while(value<0)value+=TAU;while(value>TAU)value-=TAU;return value;
    }
    private static Vector vector(SourceSpecialCameraStateMachine.Vector value) {
        return new Vector(value.x(),value.y(),value.z());
    }

    public record View(Vector eye,Vector target,Vector direction,float yaw,
                       float pitch,float fov,Vector smoothedDestination) {}
    public record Frame(Vector origin,Vector right,Vector up,Vector forward) {
        public static Frame identity(){return new Frame(Vector.ZERO,
                new Vector(1,0,0),new Vector(0,1,0),new Vector(0,0,1));}
        public static Frame fromYaw(float yaw){
            float sin=(float)Math.sin(yaw),cos=(float)Math.cos(yaw);
            return new Frame(Vector.ZERO,new Vector(cos,0,-sin),
                    new Vector(0,1,0),new Vector(sin,0,cos));
        }
        private boolean valid(){return origin!=null&&right!=null&&up!=null&&forward!=null;}
    }
    public record Vector(float x,float y,float z) {
        public static final Vector ZERO=new Vector(0,0,0);
        public Vector add(Vector other){return new Vector(x+other.x,y+other.y,z+other.z);}
        public Vector subtract(Vector other){return new Vector(x-other.x,y-other.y,z-other.z);}
        public Vector scale(float value){return new Vector(x*value,y*value,z*value);}
        public Vector normalize(){float length=(float)Math.sqrt((double)x*x+(double)y*y+(double)z*z);return length==0?ZERO:new Vector(x/length,y/length,z/length);}
    }
}
