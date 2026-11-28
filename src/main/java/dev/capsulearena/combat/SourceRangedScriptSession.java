package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import dev.capsulearena.client.camera.SourceSpecialCameraScriptVm;
import dev.capsulearena.client.camera.SourceSpecialCameraScriptVm.VectorValue;

/** Immediate ordinary Lua plan. Coordinates are SOURCE units; the caller owns
 * MC scene conversion and the three distinct native factory implementations.
 * A plan does not claim collision, network, framebuffer or audio parity. */
public final class SourceRangedScriptSession {
    private final SourceSpecialCameraScriptVm vm=new SourceSpecialCameraScriptVm();
    private int combo;
    private String pendingTraceEffect="";
    public int combo() {return combo;}
    public void beginAction() {combo=0;}
    public void restoreCombo(int value) {combo=value;}
    /** Unit +0xCF4: the SetTraceEffect path waiting for the next ray delivery (empty: none).
     * 6C9B90 stores it; only 6958E0 reads it and LAB_00696612 clears it after each ray. */
    public String pendingTraceEffect() {return pendingTraceEffect;}
    public interface Scene {
        Orientation camera();
        Orientation actorAim(); // 690550: local camera, nonlocal unit scene.
        Ray attackRay();        // original virtual+B4, not an invented muzzle ray.
        Vector nodePosition(String name);
        Vector nodeDirection(String name);
        /** IsLocalPlayer (0x0068EB50): the firing unit is this client's own pilot (CLocalPlayer). */
        default boolean localPlayer() {throw new IllegalStateException("IsLocalPlayer needs the unit's controller");}
        /** One CRT rand() draw for math.random (0x00A70007) from the unit's random stream. */
        default int luaRand() {throw new IllegalStateException("math.random needs the unit's random stream");}
        /** Read only by ChangeWeapon; a scene without a unit weapon bank cannot switch. */
        default WeaponBank weapons() {throw new IllegalStateException("ChangeWeapon needs the unit's weapon bank");}
    }
    /** What 6B9600 reads: the attack FSM's selected slot (+0x240), its slot blocks
     * (+0x24C or, in the alternate bank, +0x56C: weapon at +0xC, bullets at +0), the unit
     * record's normal weapon count (+0x247) and the unit id. */
    public interface WeaponBank {
        int selectedSlot();
        int normalWeaponCount();
        /** Weapon record id the slot holds; 0 when it has none (the record lookup fails). */
        int weaponId(int slot);
        /** Weapon record +0x6A of the slot's weapon. */
        int rangedType(int slot);
        int bullets(int slot);
        /** 68D2D0: the attack FSM is in MeleeSpecial, FunnelAttack, GuardReact, Stunned,
         * RushCharging or RushAttack. */
        boolean selectionStateBypass();
        /** The animation scan in 6B9600: a current animation named hurt_melee*. */
        boolean hurtMeleePlaying();
        int unitId();
    }
    public record Vector(float x,float y,float z) {
        private VectorValue mutable() {return new VectorValue(x,y,z);}
    }
    public record Ray(Vector position,Vector direction) {}
    /** selectedSlot: the slot ChangeWeapon left current when this factory call was made
     * (-1: the invoking slot, never switched). traceEffect: the one-shot SetTraceEffect path
     * this ray delivery consumes (empty: the weapon's own trace). */
    public record FactoryRequest(int pc,String api,String node,Ray ray,int selectedSlot,String traceEffect) {
        public FactoryRequest(int pc,String api,String node,Ray ray) {this(pc,api,node,ray,-1,"");}
    }
    /** finalSelectedSlot: the slot current after the call (-1: never switched). luaError: the
     * Lua error that ended the script early (empty when it returned normally). */
    public record Plan(List<FactoryRequest> requests,int comboBefore,int comboAfter,
                       int executedInstructions,boolean returned,Object returnValue,int finalSelectedSlot,
                       String luaError) {}

