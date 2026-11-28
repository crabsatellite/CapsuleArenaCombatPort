package dev.capsulearena.combat;

import java.util.*;
import dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.TargetEffectInvocation;
import dev.capsulearena.client.camera.SourceSpecialCameraScriptVm.VectorValue;
import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;

/** Exact +BC0/+D1C/+D38/+D44 writers. Empty override means weapon fallback,
 * not disabled. A scalar is NOT the Lua class/vector3 size argument. */
public final class SourceCinematicTargetEffect {
    private SourceCinematicTargetEffect(){}
    public record State(boolean enabled,String path,Vec3 scale,boolean scaleKnown,boolean axisY) {
        public static State initial(){return new State(true,"",Vec3.ZERO,false,false);}
        public State apply(TargetEffectInvocation call){
            var a=call.arguments();if(a.size()!=1)throw new IllegalStateException("target effect signature changed");var v=a.getFirst();
            return switch(call.api()){
                case "SetTraceEffect" -> this; // CF4 owns a different state; do not substitute it for D1C impact.
                case "SetTargetDamageEffect" -> {if(!(v instanceof String text))throw new IllegalStateException("target effect path must be string");yield new State(enabled,text,scale,scaleKnown,axisY);}
                case "SetTargetDamageEffSize" -> {if(!(v instanceof VectorValue vec)||!Float.isFinite(vec.x())||!Float.isFinite(vec.y())||!Float.isFinite(vec.z()))throw new IllegalStateException("target effect size must be vector3, not scalar");yield new State(enabled,path,new Vec3(vec.x(),vec.y(),vec.z()),true,axisY);}
                case "SetTargetDamageEffAxisY" -> new State(enabled,path,scale,scaleKnown,flag(v));
                case "SetEnableTargetDamageEffect" -> new State(flag(v),path,scale,scaleKnown,axisY);
                default -> throw new IllegalStateException("unattributed target effect setter "+call.api());
            };
        }
        private static boolean flag(Object value){if(!(value instanceof Boolean flag))throw new IllegalStateException("target effect flag must be bool");return flag;}
        public State afterRay(){return new State(enabled,"",scale,scaleKnown,axisY);}
    }
    public static State at(List<TargetEffectInvocation> calls,int update){
        var state=State.initial();for(var call:calls){if(call.sourceUpdate()>update)break;state=state.apply(call);}return state;
    }
    public record PointPlan(boolean active,String path,Vec3 scale,Vec3 position,Vec3 forward,Vec3 up,boolean nativeInitFlag){}
    /** 698080 point consumer: no ray backoff and no invented scale multiplier.
     * AxisY is deliberately irrelevant to this branch; ray6958E0 is separate. */
    public static PointPlan point(State state,String builtin,float builtinScale,Vec3 point){
        String path=state.path().isEmpty()?(builtin==null?"":builtin):state.path();
        boolean active=state.enabled()&&!path.isEmpty();
        if(active&&!state.path().isEmpty()&&!state.scaleKnown())throw new IllegalStateException("positive target override has no authenticated size writer");
        Vec3 scale=state.path().isEmpty()?new Vec3(builtinScale,builtinScale,builtinScale):state.scale();
        return new PointPlan(active,path,scale,point,new Vec3(0,0,1),new Vec3(0,1,0),true);
    }
    /** Literal6C79C0 rangeType1 visual point, before698080. Inputs are MC world
     * vectors; source lengths use the shared40-unit adapter once. */
    public static Vec3 meleePoint(Vec3 owner,Vec3 forward,float unitScale,Vec3 bipcore,Vec3 target){
        if(bipcore!=null){var delta=target.subtract(bipcore);var direction=delta.length()==0?Vec3.ZERO:delta.normalize();return bipcore.add(direction.scale(unitScale*80.0/6.0/ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK));}
        return owner.add(forward.scale(unitScale*60.0/6.0/ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK))
                .add(new Vec3(0,unitScale*10.0/ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK,0));
    }
    /** 6C79C0 message5 point branch does NOT query Bipcore/T_node_01.
     * The third698080 argument3 is a word-side multiplier, not an FX scale. */
    public static Vec3 terminalMeleePoint(Vec3 owner,Vec3 forward,float unitScale){
        return owner.add(forward.scale(unitScale*60.0/6.0/ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK))
                .add(new Vec3(0,unitScale*10.0/ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK,0));
    }
    /** Ranged6C85D0(1) sends final HP but has no contact FX/audio branch. */
    public static boolean presentationMessage(SpecialAttackFamily family,int message){
        return message==1&&(family==SpecialAttackFamily.SPECIAL_MELEE||family==SpecialAttackFamily.SPECIAL_RANGED)
                ||message==5&&family==SpecialAttackFamily.SPECIAL_MELEE;
    }
    public enum CallbackResult { EMPTY, TRUE, FALSE, UNRESOLVED }
    public enum ContactBranch { POINT, RAY, SCRIPT_OWNS, NONE, UNRESOLVED }
    /**6C85D0(0): one rand()%9C0 selection, not one FX for each final-HP
     * victim. The CRT stream/seed is supplied by the caller, never inferred. */
    public static int rangedPresentationTarget(List<Integer> roster,int sourceRandomRaw){
        if(roster==null||roster.isEmpty()||roster.size()>12||sourceRandomRaw<0||sourceRandomRaw>SourceAttackRandom.RAND_MAX)
            throw new IllegalArgumentException("positive bounded source roster and CRT rand required");
        return roster.get(sourceRandomRaw%roster.size());
    }
    /**6C79C0/6C8BE0 clear B6C immediately before each admitted parent Lua
     * callback. No setter in that invocation means empty, not the prior action's
     * callback. Catch-up rendering binds the action-entry admission, not latest S2C. */
    public static dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.SpecialCallbackInvocation callbackAt(
            List<dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.SpecialCallbackInvocation> calls,
            Set<Integer> parentInvocations,int actionEntryUpdate){
        int admission=parentInvocations.stream().filter(u->u<=actionEntryUpdate).mapToInt(Integer::intValue).max().orElse(-1);
        dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.SpecialCallbackInvocation result=null;
        for(var call:calls)if(call.sourceUpdate()==admission)result=call;
        return result;
    }
    /**6C79C0/6C85D0 B6C gate, separate from CF4/BC0. A true script return
     * suppresses the generic consumer; it does NOT prove the script's own
     * custom FX/factory body was executed by Minecraft. */
    public static ContactBranch contactBranch(int message,int rangeType,CallbackResult callback){
        Objects.requireNonNull(callback);
        if(message!=1&&message!=5)throw new IllegalArgumentException("not a cinematic contact message");
        if(rangeType==1)return ContactBranch.POINT;
        return switch(callback){
            case EMPTY -> message==1?ContactBranch.RAY:ContactBranch.NONE;
            case TRUE -> ContactBranch.SCRIPT_OWNS;
            case FALSE -> ContactBranch.RAY;
            case UNRESOLVED -> ContactBranch.UNRESOLVED;
        };
    }
    public record RayPlan(boolean traceActive,String tracePath,Vec3 start,Vec3 traceScale,
        boolean impactActive,String impactPath,Vec3 impactPosition,Vec3 impactScale,Vec3 forward,Vec3 up,boolean impactNativeInitFlag){}
    /** Literal6958E0. Do not insert vertical billboard or normalize supplied up.
     * Custom target override is cleared by the caller AFTER each native ray. */
    public static RayPlan ray(State state,String trace,String builtin,float builtinScale,Vec3 start,Vec3 end){
        var delta=end.subtract(start);double length=delta.length();var direction=length==0?Vec3.ZERO:delta.scale(1/length);
        var up=new Vec3(0,1,0);var right=up.cross(direction);up=direction.cross(right);
        String path=state.path().isEmpty()?(builtin==null?"":builtin):state.path();
        boolean impact=state.enabled()&&!path.isEmpty();
        Vec3 scale=state.path().isEmpty()?new Vec3(builtinScale,builtinScale,builtinScale):state.scale();
        var impactDirection=direction;var impactUp=up;
        if(!state.path().isEmpty()&&state.axisY()){
            var horizontal=new Vec3(direction.x(),0,direction.z());impactDirection=horizontal.length()==0?Vec3.ZERO:horizontal.normalize();impactUp=new Vec3(0,1,0);
        }
        return new RayPlan(trace!=null&&!trace.isEmpty(),trace==null?"":trace,start,
            new Vec3(1,1,length*ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK/215.0),impact,path,
            end.subtract(impactDirection.scale(5.0/ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK)),scale,impactDirection,impactUp,state.path().isEmpty());
    }
}
