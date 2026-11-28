package dev.capsulearena.vfx;

import dev.capsulearena.vfx.SourceParticleVelocityDirection.Vector;

/** Native-space carriers. Unit conversion belongs at the Minecraft observation/render boundary. */
public final class SourceParticleSpatialState {
    public record Frame(int mode,Vector owner,Vector ownerMotion,Vector emitterOffset,float[] world,float displayScale) {
        public Frame { world=world.clone(); }
    }
    public Vector position,previous,velocity;
    public final boolean worldBaked;
    public final float[] birthMatrix;
    public SourceParticleSpatialState(boolean worldBaked,Vector position,Vector previous,Vector velocity,float[] matrix) {
        this.worldBaked=worldBaked;this.position=position;this.previous=previous;this.velocity=velocity;birthMatrix=matrix.clone();
    }
    /** Target-emitter velocity is applied after direction resolution and before birth-time displacement. */
    public record TargetVelocity(Vector velocity,Vector multiplier,boolean useResolvedVelocity) {
        public static final TargetVelocity NONE=new TargetVelocity(Vector.ZERO,Vector.ZERO,false);
        public Vector apply(Vector resolved) {
            Vector target=useResolvedVelocity?resolved:velocity;
            return resolved.add(new Vector(target.x()*multiplier.x(),target.y()*multiplier.y(),target.z()*multiplier.z()));
        }
    }
    /** C3A020 with already-sampled location and velocity, plus literal caller flags. */
    public static SourceParticleSpatialState birth(int kind,int coordinate,Frame frame,
            Vector offset,Vector sampledShape,Vector sampledVelocity,Vector acceleration,
            int direction,float radial,float time,int flags,Vector callerOffset) {
        return birth(kind,coordinate,frame,offset,sampledShape,sampledVelocity,acceleration,
                direction,radial,time,flags,callerOffset,TargetVelocity.NONE);
    }
    /** C3A020 including the optional emitter+174 sibling-particle velocity consumer. */
    public static SourceParticleSpatialState birth(int kind,int coordinate,Frame frame,
            Vector offset,Vector sampledShape,Vector sampledVelocity,Vector acceleration,
            int direction,float radial,float time,int flags,Vector callerOffset,TargetVelocity targetVelocity) {
        boolean baked=frame.mode()==2;
        Vector p=(baked?transform(offset,frame.world()):offset).add(sampledShape);
        if(kind!=2&&coordinate==0&&(flags&2)==0)p=p.add(frame.owner().add(frame.ownerMotion().scale(time)));
        if((flags&1)==0)p=p.add(frame.emitterOffset());
        p=p.add(callerOffset);
        Vector accelerationStep=acceleration.scale(time);
        if(baked)accelerationStep=transform(accelerationStep,frame.world());
        Vector velocity=sampledVelocity.add(accelerationStep);
        velocity=SourceParticleVelocityDirection.resolve(direction,coordinate,p,frame.owner(),velocity,radial,baked,frame.world());
        velocity=targetVelocity.apply(velocity);
        Vector displacement=velocity.scale(time);if(baked)displacement=transform(displacement,frame.world());
        return new SourceParticleSpatialState(baked,p.add(displacement),p,velocity,frame.world());
    }
    /** C3B060 preserves each particle's birth matrix in world-baked mode. */
    public void advance(Vector acceleration,float time) {
        Vector step=acceleration.scale(time);
        if(worldBaked)position=position.add(transform(step,birthMatrix));
        else velocity=velocity.add(step);
        previous=position;step=velocity.scale(time);
        position=position.add(worldBaked?transform(step,birthMatrix):step);
    }
    public void constrainVelocity(Vector limit) {
        velocity=new Vector(constrain(velocity.x(),limit.x()),constrain(velocity.y(),limit.y()),constrain(velocity.z(),limit.z()));
    }
    private static float constrain(float value,float limit){return limit==0?value:value < -limit ? -limit : value < limit ? value : limit;}
    public void applyLoss(Vector sampledLoss,float time) {
        Vector loss=new Vector(velocity.x()*sampledLoss.x()*time,velocity.y()*sampledLoss.y()*time,velocity.z()*sampledLoss.z()*time);
        if(worldBaked)loss=transform(loss,birthMatrix);
        velocity=velocity.subtract(loss);
    }
    public Vector displayPosition(float scale){return display(position,worldBaked?1f/40:scale,worldBaked);}
    public Vector displayPrevious(float scale){return display(previous,worldBaked?1f/40:scale,worldBaked);}
    public Vector displayVelocity(float scale){return display(worldBaked?transform(velocity,birthMatrix):velocity,worldBaked?1f/40:scale,worldBaked);}
    private static Vector display(Vector p,float scale,boolean reflect){return new Vector(p.x()*scale,p.y()*scale,p.z()*scale*(reflect?-1:1));}
    public static Vector transform(Vector p,float[] matrix){return SourceParticleVelocityDirection.transform(p,matrix);}
}
