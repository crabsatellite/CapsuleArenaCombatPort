package dev.capsulearena.combat;

/** Factory22:6BD420(MSG2B)->64DF20->64E220. SOURCE-space float storage,
 * no collision, damage, terrain, homing or guessed lifetime. The caller owns
 * the update-admission schedule; this kernel does not prove native cadence. */
public final class SourceCinematicMissileMotion {
    private SourceCinematicMissileMotion(){}
    public record Vector(float x,float y,float z){
        public Vector {if(!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(z))throw new IllegalArgumentException("finite source vector required");}
    }
    public record State(Vector position,Vector forward,float speed,float remaining,int updates,boolean arrived){
        public State {if(position==null||forward==null||!Float.isFinite(speed)||!Float.isFinite(remaining)||updates<0)throw new IllegalArgumentException("finite type22 state required");}
    }
    public record Update(State state,boolean notifyOwner28,boolean selfMessage2){}
    /**64DF20 spills endpointDistance+signed16(68CC90) BEFORE the optional
     * CA0/CA4 add, then CVTTSS2SI/CVTSI2SS for primary!=2. Slot3 returns0
     * from68CC90; that admission belongs to the owner adapter, not this kernel. */
    public static State launch(Vector position,Vector forward,float speed,float distance,
            int selectedSlotRangeAddRaw,int attackStyleRaw,int rangeTypeRaw,int ca0,int ca4){
        if(!Float.isFinite(distance)||distance<0||!Float.isFinite(speed))throw new IllegalArgumentException("finite native distance/speed required");
        float remaining=(float)((double)distance+(short)selectedSlotRangeAddRaw);
        if(attackStyleRaw!=2){
            int addition=rangeTypeRaw==2?ca0:rangeTypeRaw==3?ca4:0;
            remaining=(float)((double)remaining+addition);
            remaining=(float)truncateSseI32(remaining);
        }
        return new State(position,forward,speed,remaining,0,false);
    }
    /**64E277 checks remaining BEFORE64E330 advances, then stores each
     * coordinate and remaining as float32. Never snap an overshoot to target. */
    public static Update advance(State state){
        if(state==null)throw new IllegalArgumentException("type22 state missing");
        if(state.arrived())return new Update(state,false,false);
        if(state.remaining()<=0)return new Update(new State(state.position(),state.forward(),state.speed(),state.remaining(),state.updates()+1,true),true,true);
        var p=state.position();var f=state.forward();float speed=state.speed();
        var next=new Vector((float)((double)f.x()*speed+p.x()),(float)((double)f.y()*speed+p.y()),(float)((double)f.z()*speed+p.z()));
        return new Update(new State(next,f,speed,(float)((double)state.remaining()-speed),state.updates()+1,false),false,false);
    }
    private static int truncateSseI32(float value){
        // CVTTSS2SI's indefinite result, not Java's saturating float cast.
        return value>=0x1p31f||value< -0x1p31f?Integer.MIN_VALUE:(int)value;
    }
}
