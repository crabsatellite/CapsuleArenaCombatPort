package dev.capsulearena.client.camera;

import java.util.ArrayList;
import java.util.List;

/** Session-owned script state; rendering and source-update ordering stay explicit. */
public final class SourceSpecialCameraScriptSession {
    private static final Object ACTOR = new Object();
    private static final Object CAMERA = new Object();
    private static final Object GAME = new Object();
    private static final Object EFFECT = new Object();
    private static final Object PLAYER = new Object();
    public record EffectHandle(int id) {}
    public record SceneInvocation(long sourceUpdate,int pc,String api,int effectHandle,List<Object> arguments) {}
    public record SceneQuery(long sourceUpdate,int pc,String api,SourceSpecialCameraScriptVm.VectorValue value) {}
    public record TargetEffectInvocation(long sourceUpdate,int pc,String api,List<Object> arguments) {}
    public record SpecialCallbackInvocation(long sourceUpdate,int pc,String function) {}
    private static final java.util.Set<String> TARGET_EFFECT_APIS=java.util.Set.of(
        "SetTargetDamageEffect","SetTargetDamageEffSize","SetTargetDamageEffAxisY","SetEnableTargetDamageEffect","SetTraceEffect");
    public interface SceneRuntime {
        default SourceSpecialCameraScriptVm.VectorValue position(){return new SourceSpecialCameraScriptVm.VectorValue(0,0,0);}
        default SourceSpecialCameraScriptVm.VectorValue right(){return new SourceSpecialCameraScriptVm.VectorValue(1,0,0);}
        default SourceSpecialCameraScriptVm.VectorValue up(){return new SourceSpecialCameraScriptVm.VectorValue(0,1,0);}
        default SourceSpecialCameraScriptVm.VectorValue direction(){return new SourceSpecialCameraScriptVm.VectorValue(0,0,1);}
        default void queried(SceneQuery query) {}
        void invoke(SceneInvocation event);
    }
    private SceneRuntime sceneRuntime;
    private final List<SceneInvocation> sceneInvocations=new ArrayList<>();
    private final List<TargetEffectInvocation> targetEffectInvocations=new ArrayList<>();
    private final List<SpecialCallbackInvocation> specialCallbackInvocations=new ArrayList<>();
    private int effectHandleSequence;
    public void setSceneRuntime(SceneRuntime value){sceneRuntime=value;}
    public List<SceneInvocation> sceneInvocations(){return List.copyOf(sceneInvocations);}
    public List<TargetEffectInvocation> targetEffectInvocations(){return List.copyOf(targetEffectInvocations);}
    public List<SpecialCallbackInvocation> specialCallbackInvocations(){return List.copyOf(specialCallbackInvocations);}
    private void recordScene(int pc,String name,int effect,List<Object> arguments){
        var event=new SceneInvocation(sourceUpdateCount,pc,name,effect,java.util.Collections.unmodifiableList(new ArrayList<>(arguments)));
        sceneInvocations.add(event);if(sceneRuntime!=null)sceneRuntime.invoke(event);
    }

    private final SourceSpecialCameraRegistry.RoleProfile program;
    private final SourceSpecialCameraStateMachine camera;
    private final SourceSpecialCameraScriptVm vm = new SourceSpecialCameraScriptVm();
    private final SessionRuntime runtime;
    private long sourceUpdateCount;
    private long sourceTimeMillis;
    private final List<Integer> executedCameraPcs = new ArrayList<>();
    private final List<SessionCameraInvocation> cameraInvocations = new ArrayList<>();
    private boolean callbackActive = true;
    private long blockedAnimationUpdates;
    private final List<Integer> actionCallPcs = new ArrayList<>();
    private final List<Integer> weaponNodeCallPcs = new ArrayList<>();
    private boolean nativeInitialized;
    @FunctionalInterface public interface ActionCompletion {
        boolean completed(int callPc, String sourceAction);
    }

