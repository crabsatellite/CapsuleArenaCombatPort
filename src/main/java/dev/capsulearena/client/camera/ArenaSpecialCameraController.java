package dev.capsulearena.client.camera;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.SpecialAttackFamily;
import dev.capsulearena.combat.SpecialAttackPhase;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;
import dev.capsulearena.vfx.SourceCrtRandom;

/** Actual-client adapter for one attributed scripted cinematic camera session. */
public final class ArenaSpecialCameraController {
    private static final float UNITS=ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    private static final float DEFAULT_PITCH=Float.intBitsToFloat(0xBEC90FDB);
    private static UnitEntity actor,rider;
    private static boolean targetLocal;
    private static int sourceWeaponId=-1;
    private static SourceSpecialCameraScriptSession session;
    private static SourceCinematicSceneEffects sceneEffects,lastSceneEffects;
    public static SourceCinematicSceneEffects sceneEffects(int actorId){
        var e=sceneEffects==null?lastSceneEffects:sceneEffects;return e!=null&&e.actorId()==actorId?e:null;
    }
    public static void recordSceneEffectSubmission(int id,int particles){
        if(sceneEffects!=null)sceneEffects.recordSubmission(id,particles);
        else if(lastSceneEffects!=null)lastSceneEffects.recordSubmission(id,particles);
    }
    public static void resetSceneEffectsForTests(){
        if(!Boolean.getBoolean("capsulearena.tests.enabled"))throw new IllegalStateException("scene diagnostics reset is test-only");
        if(sceneEffects!=null)sceneEffects.finish();sceneEffects=null;lastSceneEffects=null;
    }
    private static SourceSpecialCameraViewKernel viewKernel;
    private static SourceCrtRandom random;
    private static final SourceSpecialCameraViewKernel.View[] history=new SourceSpecialCameraViewKernel.View[4];
    private static long appliedFrames,sourceScriptInvocations,sessionStarts,cleanupCount;
    private static long targetLocalSessionStarts,lookAtCalls,nonzeroLookAtCalls,runtimeFailureCount;
    private static float lastLookAtYaw;
    private static int lastCameraCallCount;
    private static int lastScriptCombo;
    private static long lastScriptSourceTimeMillis;
    private static String lastSourceAction="";
    private static dev.capsulearena.combat.SourceScriptAnimationGate actionGate;
    private static long blockedActionUpdates;
    private static dev.capsulearena.combat.SourceCinematicTimeline cinematicTimeline;
    private static long clockEpoch,completedNativeCallbacks;
    private static int consumedSourceUpdate;
    public record ViewObservation(int actorId,int riderId,boolean targetLocal,long epoch,int sourceUpdate,
            float partial,Vec3 origin,float baseYaw,float basePitch,SourceSpecialCameraStateMachine.Snapshot state,
            SourceSpecialCameraViewKernel.View[] history,ArenaCameraController.View applied) {}
    private static ViewObservation lastViewObservation;
    public static ViewObservation lastViewObservation(){return lastViewObservation;}
    private static final java.util.List<Admission> lastAdmissions=new java.util.ArrayList<>(3);
    public record Admission(int actorId,String unitId,int weapon,boolean targetLocal,
            String prototypeSha256,long sourceTimeMillis,String token,int tailRemaining,
            int pcBefore,int pcAfter,int comboBefore,int comboAfter,
            boolean callbackActiveBefore,boolean executed,long cameraFrames,
            long clockEpoch,int sourceUpdate,int authoritativeUpdate,int initialRemainingTicks,
            boolean callbackActiveAfter,java.util.List<Integer> cameraPcs) {}
    private ArenaSpecialCameraController() {}

