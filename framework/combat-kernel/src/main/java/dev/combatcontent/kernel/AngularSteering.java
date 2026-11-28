package dev.combatcontent.kernel;

import dev.combatcontent.kernel.Momentum.Vector;

/** Stateless angular guidance. No source names/defaults, clock, targeting,
 * collision, random stream or projectile owner is implicit in this primitive. */
public final class AngularSteering {
    public record Angles(double increment,double maximum,double releaseBelow,double deadband){
        public Angles{for(double value:new double[]{increment,maximum,releaseBelow,deadband})if(!Double.isFinite(value)||value<0)throw new IllegalArgumentException("finite nonnegative angular inputs required");}
    }
    /** All cutoffs are explicit. Canonical coordinates: +Yup/+Zforward/+Xright. */
    public record Geometry(double meaningfulSquared,double normalizationFloor,double verticalReference){
        public Geometry{if(!Double.isFinite(meaningfulSquared)||meaningfulSquared<0||!Double.isFinite(normalizationFloor)||normalizationFloor<0||!Double.isFinite(verticalReference)||verticalReference<0||verticalReference>1)throw new IllegalArgumentException("invalid explicit steering geometry");}
    }
    public record Step(Vector direction,double turn,double targetAngle,boolean release,Vector secondaryAxis){}
    private static final Vector ZERO=new Vector(0,0,0),FORWARD=new Vector(0,0,1),UP=new Vector(0,1,0),RIGHT=new Vector(1,0,0);
    private AngularSteering(){}
    private static double squared(Vector v){return v.x()*v.x()+v.y()*v.y()+v.z()*v.z();}
    private static double dot(Vector a,Vector b){return a.x()*b.x()+a.y()*b.y()+a.z()*b.z();}
    private static Vector cross(Vector a,Vector b){return new Vector(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x());}
    private static Vector scale(Vector v,double n){return new Vector(v.x()*n,v.y()*n,v.z()*n);}
    private static Vector add(Vector a,Vector b){return new Vector(a.x()+b.x(),a.y()+b.y(),a.z()+b.z());}
    private static Vector subtract(Vector a,Vector b){return add(a,new Vector(-b.x(),-b.y(),-b.z()));}
    private static Vector normalize(Vector v,Geometry g){double length=Math.sqrt(squared(v));return length<g.normalizationFloor()?ZERO:new Vector(v.x()/length,v.y()/length,v.z()/length);}
    private static Vector normalizedOr(Vector value,Vector fallback,Geometry g){return value!=null&&squared(value)>g.meaningfulSquared()?normalize(value,g):fallback;}
    public static Step step(Vector direction,Vector targetDelta,double turn,Angles angles,Geometry geometry,boolean armed){
        if(angles==null||geometry==null)throw new IllegalArgumentException("explicit steering parameters required");
        Vector current=normalizedOr(direction,FORWARD,geometry);
        if(targetDelta==null||squared(targetDelta)<=geometry.meaningfulSquared())return new Step(current,turn,0,false,null);
        Vector desired=normalize(targetDelta,geometry);double rawDot=dot(current,desired);double product=rawDot< -1?-1:Math.min(rawDot,1);double targetAngle=Math.acos(product);
        if(targetAngle<=angles.deadband())return new Step(current,turn-angles.increment(),targetAngle,false,null);
        double next=Math.max(0,Math.min(angles.maximum(),turn+angles.increment()));boolean release=armed&&angles.releaseBelow()!=0&&targetAngle<angles.releaseBelow()&&next==angles.maximum();
        Vector axis=cross(current,desired);
        if(squared(axis)<=geometry.meaningfulSquared()){
            if(product>=0)return new Step(current,next,targetAngle,release,null);
            Vector reference=Math.abs(current.y())<geometry.verticalReference()?UP:RIGHT;axis=subtract(reference,scale(current,dot(reference,current)));
        }
        Vector unit=normalize(axis,geometry),secondary=scale(unit,-1);
        if(next<=0)return new Step(current,next,targetAngle,release,secondary);
        double cos=Math.cos(next),sin=Math.sin(next);Vector rotated=add(add(scale(current,cos),scale(cross(unit,current),sin)),scale(unit,dot(unit,current)*(1-cos)));
        return new Step(normalizedOr(rotated,current,geometry),next,targetAngle,release,secondary);
    }
}