    public SourceSpecialCameraScriptSession(
            int sourceWeaponId, String role,
            SourceSpecialCameraStateMachine.NormalProfile normal,
            boolean localPlayer, boolean targetLocalPlayer) {
        this(requireProgram(sourceWeaponId,role),normal,localPlayer,targetLocalPlayer);
    }

    private static SourceSpecialCameraRegistry.RoleProfile requireProgram(int sourceWeaponId,String role) {
        var weapon = SourceSpecialCameraRegistry.profile(sourceWeaponId);
        if (weapon == null || role == null || !weapon.roles().containsKey(role)) {
            throw new IllegalArgumentException("missing attributed source camera program");
        }
        return weapon.roles().get(role);
    }

    public SourceSpecialCameraScriptSession(SourceSpecialCameraRegistry.RoleProfile program,
            SourceSpecialCameraStateMachine.NormalProfile normal,
            boolean localPlayer, boolean targetLocalPlayer) {
        if(program==null)throw new IllegalArgumentException("missing attributed source camera program");
        this.program = program;
        this.camera = new SourceSpecialCameraStateMachine(normal);
        this.runtime = new SessionRuntime(localPlayer, targetLocalPlayer);
    }

    /** Ungated VM oracle invocation; callers supply the invocation schedule explicitly. */
    public SourceSpecialCameraScriptVm.Result invokeSourceScript(
            SourceSpecialCameraCommandAdapter.ChoiceResolver choices,
            float assailantTargetYawRadians) {
        sourceUpdateCount++;
        sourceTimeMillis = sourceUpdateCount * 1000L / 60L;
        runtime.nowMillis = sourceTimeMillis;
        return execute(choices, assailantTargetYawRadians);
    }

    /** Native combo callbacks poll only after the current action's completion event.
     * Wall time and camera interpolation still advance while Lua admission is blocked. */
    public SourceSpecialCameraScriptVm.Result advanceSourceUpdate(
            SourceSpecialCameraCommandAdapter.ChoiceResolver choices,
            float assailantTargetYawRadians, ActionCompletion completion) {
        sourceUpdateCount++;
        sourceTimeMillis = sourceUpdateCount * 1000L / 60L;
        runtime.nowMillis = sourceTimeMillis;
        if (!callbackActive) return null;
        if (runtime.lastActionPc >= 0 && !completion.completed(runtime.lastActionPc, runtime.lastSourceAction)) {
            blockedAnimationUpdates++;
            return null;
        }
        var result = execute(choices, assailantTargetYawRadians);
        callbackActive = result.returnValue() != null && !Boolean.FALSE.equals(result.returnValue());
        return result;
    }

    /** Combo Init calls Lua at the current instant; it does not advance game time. */
    public SourceSpecialCameraScriptVm.Result initializeNativeCallback(
            SourceSpecialCameraCommandAdapter.ChoiceResolver choices, float targetYaw) {
        if(nativeInitialized || sourceUpdateCount!=0)
            throw new IllegalStateException("cinematic initialization replay");
        nativeInitialized=true;
        var result=execute(choices,targetYaw);
        callbackActive=result.returnValue()!=null&&!Boolean.FALSE.equals(result.returnValue());
        return result;
    }

    /** A caller supplies the real completed-handle admission, including the
     * preparation handle before the first ChangeAnim. */
    public SourceSpecialCameraScriptVm.Result advanceNativeUpdate(
            SourceSpecialCameraCommandAdapter.ChoiceResolver choices,float targetYaw,boolean completedHandle) {
        if(!nativeInitialized)throw new IllegalStateException("cinematic callback not initialized");
        sourceUpdateCount++;
        sourceTimeMillis=sourceUpdateCount*1000L/60L;
        runtime.nowMillis=sourceTimeMillis;
        if(!callbackActive)return null;
        if(!completedHandle){blockedAnimationUpdates++;return null;}
        var result=execute(choices,targetYaw);
        callbackActive=result.returnValue()!=null&&!Boolean.FALSE.equals(result.returnValue());
        return result;
    }