    public static void tick() {
        lastAdmissions.clear();
        Minecraft mc=Minecraft.getInstance();
        if(mc.player==null||mc.level==null||!(mc.player.getVehicle() instanceof UnitEntity ridden)) {clear();return;}
        Source source=findSource(mc,ridden);
        if(source==null){
            // The terminal clock snapshot survives the server's same-tick IDLE
            // transition. Consume the literal final callback before camera cleanup.
            if(session!=null&&cinematicTimeline!=null&&actor!=null&&!actor.isRemoved()
                    &&rider==ridden)tickAuthoritativeClock();
            clear();return;
        }
        var incoming=source.actor().getSourceCinematicClock();
        if(actor!=source.actor()||rider!=source.rider()||session==null||sourceWeaponId!=source.weapon()
                ||targetLocal!=source.targetLocal()||incoming!=null&&incoming.epoch()!=clockEpoch) {
            try { begin(source); }
            catch(RuntimeException exception) {
                runtimeFailureCount++;
                CapsuleArena.LOGGER.error("[Arena special camera] fail-closed session identity weapon={}",
                        source.weapon(),exception);
                clear();return;
            }
        }
        if(mc.isPaused())return;
        if(cinematicTimeline!=null){tickAuthoritativeClock();return;}
        history[0]=history[3];
        for(int substep=1;substep<=3;substep++) {
            float yaw=(float)Math.toRadians(actor.getYRot());
            viewKernel.setBaseAngles(yaw,boundSourcePitch());
            float targetYaw=assailantTargetYaw(mc,actor);
            SourceSpecialCameraScriptVm.Result result;
            int pcBefore=session.lastActionPc(),comboBefore=session.combo();
            boolean activeBefore=session.callbackActive();
            String actionToken=actor.getCombatAnimationToken();
            int tail=actor.getSourceScriptPostSequenceTicksRemaining();
            try {
                long blockedBefore=session.blockedAnimationUpdates();
                result=actionGate!=null
                        ? session.advanceSourceUpdate((sourceId,size)->random.nextInt15()%size,targetYaw,
                            (pc,name)->actionGate.completed(pc,name,actionToken,tail))
                        : session.invokeSourceScript((sourceId,size)->random.nextInt15()%size,targetYaw);
                blockedActionUpdates+=session.blockedAnimationUpdates()-blockedBefore;
            } catch(RuntimeException exception) {
                runtimeFailureCount++;
                CapsuleArena.LOGGER.error("[Arena special camera] fail-closed actor={} rider={} weapon={} targetLocal={}",
                        actor.getId(),rider.getId(),sourceWeaponId,targetLocal,exception);
                clear();return;
            }
            if(actionGate!=null)lastAdmissions.add(new Admission(actor.getId(),actor.getUnitId(),sourceWeaponId,
                    targetLocal,session.program().prototypeSha256(),session.sourceTimeMillis(),
                    actionToken,tail,pcBefore,session.lastActionPc(),comboBefore,session.combo(),
                    activeBefore,result!=null,appliedFrames,0,
                    (int)(session.sourceTimeMillis()*60/1000),-1,0,session.callbackActive(),
                    result==null?java.util.List.of():result.cameraCallPcs()));
            if(result!=null) for(var invocation:result.cameraInvocations())if(invocation.api().equals("SetAssailantLookAtRotate")) {
                lookAtCalls++;lastLookAtYaw=targetYaw;if(Math.abs(targetYaw)>1e-6)nonzeroLookAtCalls++;
            }
            if(result!=null)sourceScriptInvocations++;
            session.advanceCameraSourceUpdate();
            history[substep]=viewKernel.advance(session.snapshot(),SourceSpecialCameraViewKernel.Frame.fromYaw(yaw));
        }
        lastCameraCallCount=session.executedCameraPcs().size();
        lastScriptCombo=session.combo();
        lastScriptSourceTimeMillis=session.sourceTimeMillis();
        lastSourceAction=session.lastSourceAction();
    }