    /** 6B9600 for one Lua ChangeWeapon(n): A87310 passes A98240's integer (truncated) and three
     * false flags, so there is no forced reselect and no 0x825 message (0x6BAB20 only). Returns
     * the slot current afterwards. Relative selections (-1/-2/-3) and slot 4 load state this
     * port has not recovered and are refused explicitly. */
    public static int changeWeapon(WeaponBank bank,int current,double argument) {
        int requested=(int)argument;
        if(requested==current)return current;
        if(requested<0 || requested==4)
            throw new IllegalStateException("unrecovered ChangeWeapon selection "+requested);
        int gate=Math.min(requested,4);
        // 6B5EA0: true only for a slot whose weapon is a remote type (+0x6A 4, 6 or 7).
        boolean remote=bank.weaponId(gate)!=0 && remoteRangedType(bank.rangedType(gate));
        boolean admitted=!(remote && bank.bullets(gate)<1);
        if(!bank.selectionStateBypass() && !admitted)return current;
        int unit=bank.unitId();
        if(unit!=0x4E36 && unit!=0x4E37 && remote && bank.hurtMeleePlaying())return current;
        if(!(requested<bank.normalWeaponCount() || requested==3))return current;
        // FUN_0059D2B0 failed: the old slot is written back.
        if(bank.weaponId(requested)==0)return current;
        return requested;
    }
    public static boolean remoteRangedType(int rangedType) {return rangedType==4 || rangedType==6 || rangedType==7;}
    public static final class Orientation {
        private final VectorValue position,right,up,direction;
        public Orientation(Vector position,Vector right,Vector up,Vector direction) {
            this.position=position.mutable();this.right=right.mutable();this.up=up.mutable();this.direction=direction.mutable();
        }
        private Orientation copy() {return new Orientation(value(position),value(right),value(up),value(direction));}
        public Vector right(){return value(right);}
    }
    /** The 57 methods FUN_00A93870 registers on CUnitAttackFSM (0xA94783..0xA94D6D). The
     * binder's __index (0xA983E0) raises "can't find 'X' class variable" for any other name. */
    public static final java.util.Set<String> NATIVE_ACTOR_METHODS=java.util.Set.of(
            "RangedAttack","SpecialScriptFuncStr","RangedAttackEffectScript","SpecialTargetPos","RangedAttackProc",
            "RangedMultiAttackProc","MissileAttackProc","CreateFang","FakeMissileAttackProc","FakeHomingMissileAttackProc",
            "GetCurWeaponID","ChangeWeapon","ChangeAnim","GetPos","GetDirection","GetScale","GetUp","GetRight",
            "IsLocalPlayer","IsTargetLocalPlayer","IsTargetLocalPlayerRanged","GetTargetPlayerNum","GetTargetPlayerPos",
            "IsInvulMode","SetTraceEffect","SetTargetDamageEffect","SetTargetDamageEffSize","SetTargetDamageEffAxisY",
            "SetEnableTargetDamageEffect","PlaySwordLight","StopSwordLight","SetCheckTimer","GetCheckTimer",
            "ChangeWeaponNode","RestoreWeaponNode","SetCurCombo","AddCurCombo","GetCurCombo","SetCustomState",
            "GetCustomState","GetUnitMoveDirection","GetNodePos","GetNodeDir","GetNodeUp","SetSpecialRangedCount",
            "AddSpecialRangedCount","GetSpecialRangedCount","GetID","GetRangedAttackRay","GetCameraOrientation",
            "GetRangedAttackStartPos_A","SetAttackTargetPos","GetLockOnObjID","SetSpecialAttackFunnelEffect",
            "UnhideFunnel","AttachSpecialNode","DatachSpecialNode");
    /** A Lua error the original raises inside the script (here: an unregistered method). */
    private static final class LuaScriptError extends RuntimeException {
        LuaScriptError(String message){super(message,null,false,false);}
    }
    public Plan invoke(String function,Scene scene) {
        var program=SourceRangedScriptPrograms.get(function);
        if(program==null || scene==null)throw new IllegalArgumentException("unresolved ranged Lua "+function);
        return invoke(program,function,scene);
    }
    Plan invoke(SourceRangedScriptPrograms.Program program,String function,Scene scene) {
        List<FactoryRequest> requests=new ArrayList<>();int before=combo;
        int[] selected={-1};String[] trace={pendingTraceEffect};
        var runtime=new SourceSpecialCameraScriptVm.Runtime() {
            @Override public Object actor(){return Actor.INSTANCE;}
            @Override public int luaRand(){return scene.luaRand();}
            @Override public Object loadGlobal(String name) {
                return switch(name) { // A93870 registers the selection constants as numbers.
                    case "UNIT_WEAPON_CHANGE_FIRST" -> 0.0;
                    case "UNIT_WEAPON_CHANGE_SECOND" -> 1.0;
                    case "UNIT_WEAPON_CHANGE_THIRD" -> 2.0;
                    case "UNIT_WEAPON_CHANGE_SPECIAL" -> 3.0;
                    default -> SourceSpecialCameraScriptVm.Runtime.super.loadGlobal(name);
                };
            }
            @Override public Object callGlobal(String name,List<Object> args) {
                return switch(name) {
                    case "GetCamera" -> {arity(name,args,0);yield Camera.INSTANCE;}
                    case "ray3" -> {arity(name,args,2);yield ray(value(vector(args.get(0))),value(vector(args.get(1))));}
                    case "vec3_add", "vec3_cross" -> {
                        arity(name,args,3);var out=vector(args.get(0));var a=value(vector(args.get(1)));var b=value(vector(args.get(2)));
                        if(name.equals("vec3_add"))out.set(a.x+b.x,a.y+b.y,a.z+b.z);
                        else out.set(a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x);
                        yield out;
                    }
                    case "vec3_normalize" -> {
                        arity(name,args,2);var out=vector(args.get(0));var in=value(vector(args.get(1)));
                        double length=Math.sqrt((double)in.x*in.x+(double)in.y*in.y+(double)in.z*in.z);
                        out.set(length==0?0:(float)(in.x/length),length==0?0:(float)(in.y/length),length==0?0:(float)(in.z/length));yield out;
                    }
                    default -> throw new IllegalStateException("unresolved ranged global "+name);
                };
            }
            @Override public Object callMethod(Object receiver,String name,List<Object> args) {
                return callMethodAt(-1,receiver,name,args);
            }
            @Override public Object callMethodAt(int pc,Object receiver,String name,List<Object> args) {
                if(receiver==Camera.INSTANCE && name.equals("GetOrientation")) {
                    arity(name,args,0);return scene.camera().copy(); // A889D0/5038A0: fresh value container.
                }
                if(receiver instanceof Orientation o) {
                    if(name.equals("Right")) {
                        arity(name,args,1);float amount=((Number)args.getFirst()).floatValue();
                        o.position.set(o.position.x()+o.right.x()*amount,o.position.y()+o.right.y()*amount,o.position.z()+o.right.z()*amount);
                        return null; // 493280 translates; never rotates or mutates the real camera.
                    }
                    arity(name,args,0);
                    return switch(name) {
                        case "GetPos" -> value(o.position).mutable();case "GetRight" -> value(o.right).mutable();
                        case "GetUp" -> value(o.up).mutable();case "GetDirection" -> value(o.direction).mutable();
                        default -> throw new IllegalStateException("unresolved orientation API "+name);
                    };
                }
                if(receiver!=Actor.INSTANCE)throw new IllegalStateException("unresolved ranged method receiver "+name);
                return switch(name) {
                    case "GetCameraOrientation" -> {arity(name,args,0);yield scene.actorAim().copy();} // A89510 also copies.
                    case "GetRangedAttackRay" -> {arity(name,args,0);var r=scene.attackRay();yield ray(r.position,r.direction);}
                    case "GetCurCombo" -> {arity(name,args,0);yield combo;}
                    case "IsLocalPlayer" -> {arity(name,args,0);yield scene.localPlayer();}
                    case "AddCurCombo" -> {arity(name,args,0);combo++;yield null;}
                    case "GetNodePos", "GetNodeDir", "GetNodeUp" -> {
                        arity(name,args,1);String node=(String)args.getFirst();
                        // GetNodeUp (0x6C9EE0) reads the node matrix at +0x10/+0x14/+0x18 (0x6CA054..0x6CA07A),
                        // the same row GetNodeDir (0x699E00) reads (0x699F32..0x699F58).
                        yield name.equals("GetNodePos") ? scene.nodePosition(node).mutable() : scene.nodeDirection(node).mutable();
                    }
                    case "RangedAttackProc", "RangedMultiAttackProc" -> {
                        // Both deliver through 6958E0, which consumes and clears the pending trace.
                        arity(name,args,2);requests.add(new FactoryRequest(pc,name,(String)args.get(1),freezeRay(args.get(0)),selected[0],trace[0]));
                        trace[0]="";yield null;
                    }
                    case "MissileAttackProc" -> { // 6A7B30 never reaches 6958E0: the pending trace stays.
                        arity(name,args,2);requests.add(new FactoryRequest(pc,name,(String)args.get(1),freezeRay(args.get(0)),selected[0],""));yield null;
                    }
                    case "ChangeWeapon" -> {
                        arity(name,args,1);var bank=scene.weapons();
                        selected[0]=changeWeapon(bank,selected[0]<0?bank.selectedSlot():selected[0],((Number)args.getFirst()).doubleValue());
                        yield null;
                    }
                    case "SetTraceEffect" -> {arity(name,args,1);trace[0]=(String)args.getFirst();yield null;} // 6C9B90
                    case "CreateFang" -> {arity(name,args,1);requests.add(new FactoryRequest(pc,name,(String)args.getFirst(),null));yield null;}
                    default -> {
                        if(!NATIVE_ACTOR_METHODS.contains(name))
                            throw new LuaScriptError("can't find '"+name+"' class variable. (forgot registering class variable ?)");
                        throw new IllegalStateException("unresolved ranged actor API "+name);
                    }
                };
            }
        };
        try {
            var result=vm.executeImmediate(program.bytecode(),runtime,Math.max(1024,program.codeWords().size()*4));
            if(!result.returned())throw new IllegalStateException("ranged Lua fell through "+function);
            pendingTraceEffect=trace[0];
            return new Plan(List.copyOf(requests),before,combo,result.executedInstructions(),result.returned(),result.returnValue(),selected[0],"");
        } catch(LuaScriptError error) {
            // 0x692EF0/0x692F60 call lua_pcall: the error ends the script silently (no _ALERT is
            // defined), everything it already did stands (shots, combo, selection, pending trace)
            // and the wrapper's result is 0.
            pendingTraceEffect=trace[0];
            return new Plan(List.copyOf(requests),before,combo,-1,false,0.0,selected[0],error.getMessage());
        } catch(RuntimeException error) {combo=before;throw error;}
    }
    private static Map<Object,Object> ray(Vector position,Vector direction) {
        Map<Object,Object> map=new LinkedHashMap<>();map.put("pos",position.mutable());map.put("dir",direction.mutable());return map;
    }
    private static Ray freezeRay(Object object) {
        if(!(object instanceof Map<?,?> map))throw new IllegalStateException("missing ranged Lua ray");
        return new Ray(value(vector(map.get("pos"))),value(vector(map.get("dir"))));
    }
    private static VectorValue vector(Object o) {
        if(o instanceof VectorValue v)return v;throw new IllegalStateException("missing ranged Lua vector");
    }
    private static Vector value(VectorValue v) {return new Vector(v.x(),v.y(),v.z());}
    private static void arity(String api,List<Object> args,int n) {
        if(args.size()!=n)throw new IllegalStateException("ranged Lua signature drift "+api+" argc="+args.size());
    }
    private enum Actor {INSTANCE}
    private enum Camera {INSTANCE}
}