    private SourceSpecialCameraScriptVm.Result execute(
            SourceSpecialCameraCommandAdapter.ChoiceResolver choices, float assailantTargetYawRadians) {
        actionCallPcs.clear();
        weaponNodeCallPcs.clear();
        sceneInvocations.clear();
        targetEffectInvocations.clear();
        specialCallbackInvocations.clear();
        var result = vm.execute(program, runtime, camera, choices,
                assailantTargetYawRadians, Math.max(4096,
                        program.codeWords().size() * 8));
        executedCameraPcs.addAll(result.cameraCallPcs());
        for(var invocation:result.cameraInvocations())
            cameraInvocations.add(new SessionCameraInvocation(sourceUpdateCount,invocation));
        return result;
    }

    public void advanceCameraSourceUpdate() { camera.advanceSourceUpdate(); }
    public SourceSpecialCameraStateMachine.Snapshot snapshot() { return camera.snapshot(); }
    public int combo() { return runtime.combo; }
    public int customState() { return runtime.customState; }
    public long sourceTimeMillis() { return sourceTimeMillis; }
    public long timerDeadlineMillis() { return runtime.timerDeadline; }
    public String lastSourceAction() { return runtime.lastSourceAction; }
    public int lastActionPc() { return runtime.lastActionPc; }
    public long blockedAnimationUpdates() { return blockedAnimationUpdates; }
    public boolean callbackActive() { return callbackActive; }
    public List<Integer> actionCallPcs(){return List.copyOf(actionCallPcs);}
    public List<Integer> weaponNodeCallPcs(){return List.copyOf(weaponNodeCallPcs);}
    public List<Integer> executedCameraPcs() { return List.copyOf(executedCameraPcs); }
    public List<SessionCameraInvocation> cameraInvocations() { return List.copyOf(cameraInvocations); }
    public SourceSpecialCameraRegistry.RoleProfile program() { return program; }
    public record SessionCameraInvocation(long sourceUpdate,
            SourceSpecialCameraScriptVm.CameraInvocation invocation) {}