    private static void tickAuthoritativeClock(){
        var clock=actor.getSourceCinematicClock();
        if(clock==null||clock.epoch()!=clockEpoch)return;
        if(clock.sourceUpdate()<consumedSourceUpdate
                ||clock.sourceUpdate()>cinematicTimeline.terminalUpdate()){
            runtimeFailureCount++;clear();return;
        }
        try {
            for(int update=consumedSourceUpdate+1;update<=clock.sourceUpdate();update++){
                int pc=session.lastActionPc(),combo=session.combo();
                boolean active=session.callbackActive();
                long blockedBefore=session.blockedAnimationUpdates();
                float yaw=(float)Math.toRadians(actor.getYRot());
                float targetYaw=assailantTargetYaw(Minecraft.getInstance(),actor);
                var result=session.advanceNativeUpdate((id,size)->random.nextInt15()%size,targetYaw,
                        cinematicTimeline.admittedAt(update));
                if((result!=null)!=cinematicTimeline.admittedAt(update))
                    throw new IllegalStateException("cinematic replica admission/return mismatch");
                consumedSourceUpdate=update;
                blockedActionUpdates+=session.blockedAnimationUpdates()-blockedBefore;
                recordNativeResult(result,pc,combo,active,clock,targetYaw);
                if(result!=null)reportRoleNodeCalls(update);
                session.advanceCameraSourceUpdate();
                viewKernel.setBaseAngles(yaw,boundSourcePitch());
                for(int i=0;i<3;i++)history[i]=history[i+1];
                history[3]=viewKernel.advance(session.snapshot(),SourceSpecialCameraViewKernel.Frame.fromYaw(yaw));
                if(update==cinematicTimeline.terminalUpdate()){
                    if(session.callbackActive())throw new IllegalStateException("cinematic terminal callback still enabled");
                    completedNativeCallbacks++;
                }
            }
            lastCameraCallCount=session.executedCameraPcs().size();
            lastScriptCombo=session.combo();lastScriptSourceTimeMillis=session.sourceTimeMillis();
            lastSourceAction=session.lastSourceAction();
        }catch(RuntimeException exception){
            runtimeFailureCount++;
            CapsuleArena.LOGGER.error("[Arena special camera] authoritative clock replay failed",exception);
            clear();
        }
    }

    /** Node calls this client's role ran at {@code update} beyond the replicated (observer) ones. */
    private static void reportRoleNodeCalls(int update){
        var replicated=new java.util.ArrayList<Integer>();
        for(var call:cinematicTimeline.nodeCalls())if(call.sourceUpdate()==update)replicated.add(call.callPc());
        var roleOnly=new java.util.ArrayList<Integer>();
        for(int pc:session.weaponNodeCallPcs())if(!replicated.remove(Integer.valueOf(pc)))roleOnly.add(pc);
        dev.capsulearena.client.render.SourceRoleWeaponNodeCalls.report(actor.getId(),sourceWeaponId,roleOnly);
    }

    private static void recordNativeResult(SourceSpecialCameraScriptVm.Result result,int pcBefore,int comboBefore,
            boolean activeBefore,dev.capsulearena.combat.SourceCinematicTimeline.ClockSnapshot clock,float targetYaw){
        lastAdmissions.add(new Admission(actor.getId(),actor.getUnitId(),sourceWeaponId,targetLocal,
                session.program().prototypeSha256(),session.sourceTimeMillis(),
                actor.getCombatAnimationToken(),actor.getSourceScriptPostSequenceTicksRemaining(),
                pcBefore,session.lastActionPc(),comboBefore,session.combo(),activeBefore,result!=null,appliedFrames,
                clockEpoch,consumedSourceUpdate,clock.sourceUpdate(),clock.initialRemainingTicks20(),
                session.callbackActive(),result==null?java.util.List.of():result.cameraCallPcs()));
        if(result!=null){
            sourceScriptInvocations++;
            for(var invocation:result.cameraInvocations())if(invocation.api().equals("SetAssailantLookAtRotate")){
                lookAtCalls++;lastLookAtYaw=targetYaw;if(Math.abs(targetYaw)>1e-6)nonzeroLookAtCalls++;
            }
        }
    }

