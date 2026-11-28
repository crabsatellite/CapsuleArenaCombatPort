package dev.capsulearena.client.camera;

/** Exact algebra consumed by original client 0x0068EDF0 for cinematic target angles. */
public final class SourceSpecialCameraTargetAngleKernel {
    private SourceSpecialCameraTargetAngleKernel() {}
    /**
     * Minecraft world adapter for the source scene basis. Minecraft X is
     * reflected once; source right=(cos,0,-sin), forward=(sin,0,cos).
     */
    public static Angles fromMinecraft(double assailantX,double assailantY,double assailantZ,
            float minecraftYawDegrees,double targetX,double targetY,double targetZ){
        float yaw=(float)Math.toRadians(minecraftYawDegrees);
        float sin=(float)Math.sin(yaw),cos=(float)Math.cos(yaw);
        return compute(new Vector((float)-assailantX,(float)assailantY,(float)assailantZ),
                new Vector((float)-targetX,(float)targetY,(float)targetZ),
                new Vector(cos,0,-sin),new Vector(sin,0,cos),true);
    }
    public static Angles compute(Vector assailant,Vector target,Vector right,Vector forward,boolean hasTarget){
        if(!hasTarget)return new Angles(0,0);
        require(assailant);require(target);require(right);require(forward);
        float dx=target.x()-assailant.x(),dy=target.y()-assailant.y(),dz=target.z()-assailant.z();
        Vector horizontal=normalize(new Vector(dx,0,dz));
        float forwardHorizontal=forward.x()*horizontal.x()+forward.z()*horizontal.z();
        float first=(float)Math.acos(clamp(forwardHorizontal));
        float rightHorizontal=right.x()*horizontal.x()+right.z()*horizontal.z();
        if(rightHorizontal<0)first=-first;
        Vector full=normalize(new Vector(dx,dy,dz));
        // Literal source consumer omits forward.x * full.x here.
        float sourceSecondDot=forward.y()*full.y()+forward.z()*full.z();
        return new Angles(first,(float)Math.acos(clamp(sourceSecondDot)));
    }
    private static Vector normalize(Vector value){float squared=value.x()*value.x()+value.y()*value.y()+value.z()*value.z();float length=(float)Math.sqrt(squared);return length==0?new Vector(0,0,0):new Vector(value.x()/length,value.y()/length,value.z()/length);}
    private static float clamp(float value){return Math.max(-1,Math.min(1,value));}
    private static void require(Vector value){if(value==null||!Float.isFinite(value.x())||!Float.isFinite(value.y())||!Float.isFinite(value.z()))throw new IllegalArgumentException("invalid source target-angle vector");}
    public record Angles(float signedHorizontal,float sourceSecond) {}
    public record Vector(float x,float y,float z) {}
}