    private final class SessionRuntime implements SourceSpecialCameraScriptVm.Runtime {
        private final boolean localPlayer, targetLocalPlayer;
        private int combo, customState;
        private long nowMillis, timerDeadline;
        private String lastSourceAction = "";
        private int lastActionPc = -1;
        private SessionRuntime(boolean localPlayer, boolean targetLocalPlayer) {
            this.localPlayer = localPlayer; this.targetLocalPlayer = targetLocalPlayer;
        }
        @Override public Object actor() { return ACTOR; }
        @Override public Object callMethodAt(int pc, Object receiver, String name, List<Object> arguments) {
            Object result = callMethod(receiver, name, arguments);
            if(receiver==ACTOR&&TARGET_EFFECT_APIS.contains(name))
                targetEffectInvocations.add(new TargetEffectInvocation(sourceUpdateCount,pc,name,List.copyOf(arguments)));
            if(receiver==ACTOR&&name.equals("SpecialScriptFuncStr")){
                if(arguments.size()!=1||!(arguments.getFirst() instanceof String function)||function.length()>49)
                    throw new IllegalStateException("literal B6C callback string signature/capacity changed");
                specialCallbackInvocations.add(new SpecialCallbackInvocation(sourceUpdateCount,pc,function));
            }
            if(sceneRuntime!=null&&receiver==ACTOR&&result instanceof SourceSpecialCameraScriptVm.VectorValue v
                    &&java.util.Set.of("GetPos","GetRight","GetUp","GetDirection").contains(name))
                sceneRuntime.queried(new SceneQuery(sourceUpdateCount,pc,name,new SourceSpecialCameraScriptVm.VectorValue(v.x(),v.y(),v.z())));
            if(receiver instanceof EffectHandle effect)recordScene(pc,name,effect.id(),arguments);
            else if(receiver==ACTOR&&("AttachSpecialNode".equals(name)||"DatachSpecialNode".equals(name)))
                recordScene(pc,name,0,arguments);
            if ("ChangeAnim".equals(name) || "ChangeAni".equals(name)) {
                lastActionPc = pc;
                actionCallPcs.add(pc);
            }
            if("ChangeWeapon".equals(name)||"ChangeWeaponNode".equals(name)||"RestoreWeaponNode".equals(name))
                weaponNodeCallPcs.add(pc);
            return result;
        }
        @Override public Object callGlobalAt(int pc,String name,List<Object> arguments){
            Object result=callGlobal(name,arguments);
            if("CreateEffectObject".equals(name))recordScene(pc,name,((EffectHandle)result).id(),arguments);
            else if(("AddGlobalObject".equals(name)||"DeleteEffectObject".equals(name))
                    &&!arguments.isEmpty()&&arguments.getFirst() instanceof EffectHandle effect)
                recordScene(pc,name,effect.id(),arguments);
            return result;
        }
        @Override public Object callGlobal(String name, List<Object> arguments) {
            return switch (name) {
                case "GetCamera", "GetMoveCamera" -> CAMERA;
                case "GetGameInterface" -> GAME;
                case "CreateEffectObject" -> new EffectHandle(++effectHandleSequence);
                case "CreateEffect", "CreateEffectA", "CreateNpc", "CreateRemoteNpc",
                     "CreateBlock", "CreateDummyPlayer" -> EFFECT;
                case "GetPlayer" -> PLAYER;
                case "GetNumPlayer" -> 0.0;
                default -> null;
            };
        }
        @Override public Object callMethod(Object receiver, String name,
                                           List<Object> arguments) {
            return switch (name) {
                case "GetCurCombo" -> (double) combo;
                case "AddCurCombo" -> { combo++; yield null; }
                case "GetCustomState" -> (double) customState;
                case "SetCustomState" -> {
                    customState = integer(arguments, 0); yield null;
                }
                case "SetCheckTimer", "SetCheckTime" -> {
                    timerDeadline = nowMillis + integer(arguments, 0); yield null;
                }
                case "GetCheckTimer", "GetCheckTime" -> nowMillis >= timerDeadline;
                case "IsLocalPlayer" -> localPlayer;
                case "IsTargetLocalPlayer", "IsTargetLocalPlayerRanged" -> targetLocalPlayer;
                case "GetPos" -> sceneRuntime==null?new SourceSpecialCameraScriptVm.VectorValue(0, 0, 0):sceneRuntime.position();
                case "GetRight" -> sceneRuntime==null?new SourceSpecialCameraScriptVm.VectorValue(1, 0, 0):sceneRuntime.right();
                case "GetUp" -> sceneRuntime==null?new SourceSpecialCameraScriptVm.VectorValue(0, 1, 0):sceneRuntime.up();
                // Native LAB_68D220 returns owner-transform+6C, not world +Z.
                case "GetDirection" -> sceneRuntime==null?new SourceSpecialCameraScriptVm.VectorValue(0, 0, 1):sceneRuntime.direction();
                case "GetID" -> 0.0;
                case "GetPlayer" -> PLAYER;
                case "GetNumPlayer" -> 0.0;
                case "GetCamera", "GetMoveCamera" -> CAMERA;
                case "GetGameInterface" -> GAME;
                case "CreateEffectObject", "CreateEffect", "CreateEffectA",
                     "CreateNpc", "CreateRemoteNpc", "CreateBlock",
                     "CreateDummyPlayer" -> EFFECT;
                case "ChangeAnim", "ChangeAni" -> {
                    lastSourceAction = arguments.isEmpty()
                            ? "" : String.valueOf(arguments.get(0)); yield null;
                }
                case "GetLookAt" -> new SourceSpecialCameraScriptVm.VectorValue(0, 0, 1);
                case "GetRotateMode" -> 0.0;
                case "GetCurRotVert", "GetCurRotHorz" -> 0.0;
                default -> null;
            };
        }
        private static int integer(List<Object> arguments, int index) {
            if (index >= arguments.size() || !(arguments.get(index) instanceof Number number)) {
                throw new IllegalStateException("source camera session numeric argument missing");
            }
            return number.intValue();
        }
    }
}