    private static Source findSource(Minecraft mc,UnitEntity ridden) {
        if(eligible(ridden,false))return new Source(ridden,ridden,ridden.getSyncedWeaponHudSourceWeaponId(3),false);
        UnitEntity selected=null;
        for(Entity entity:mc.level.entitiesForRendering())if(entity instanceof UnitEntity candidate
                &&candidate!=ridden&&(candidate.getSpecialPrimaryTargetId()==ridden.getId()
                    ||candidate.getSpecialAffectedTargetIds().contains(ridden.getId()))
                &&eligible(candidate,true)&&(selected==null||candidate.getId()<selected.getId()))selected=candidate;
        return selected==null?null:new Source(selected,ridden,selected.getSyncedWeaponHudSourceWeaponId(3),true);
    }
    private static boolean eligible(UnitEntity candidate,boolean targetView) {
        int weapon=candidate.getSyncedWeaponHudSourceWeaponId(3);
        SpecialAttackFamily family=candidate.getActiveSpecialAttackFamily();SpecialAttackPhase phase=candidate.getSpecialAttackPhase();
        // The camera program is the special's script, which a map special never runs: 0x6B92A0
        // case 3 enters the map states (0x6C7040 -> 0x6C73B0) and only the melee script states and
        // the ranged strike result (0x6C1610 -> 0x6C1160) reach the script runner 0x691850.
        if(family==SpecialAttackFamily.NONE||family==SpecialAttackFamily.SPECIAL_MAP_WEAPON
                ||phase==SpecialAttackPhase.IDLE||phase==SpecialAttackPhase.RECOVERY
                ||(family==SpecialAttackFamily.SPECIAL_MELEE||family==SpecialAttackFamily.SPECIAL_RANGED)
                    &&phase!=SpecialAttackPhase.CINEMATIC)return false;
        if(targetView&&(weapon==43711||weapon==43721))return false;
        var gate=gateFor(candidate);
        if(gate.declared()&&SourceSpecialCameraRegistry.runtimeProgram(weapon,gate)!=null
                &&candidate.getUnitDefinition().getCombatWeapon(3).getSourceCinematicTimeline(0)!=null
                &&candidate.getSourceCinematicClock()==null)return false;
        return SourceSpecialCameraRegistry.runtimeProgram(weapon,gate)!=null;
    }
    private static dev.capsulearena.combat.SourceScriptAnimationGate gateFor(UnitEntity entity) {
        var weapon=entity.getUnitDefinition()==null?null:entity.getUnitDefinition().getCombatWeapon(3);
        return weapon==null?dev.capsulearena.combat.SourceScriptAnimationGate.NONE:weapon.getSourceScriptAnimationGate();
    }
    private static float assailantTargetYaw(Minecraft mc,UnitEntity source) {
        Entity target=mc.level.getEntity(source.getSpecialPrimaryTargetId());if(target==null)return 0;
        var angles=SourceSpecialCameraTargetAngleKernel.fromMinecraft(
                source.getX(),source.getY(),source.getZ(),source.getYRot(),
                target.getX(),target.getY(),target.getZ());
        return angles.signedHorizontal();
    }
    private static void begin(Source source) {
        actor=source.actor();rider=source.rider();targetLocal=source.targetLocal();sourceWeaponId=source.weapon();
        var declaredGate=gateFor(actor);
        actionGate=declaredGate.declared()?declaredGate:null;
        session=new SourceSpecialCameraScriptSession(SourceSpecialCameraRegistry.runtimeProgram(sourceWeaponId,declaredGate),
                SourceCameraProfiles.requireSpecial(actor.getUnitId(),actor.getSourceSpeedMultiplier()),!targetLocal,targetLocal);
        sceneEffects=new SourceCinematicSceneEffects(actor);session.setSceneRuntime(sceneEffects);
        if(actionGate!=null&&(!actionGate.function().equals(session.program().function())
                ||!actionGate.prototypeSha256().equals(session.program().prototypeSha256())))
            throw new IllegalStateException("cinematic action/camera program identity mismatch");
        random=new SourceCrtRandom(actor.getId()*31+sourceWeaponId);
        var clock=actor.getSourceCinematicClock();
        cinematicTimeline=clock==null?null:actor.getUnitDefinition().getCombatWeapon(3)
                .getSourceCinematicTimeline(clock.initialRemainingTicks20());
        clockEpoch=clock==null?0:clock.epoch();
        consumedSourceUpdate=0;
        if(cinematicTimeline!=null){
            float targetYaw=assailantTargetYaw(Minecraft.getInstance(),actor);
            var init=session.initializeNativeCallback((id,size)->random.nextInt15()%size,targetYaw);
            recordNativeResult(init,-1,0,true,clock,targetYaw);
            reportRoleNodeCalls(0);
        }
        viewKernel=new SourceSpecialCameraViewKernel((float)Math.toRadians(actor.getYRot()),boundSourcePitch(),session.snapshot());
        var initial=viewKernel.advance(session.snapshot(),SourceSpecialCameraViewKernel.Frame.fromYaw(
                (float)Math.toRadians(actor.getYRot())));
        for(int i=0;i<4;i++)history[i]=initial;
        sessionStarts++;if(targetLocal)targetLocalSessionStarts++;lastCameraCallCount=0;
        lastScriptCombo=0;lastScriptSourceTimeMillis=0;lastSourceAction="";
    }

    private static void clear() {
        if(sceneEffects!=null){sceneEffects.finish();lastSceneEffects=sceneEffects;sceneEffects=null;}
        if(session!=null)cleanupCount++;
        actor=null;rider=null;targetLocal=false;sourceWeaponId=-1;session=null;viewKernel=null;random=null;
        actionGate=null;
        cinematicTimeline=null;clockEpoch=0;consumedSourceUpdate=0;
        for(int i=0;i<history.length;i++)history[i]=null;
        lastCameraCallCount=0;lastScriptCombo=0;lastScriptSourceTimeMillis=0;
        lastSourceAction="";
        lastViewObservation=null;
    }

    public static ArenaCameraController.View view(Camera camera,float partial) {
        Minecraft mc=Minecraft.getInstance();
        if(!active()||camera.getEntity()!=mc.player||history[0]==null)return null;
        float sub=Mth.clamp(partial,0,1)*3;int index=Math.min(2,(int)sub);float t=sub-index;
        var a=history[index];var b=history[index+1];
        var eye=lerp(a.eye(),b.eye(),t);var target=lerp(a.target(),b.target(),t);
        var sourceDirection=target.subtract(eye).normalize();
        Vec3 origin=new Vec3(Mth.lerp(partial,actor.xo,actor.getX()),
                Mth.lerp(partial,actor.yo,actor.getY()),Mth.lerp(partial,actor.zo,actor.getZ()));
        Vec3 position=origin.add(toMinecraft(eye));
        Vec3 direction=new Vec3(-sourceDirection.x(),sourceDirection.y(),sourceDirection.z()).normalize();
        float yaw=(float)Math.toDegrees(Math.atan2(-direction.x,direction.z));
        float pitch=(float)-Math.toDegrees(Math.atan2(direction.y,Math.hypot(direction.x,direction.z)));
        var applied=new ArenaCameraController.View(position,yaw,pitch,direction);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))lastViewObservation=new ViewObservation(actor.getId(),rider.getId(),targetLocal,clockEpoch,consumedSourceUpdate,partial,origin,
                (float)Math.toRadians(actor.getYRot()),boundSourcePitch(),session.snapshot(),history.clone(),applied);
        appliedFrames++;return applied;
    }
    /**493F30 reads bound unit+D9C, not a cinematic-specific default. Disable
     * clears angular RATES, not the existing pitch. Reuse the same MC input
     * carrier bridge as ordinary view; original network/auto-pitch remain separate. */
    private static float boundSourcePitch(){
        if(ArenaMouseInputController.ownsOrientation(actor))return ArenaMouseInputController.pitch();
        var player=Minecraft.getInstance().player;
        float degrees=player!=null&&player.getVehicle()==actor?player.getXRot():actor.getXRot();
        return Mth.clamp((float)Math.toRadians(degrees)+DEFAULT_PITCH,SourceCameraInputKernel.PITCH_MIN,SourceCameraInputKernel.PITCH_MAX);
    }
    public static boolean active(){Minecraft mc=Minecraft.getInstance();return session!=null&&actor!=null&&rider!=null&&mc.player!=null&&mc.player.getVehicle()==rider;}
    public static UnitEntity cinematicActor(){return active()?actor:null;}
    public static java.util.Set<Integer> cinematicParticipants(){
        if(!active())return java.util.Set.of();
        var ids=new java.util.LinkedHashSet<Integer>(actor.getSpecialAffectedTargetIds());
        ids.add(actor.getId());
        if(actor.getSpecialPrimaryTargetId()>=0)ids.add(actor.getSpecialPrimaryTargetId());
        return java.util.Set.copyOf(ids);
    }
    public static float fov(float partial){if(!active())return SourceOrbitCamera.DEFAULT_FOV;float sub=Mth.clamp(partial,0,1)*3;int i=Math.min(2,(int)sub);return Mth.lerp(sub-i,history[i].fov(),history[i+1].fov());}
    private static SourceSpecialCameraViewKernel.Vector lerp(SourceSpecialCameraViewKernel.Vector a,SourceSpecialCameraViewKernel.Vector b,float t){return new SourceSpecialCameraViewKernel.Vector(Mth.lerp(t,a.x(),b.x()),Mth.lerp(t,a.y(),b.y()),Mth.lerp(t,a.z(),b.z()));}
    private static Vec3 toMinecraft(SourceSpecialCameraViewKernel.Vector value){return new Vec3(-value.x()/UNITS,value.y()/UNITS,value.z()/UNITS);}
    public static long appliedFrames(){return appliedFrames;}
    public static long sourceScriptInvocations(){return sourceScriptInvocations;}
    public static long sessionStarts(){return sessionStarts;}
    public static long cleanupCount(){return cleanupCount;}
    public static int sourceWeaponId(){return sourceWeaponId;}
    public static int lastCameraCallCount(){return lastCameraCallCount;}
    public static int lastScriptCombo(){return lastScriptCombo;}
    public static long lastScriptSourceTimeMillis(){return lastScriptSourceTimeMillis;}
    public static String lastSourceAction(){return lastSourceAction;}
    public static boolean hasExecutedCameraPc(int pc){return session!=null&&session.executedCameraPcs().contains(pc);}
    public static boolean targetLocal(){return targetLocal;}
    public static long targetLocalSessionStarts(){return targetLocalSessionStarts;}
    public static long lookAtCalls(){return lookAtCalls;}
    public static long nonzeroLookAtCalls(){return nonzeroLookAtCalls;}
    public static float lastLookAtYaw(){return lastLookAtYaw;}
    public static long runtimeFailureCount(){return runtimeFailureCount;}
    public static long blockedActionUpdates(){return blockedActionUpdates;}
    public static int lastActionPc(){return session==null?-1:session.lastActionPc();}
    public static java.util.List<Admission> lastAdmissions(){return java.util.List.copyOf(lastAdmissions);}
    public static long completedNativeCallbacks(){return completedNativeCallbacks;}
    private record Source(UnitEntity actor,UnitEntity rider,int weapon,boolean targetLocal) {}
}
