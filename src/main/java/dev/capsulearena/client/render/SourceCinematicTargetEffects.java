package dev.capsulearena.client.render;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.LivingEntity;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.animation.obs.ObsAnimationData;
import dev.capsulearena.combat.*;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.vfx.*;

/** Animation-message-driven special contact PRESENTATION. No HP, ordinary
 * damage/hurt packets or collision. Captured0C owns a separate source-backed
 * control0 victim pose re-entry, including its real OBS events. Works for every
 * rendered cinematic owner, including spectators without a camera session. */
public final class SourceCinematicTargetEffects {
    private SourceCinematicTargetEffects(){}
    private record Identity(UUID owner,long epoch,String form,int action,int frame,int ordinal){}
    private record Role(SourceCinematicTimeline timeline,boolean local,boolean target){}
    private record Pending(UnitEntity owner,Identity identity,String token,int message,long obsMessageNanos,int update,int setterUpdate,SourceCinematicTimeline timeline,
        List<dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.TargetEffectInvocation> calls,
        List<dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.SpecialCallbackInvocation> callbacks){}
    private static final class RuntimeState {
        long epoch=Long.MIN_VALUE;int cursor,callbackAdmission=-1;String callback="";
        dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.SpecialCallbackInvocation callbackSite;
        LivingEntity capturedTarget;
        SourceAttackRandom random;
        SourceCinematicCallbackSession callbackSession;
        String callbackOpenReason="";
        int selectionRaw=-1;List<Integer> roster=List.of();
        SourceCinematicTargetEffect.State value=SourceCinematicTargetEffect.State.initial();
        SourceCinematicTraceOverride trace=SourceCinematicTraceOverride.initial();
    }
    private static final Map<UUID,RuntimeState> STATES=new HashMap<>();
    private static final Set<Identity> SEEN=new HashSet<>();
    private static final List<Pending> PENDING=new ArrayList<>();
    private static final Map<Role,List<dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.TargetEffectInvocation>> ROLE_CACHE=new HashMap<>();
    private static final Map<Role,List<dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.SpecialCallbackInvocation>> CALLBACK_CACHE=new HashMap<>();
    private static final Map<Integer,List<Observation>> OBSERVED=new HashMap<>();
    private record Arrival(Pending release,int objectId,int expiry,int selected,
        dev.capsulearena.data.UnitDefinition.CombatWeapon weapon,List<Integer> roster){}
    private static final List<Arrival> ARRIVALS=new ArrayList<>();
    private static Object levelIdentity;
    public static final class Observation {
        public final int owner,target,action,frame,ordinal,message,sourceUpdate,setterUpdate,effectId;
        public final int selectedSlot,selectedWeapon,member,traceEffectId,rangeType;
        public final String node,branch,tracePath;
        public final long epoch;public final String form,token,path,disposition;
        public final SourceCinematicTargetEffect.State state;public final Vec3 ownerPosition,targetPosition,bipcore,point;
        public final float physicalYaw;
        public final long obsMessageNanos,contactNanos;
        public MechVfx.SourceNodePosition nodePosition;
        public SourceCinematicTraceOverride traceState;
        public String callbackFunction="",callbackDisposition="";
        public String callbackUnsupportedReason="";
        public SourceCinematicCallbackSession.Execution callbackExecution;
        public int deliveryObjectId=-1,deliveryReleaseUpdate=-1,deliveryExpiryUpdate=-1;
        public int deliveryEventSourceUpdate=-1,deliveryObservedSourceUpdate=-1;
        public int deliveryNativeMessage=-1;
        public SourceCinematicMissileMotion.State deliveryState;
        private transient dev.capsulearena.entity.ArenaProjectileEntity deliveryObject;
        public DeliverySceneSnapshot deliveryScene;
        public DeliverySceneSnapshot deliverySceneAtEvent;
        public String deliveryCoordinates="";
        public String deliveryArrivalDisposition="";
        public SourceCinematicVictimReactions.ContactReceipt victimReaction;
        public int arrivalWordId=-1;
        public List<CallbackTargetChoice> callbackTargetChoices=List.of();
        public int presentationSelectionRaw=-1;
        public List<Integer> presentationRoster=List.of();
        public String selectionScope="";
        public String soundDisposition="",soundPath="";public boolean soundSourceAdmitted;
        private transient dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance voice;
        public SoundSnapshot sound;
        public long drawCalls,submittedParticles;
        public long traceDrawCalls,traceSubmittedParticles;
        private Observation(Pending p,int target,int id,String path,String disposition,Vec3 source,Vec3 victim,Vec3 bipcore,Vec3 point,
                SourceCinematicTargetEffect.State state,int slot,int weapon,int member,int range,String node,String branch,int traceId,String tracePath){
            owner=p.owner().getId();this.target=target;effectId=id;form=p.identity.form();epoch=p.identity.epoch();action=p.identity.action();frame=p.identity.frame();ordinal=p.identity.ordinal();message=p.message();sourceUpdate=p.update();setterUpdate=p.setterUpdate();token=p.token();this.state=state;this.path=path;this.disposition=disposition;ownerPosition=source;targetPosition=victim;this.bipcore=bipcore;this.point=point;
            selectedSlot=slot;selectedWeapon=weapon;this.member=member;rangeType=range;this.node=node;this.branch=branch;traceEffectId=traceId;this.tracePath=tracePath;
            physicalYaw=p.owner().getYRot();obsMessageNanos=p.obsMessageNanos();contactNanos=System.nanoTime();
        }
    }
    /** Actual scene/renderer counters; a renderer invocation alone is not a
     * submitted model, and neither counter asserts original pixel parity. */
    public record DeliverySceneSnapshot(int objectId,UUID objectUuid,String modelPath,
        float event3ScaleRaw,Float actualSubmittedModelScale,int renderedFrames,
        long modelDraws,Vec3 currentPosition,boolean removed){}
    public record SoundSnapshot(dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance.SourceEvent sourceEvent,
        long handle,long requestedHandle,int slot,float gain,float pan,int bus,boolean relative,String attenuation,String category,
        boolean retired,dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance.ChannelStartObservation channel,
        dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance.HostRejectionObservation rejection,
        dev.capsulearena.client.audio.SourceSoundStartFence.Snapshot startFence,
        dev.capsulearena.client.audio.Source2DSoundPreparation.Observation preparation,
        dev.capsulearena.client.audio.Source2DSoundPreparation.HostObservation preparedHost){}
    public record CallbackTargetChoice(String api,boolean randomTarget,int seedBefore,int raw,int seedAfter,
        List<Integer> roster,int target,String targetScope){}
    public static void beginWorldFrame(){
        var mc=Minecraft.getInstance();if(levelIdentity!=mc.level){clear();levelIdentity=mc.level;}
        SourceCinematicVictimReactions.beginWorldFrame();
        SourceCinematicMissiles.advance();
        flushArrivals();
        PENDING.clear();
        if(mc.level!=null){
            var ids=new HashSet<UUID>();for(var e:mc.level.entitiesForRendering())if(e instanceof UnitEntity g){
                ids.add(g.getUUID());var clock=g.getSourceCinematicClock();
                if(clock!=null)SEEN.removeIf(k->k.owner.equals(g.getUUID())&&k.epoch!=clock.epoch());
                if(clock==null||g.getSpecialAttackPhase()!=SpecialAttackPhase.CINEMATIC){STATES.remove(g.getUUID());continue;}
                var live=runtime(g,clock.epoch());
                var target=mc.level.getEntity(g.getSpecialPrimaryTargetId());
                if(target instanceof LivingEntity victim)live.capturedTarget=victim;
            }
            SEEN.removeIf(k->!ids.contains(k.owner));
            STATES.keySet().removeIf(k->!ids.contains(k));
        }
    }
    public static void attackPoint(UnitEntity owner,ObsAnimationData action,int frame,int ordinal){
        enqueue(owner,action,frame,ordinal,1);
    }
    public static void terminalMessage(UnitEntity owner,ObsAnimationData action,int frame,int ordinal){
        enqueue(owner,action,frame,ordinal,5);
    }
    private static RuntimeState runtime(UnitEntity owner,long epoch){
        var live=STATES.computeIfAbsent(owner.getUUID(),k->new RuntimeState());
        if(live.epoch!=epoch){
            live.epoch=epoch;live.cursor=0;live.callbackAdmission=-1;live.callback="";live.callbackSite=null;live.capturedTarget=null;
            // Explicit MC view-local seed adapter. The native CRT recurrence is
            // preserved, not the unobserved original thread's global schedule.
            live.random=new SourceAttackRandom(Objects.hash(owner.getUUID(),epoch));
            live.callbackSession=new SourceCinematicCallbackSession();
            live.value=SourceCinematicTargetEffect.State.initial();live.trace=SourceCinematicTraceOverride.initial();
        }
        return live;
    }
    private static void enqueue(UnitEntity owner,ObsAnimationData action,int frame,int ordinal,int message){
        long obsMessageNanos=System.nanoTime();
        var mc=Minecraft.getInstance();var clock=owner.getSourceCinematicClock();var def=owner.getUnitDefinition();
        if(clock==null||def==null||owner.getSpecialAttackPhase()!=SpecialAttackPhase.CINEMATIC)return;
        var weapon=def.getCombatWeapon(3);if(weapon==null||!SourceCinematicTargetEffect.presentationMessage(weapon.getSpecialAttackFamily(),message))return;
        var timeline=weapon.getSourceCinematicTimeline(clock.initialRemainingTicks20());if(timeline==null)return;
        String token=owner.getCombatAnimationToken();var gate=weapon.getSourceScriptAnimationGate();
        var source=gate.actions().stream().filter(a->a.token().equals(token)&&a.name().equals(action.getAnimationName())).findFirst().orElse(null);if(source==null)return;
        var start=timeline.actions().stream().filter(a->a.index()==source.index()).findFirst().orElse(null);if(start==null)return;
        var key=new Identity(owner.getUUID(),clock.epoch(),owner.getUnitId(),source.index(),frame,ordinal);if(!SEEN.add(key))return;
        boolean local=mc.player!=null&&mc.player.getVehicle()==owner;
        boolean target=mc.player!=null&&mc.player.getVehicle()!=owner&&mc.player.getVehicle()!=null&&owner.getSpecialPrimaryTargetId()==mc.player.getVehicle().getId();
        var calls=ROLE_CACHE.computeIfAbsent(new Role(timeline,local,target),r->r.timeline.targetEffectsForRole(r.local,r.target));
        var callbacks=CALLBACK_CACHE.computeIfAbsent(new Role(timeline,local,target),r->r.timeline.specialCallbacksForRole(r.local,r.target));
        // Native Lua cannot rewrite these setters while the active ANI handle
        // blocks callback admission. Snapshot the exact executed action-entry
        // callback, not the latest packet (which can already contain the NEXT
        // action's setters during catch-up). The real renderer emits this OBS
        // crossing after PLAYRATE/STOPDELAY; do not invent its own 60Hz clock.
        PENDING.add(new Pending(owner,key,token,message,obsMessageNanos,clock.sourceUpdate(),start.sourceUpdate(),timeline,calls,callbacks));
    }
    public static void flushBeforeEffects(){
        var mc=Minecraft.getInstance();if(mc.level==null){PENDING.clear();return;}
        for(var p:List.copyOf(PENDING)){
            var owner=p.owner();var def=owner.getUnitDefinition();if(def==null||owner.isRemoved())continue;
            boolean ranged=def.getCombatWeapon(3).getSpecialAttackFamily()==SpecialAttackFamily.SPECIAL_RANGED;
            //6BC300 clears A70, not the distinct9C0/9C4 presentation roster.
            // Do not suppress a later real OBS marker using the control count.
            var live=runtime(owner,p.identity.epoch());
            int selected=SourceCinematicWeaponSource.selectedAt(def.getUnitId(),def.getCombatWeapon(3).getSourceWeaponId(),p.timeline,p.setterUpdate());
            var weapon=def.getCombatWeapon(selected);if(weapon==null)throw new IllegalStateException("literal selected cinematic data missing");var raw=weapon.getSourceProfile();
            while(live.cursor<p.calls.size()&&p.calls.get(live.cursor).sourceUpdate()<=p.setterUpdate()){
                var call=p.calls.get(live.cursor++);if(call.api().equals("SetTraceEffect")||call.api().equals("SetTraceEffSize"))live.trace=live.trace.apply(call);else live.value=live.value.apply(call);
            }
            int admission=p.timeline.invocationUpdates().stream().filter(u->u<=p.setterUpdate()).mapToInt(Integer::intValue).max().orElse(-1);
            if(live.callbackAdmission!=admission){
                live.callbackAdmission=admission;
                live.callbackSite=SourceCinematicTargetEffect.callbackAt(p.callbacks,p.timeline.invocationUpdates(),p.setterUpdate());
                live.callback=live.callbackSite==null?"":live.callbackSite.function();
            }
            live.roster=List.copyOf(owner.getSpecialAffectedTargetIds());live.selectionRaw=-1;
            if(p.message()==1&&ranged&&raw.speedRateRaw()!=0&&raw.specialRangedScriptFunction().isEmpty()){
                // This factory consumes A54 and raw902, not a surviving primary
                // victim. Its free visual object can still arrive after death.
                releaseType22(p,live,null,selected,weapon);continue;
            }
            List<Integer> targetIds=List.of(owner.getSpecialPrimaryTargetId());
            if(p.message()==1&&ranged&&raw.speedRateRaw()==0){
                if(live.roster.isEmpty())continue;
                live.selectionRaw=live.random.nextAttackScalar().rawValue();
                targetIds=List.of(SourceCinematicTargetEffect.rangedPresentationTarget(live.roster,live.selectionRaw));
            }
            for(int targetId:targetIds){
            var target=mc.level.getEntity(targetId);
            LivingEntity victim=target instanceof LivingEntity living?living:
                    p.message()==5&&live.capturedTarget!=null&&live.capturedTarget.getId()==targetId?live.capturedTarget:null;
            if(victim==null||p.message()!=5&&!victim.isAlive())continue;
            if(ranged&&raw.speedRateRaw()!=0){
                retain(new Observation(p,victim.getId(),-1,"","source-cinematic-named-delivery-script-open",owner.position(),victim.position(),null,victim.position(),live.value,selected,weapon.getSourceWeaponId(),0,raw.rangeTypeRaw(),"","delivery-factory-open",-1,""));
                continue;
            }
            var nodes=raw.rangeTypeRaw()==1?List.<String>of():p.message()==5?List.of(def.getSourceWeaponAttachmentNode(selected)):def.getSourceWeaponAttachmentNodesForSlot(selected);
            var callbackResult=SourceCinematicTargetEffect.CallbackResult.EMPTY;
            if(raw.rangeTypeRaw()!=1&&!live.callback.isEmpty())
                callbackResult=invokeCallback(p,live,victim,selected,weapon);
            var branch=SourceCinematicTargetEffect.contactBranch(p.message(),raw.rangeTypeRaw(),callbackResult);
            if(branch==SourceCinematicTargetEffect.ContactBranch.SCRIPT_OWNS){if(p.message()==5)live.callback="";continue;}
            // Calling an owned script and running its FX/factory body remains
            // separate from a generic ray. Never guess its bool return.
            if(branch==SourceCinematicTargetEffect.ContactBranch.NONE||branch==SourceCinematicTargetEffect.ContactBranch.UNRESOLVED){
                var row=new Observation(p,victim.getId(),-1,"",branch==SourceCinematicTargetEffect.ContactBranch.NONE?"literal-no-generic-contact":"source-custom-callback-consumer-open",owner.position(),victim.position(),null,victim.position(),live.value,selected,weapon.getSourceWeaponId(),0,raw.rangeTypeRaw(),"",branch==SourceCinematicTargetEffect.ContactBranch.NONE?"terminal-empty-callback":"custom-callback-unresolved",-1,"");
                row.traceState=live.trace;row.callbackFunction=live.callback;row.callbackDisposition=branch.name();row.callbackUnsupportedReason=live.callbackOpenReason;retain(row);
                if(p.message()==5)live.callback="";continue;
            }
            if(raw.rangeTypeRaw()==1||nodes.isEmpty()){
                var core=raw.rangeTypeRaw()==1&&p.message()==1?MechVfx.exactSourceNodeWorldPosition(owner,"Bipcore"):null;double yaw=Math.toRadians(owner.getYRot());
                var forward=new SourceRangedAimRuntime.Vec3(-Math.sin(yaw),0,Math.cos(yaw));
                var point=p.message()==5?SourceCinematicTargetEffect.terminalMeleePoint(v(owner.position()),forward,def.getSourceMovementProfile().unitScaleRaw25B()):SourceCinematicTargetEffect.meleePoint(v(owner.position()),forward,def.getSourceMovementProfile().unitScaleRaw25B(),core==null?null:v(core),v(victim.position()));
                var plan=SourceCinematicTargetEffect.point(live.value,raw.impactEffectPath(),raw.projectileScaleRaw(),point);int id=plan.active()?spawn(owner,plan.path(),point,plan.scale(),plan.forward(),plan.up()):-1;
                var row=new Observation(p,victim.getId(),id,plan.path(),plan.active()?"literal-point-contact":"source-disabled-or-empty",owner.position(),victim.position(),core,mc(point),live.value,selected,weapon.getSourceWeaponId(),0,raw.rangeTypeRaw(),"",p.message()==5?"terminal-point":nodes.isEmpty()&&raw.rangeTypeRaw()!=1?"empty-node-point-fallback":"point",-1,"");row.traceState=live.trace;sound(row,p,owner,victim,weapon);retain(row);
            }else{
                Vec3 nodeEnd=p.message()==1&&victim instanceof UnitEntity g?MechVfx.exactSourceNodeWorldPosition(g,"T_node_01"):null;
                // Non-CUnit living targets are an explicit MC extension: use
                // their actual bounds center, not a fabricated unit node or
                // the terrain at their feet.
                Vec3 end=(nodeEnd==null?victim instanceof UnitEntity?victim.position():victim.getBoundingBox().getCenter():nodeEnd).add(0,victim instanceof UnitEntity g?g.getUnitDefinition().getSourceMovementProfile().unitScaleRaw25B()*10.0/40:0,0);
                for(int member=0;member<nodes.size();member++){
                    var nodePosition=MechVfx.sourceNodeWorldPositionOrBounds(owner,nodes.get(member));
                    if(nodePosition==null)throw new IllegalStateException("native contact owner model not rendered before bounds lookup");
                    var start=nodePosition.point();
                    var plan=SourceCinematicTargetEffect.ray(live.value,live.trace.effectivePath(raw.muzzleEffectPath()),raw.impactEffectPath(),raw.projectileScaleRaw(),v(start),v(end));
                    var delta=v(end).subtract(v(start));var forward=delta.length()==0?SourceRangedAimRuntime.Vec3.ZERO:delta.normalize();var right=new SourceRangedAimRuntime.Vec3(0,1,0).cross(forward);var up=forward.cross(right);
                    int trace=plan.traceActive()?spawn(owner,plan.tracePath(),v(start),live.trace.effectiveScale(delta.length()*40),forward,up):-1;
                    int id=plan.impactActive()?spawn(owner,plan.impactPath(),plan.impactPosition(),plan.impactScale(),plan.forward(),plan.up()):-1;
                    var row=new Observation(p,target.getId(),id,plan.impactPath(),plan.impactActive()?"literal-ray-contact":"source-disabled-or-empty",start,end,nodeEnd,mc(plan.impactPosition()),live.value,selected,weapon.getSourceWeaponId(),member,raw.rangeTypeRaw(),nodes.get(member),"ray",trace,plan.tracePath());row.nodePosition=nodePosition;row.traceState=live.trace;sound(row,p,owner,victim,weapon);retain(row);
                    live.value=live.value.afterRay();
                    live.trace=live.trace.afterRay();
                }
            }
            if(p.message()==5)live.callback=""; //6C79C0 clearsB6C after the terminal contact branch.
            }
        }
        PENDING.clear();
    }
    private static void releaseType22(Pending p,RuntimeState live,LivingEntity victim,int selected,
            dev.capsulearena.data.UnitDefinition.CombatWeapon weapon){
        var owner=p.owner();var unit=owner.getUnitDefinition();var raw=weapon.getSourceProfile();
        var end=owner.getSourceRangedCinematicCapturePoint();
        if(end==null)throw new IllegalStateException("type22 launch has no admitted A54 packet impact point");
        //6BD420 receives the raw selected+902 string once, not BE3C50's list.
        String node=unit.getSourceWeaponAttachmentNode(selected);var nodePosition=MechVfx.sourceNodeWorldPositionOrBounds(owner,node);
        if(nodePosition==null)throw new IllegalStateException("type22 exact scene owner/model not rendered");
        var start=nodePosition.point();var slot=owner.getAttackFSM().getWeaponSlot(selected);
        if(slot.getSourceWeaponId()!=weapon.getSourceWeaponId())throw new IllegalStateException("type22 source slot/weapon differs");
        int rangeAdd=selected<3?owner.getSourceAttackSkillModifiers(selected).rangeAddRaw():0;
        int ca0=owner.getSourceProjectileRangeAddRaw(raw.attackStyleRaw(),2),ca4=owner.getSourceProjectileRangeAddRaw(raw.attackStyleRaw(),3);
        var birth=new SourceCinematicMissiles.Birth(owner.getUUID(),p.identity.epoch(),p.identity.action(),p.identity.frame(),p.identity.ordinal(),0);
        var stateAtRelease=live.value;var traceAtRelease=live.trace;
        var launch=SourceCinematicMissiles.create(owner,slot,start,end,birth,p.update(),rangeAdd,ca0,ca4,(object,state,expiry)->{
            //6524E0 reuses this object's stored scene basis, not a new
            //world-up or camera-facing reconstruction at the impact point.
            var position=object.position();var direction=v(object.getSourceModelForward());
            var up=v(object.getSourceModelSecondary());
            var size=new SourceRangedAimRuntime.Vec3(raw.projectileScaleRaw(),raw.projectileScaleRaw(),raw.projectileScaleRaw());
            int effect=raw.impactEffectPath().isEmpty()?-1:spawn(owner,raw.impactEffectPath(),v(position),size,direction,up);
            var row=new Observation(p,-1,effect,raw.impactEffectPath(),"literal-type22-MSG2-terminal",start,end,null,position,stateAtRelease,selected,weapon.getSourceWeaponId(),0,raw.rangeTypeRaw(),node,"delivery-terminal",-1,"");
            row.deliveryObjectId=object.getId();row.deliveryReleaseUpdate=p.update();row.deliveryExpiryUpdate=expiry;row.deliveryState=state;row.traceState=traceAtRelease;
            row.deliveryObject=object;row.deliveryEventSourceUpdate=expiry;
            row.deliveryNativeMessage=2;
            row.deliveryObservedSourceUpdate=observedSourceUpdate(owner,p.identity.epoch());
            snapshotDelivery(row);
            row.deliverySceneAtEvent=row.deliveryScene;
            row.deliveryCoordinates="source-relative-to-release-point;MC-double-world-translation-adapter";
            // The owner MSG28/A68->roster0C consumer remains independently
            // tracked. Never fake ordinary HP or B6C to hide that source gap.
            row.deliveryArrivalDisposition="literal-owner-MSG28-queued-next-source-update-A68";
            ARRIVALS.add(new Arrival(p,object.getId(),expiry,selected,weapon,List.copyOf(live.roster)));
            row.soundPath=raw.soundPath();var sound=dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance.submitCinematicDelivery(owner,object.getUUID(),object.getId(),weapon.getSourceWeaponId(),row.soundPath,expiry,p.identity.epoch(),p.update(),expiry);
            row.soundSourceAdmitted=sound.sourceAdmitted();row.soundDisposition=sound.disposition();row.voice=sound.voice();retain(row);
        });
        var row=new Observation(p,-1,-1,"","literal-type22-scene-release",start,end,null,start,stateAtRelease,selected,weapon.getSourceWeaponId(),0,raw.rangeTypeRaw(),node,"delivery-release",-1,"");
        row.deliveryObjectId=launch.object().getId();row.deliveryReleaseUpdate=p.update();row.nodePosition=nodePosition;row.traceState=traceAtRelease;
        row.deliveryState=launch.initialState();row.deliveryObject=launch.object();
        row.deliveryEventSourceUpdate=p.update();row.deliveryObservedSourceUpdate=observedSourceUpdate(owner,p.identity.epoch());
        row.deliveryNativeMessage=1;
        row.deliveryCoordinates="source-relative-to-release-point;MC-double-world-translation-adapter";
        snapshotDelivery(row);row.deliverySceneAtEvent=row.deliveryScene;retain(row);
    }
    private static int observedSourceUpdate(UnitEntity owner,long epoch){
        var clock=owner.getSourceCinematicClock();
        return clock!=null&&clock.epoch()==epoch?clock.sourceUpdate():-1;
    }
    private static void snapshotDelivery(Observation row){
        var object=row.deliveryObject;if(object==null)return;
        float scale=object.getClientLastSubmittedModelScale();
        Float submitted=Float.isFinite(scale)?Float.valueOf(scale):
                row.deliveryScene==null?null:row.deliveryScene.actualSubmittedModelScale();
        row.deliveryScene=new DeliverySceneSnapshot(object.getId(),object.getUUID(),object.getProjectileModelPath(),
                object.getProjectileScaleRaw(),submitted,object.getClientRenderedFrames(),
                object.getClientSourceModelDrawCount(),object.position(),object.isRemoved());
    }
    private static void flushArrivals(){
        var mc=Minecraft.getInstance();if(mc.level==null){ARRIVALS.clear();return;}
        var consumedLatches=new HashSet<String>();
        for(var it=ARRIVALS.iterator();it.hasNext();){
            var arrival=it.next();var p=arrival.release();var owner=p.owner();var clock=owner.getSourceCinematicClock();
            if(owner.isRemoved()||clock==null||clock.epoch()!=p.identity.epoch()){it.remove();continue;}
            if(clock.sourceUpdate()<=arrival.expiry())continue;
            // A68 is one bool, not a queue of target hits. Two scene objects
            // expiring on the same selected source update coalesce before the
            // next owner update; their independent MSG2 FX/sounds do not.
            String latch=owner.getUUID()+":"+p.identity.epoch()+":"+arrival.expiry();
            if(!consumedLatches.add(latch)){it.remove();continue;}
            for(int id:arrival.roster()){
                var target=mc.level.getEntity(id);if(!(target instanceof LivingEntity victim))continue;
                //Native6C8BE0 iterates retained IDs, sends payload0C (zero HP),
                //then separately calls690A00 for kind7. Captured0C re-enters
                //its own client pose; generic NORMAL and native HUD side
                //effects remain separately scoped, not ordinary damage.
                var point=victim instanceof UnitEntity g?MechVfx.sourceHitWordWorldPosition(g):victim.getBoundingBox().getCenter();
                boolean localWord=mc.player!=null&&mc.player.getVehicle()==owner;
                int word=-1;
                if(localWord){
                    if(point==null)throw new IllegalStateException("type22 arrival word has no exact model common bounds");
                    word=SourceHitWord.select(0,false,false,false,owner.getLastAttackAppliedScalar(),1);
                    dev.capsulearena.client.hud.ArenaHitWordRenderer.receive(new dev.capsulearena.network.HitWordPayload(owner.getId(),victim.getId(),word,0,point,1.5f,owner.isSourceCameraScoped()));
                }
                var live=STATES.get(owner.getUUID());var value=live==null?SourceCinematicTargetEffect.State.initial():live.value;
                var row=new Observation(p,id,-1,"","literal-type22-A68-roster-arrival",owner.position(),victim.position(),null,point,value,arrival.selected(),arrival.weapon().getSourceWeaponId(),0,arrival.weapon().getSourceProfile().rangeTypeRaw(),"","delivery-arrival",-1,"");
                row.deliveryObjectId=arrival.objectId();row.deliveryReleaseUpdate=p.update();row.deliveryExpiryUpdate=arrival.expiry();row.arrivalWordId=word;
                // The next owner update is the explicit MC scheduling adapter;
                // observation may arrive at a later replicated 20Hz fence.
                row.deliveryEventSourceUpdate=arrival.expiry()+1;
                row.deliveryNativeMessage=0x0C;
                row.deliveryObservedSourceUpdate=clock.sourceUpdate();
                row.victimReaction=SourceCinematicVictimReactions.contact(owner,victim,arrival.objectId(),
                        p.identity.epoch(),arrival.expiry()+1);
                row.deliveryArrivalDisposition=localWord?"actual-roster0C-dispatched;actual-690A00-word"
                        :"actual-roster0C-dispatched;no-local-word";retain(row);
            }
            it.remove();
        }
    }
    private static SourceCinematicTargetEffect.CallbackResult invokeCallback(Pending p,RuntimeState live,
            LivingEntity genericVictim,int selected,dev.capsulearena.data.UnitDefinition.CombatWeapon weapon){
        var owner=p.owner();var gate=p.timeline.gate();var unit=owner.getUnitDefinition();
        if(live.callbackSite==null)throw new IllegalStateException("B6C string has no executed setter identity");
        var key=new SourceCinematicCallbackPrograms.BindingKey(unit.getUnitId(),unit.getCombatWeapon(3).getSourceWeaponId(),
                gate.function(),gate.prototypeSha256(),live.callbackSite.pc(),live.callback);
        live.callbackOpenReason="";
        try{SourceCinematicCallbackPrograms.resolve(key);}
        catch(IllegalArgumentException missing){live.callbackOpenReason=missing.getMessage();return SourceCinematicTargetEffect.CallbackResult.UNRESOLVED;}
        var rows=new ArrayList<Observation>();var choices=new ArrayList<CallbackTargetChoice>();
        live.callbackSession.setState(live.trace,live.value);
        try{
            var result=live.callbackSession.invoke(key,new SourceCinematicCallbackSession.Scene(){
                private LivingEntity select(boolean randomTarget,String api){
                    int before=live.random.seed(),raw=-1,id=owner.getSpecialPrimaryTargetId();
                    if(randomTarget&&!live.roster.isEmpty()){
                        raw=live.random.nextAttackScalar().rawValue();id=SourceCinematicTargetEffect.rangedPresentationTarget(live.roster,raw);
                    }
                    var entity=Minecraft.getInstance().level.getEntity(id);
                    LivingEntity target=entity instanceof LivingEntity living?living:
                            p.message()==5&&live.capturedTarget!=null&&live.capturedTarget.getId()==id?live.capturedTarget:null;
                    choices.add(new CallbackTargetChoice(api,randomTarget,before,raw,live.random.seed(),live.roster,id,
                            target instanceof UnitEntity?"native-kind7":target!=null?"explicit-MC-living-target-extension":"native-lookup-miss"));
                    return target;
                }
                @Override public SourceCinematicCallbackSession.Vector getRangedAttackStartPosA(String node){
                    var position=MechVfx.sourceNodeWorldPositionOrBounds(owner,node);
                    if(position==null)throw new IllegalStateException("callback owner scene/model not rendered for exact node lookup");
                    return sourceVector(position.point());
                }
                @Override public SourceCinematicCallbackSession.Vector getRangedAttackStartPosB(String node){
                    throw new UnsupportedOperationException("source GetRangedAttackStartPos_B native binding remains OPEN");
                }
                @Override public SourceCinematicCallbackSession.Vector specialTargetPos(boolean randomTarget){
                    var target=select(randomTarget,"SpecialTargetPos");
                    if(target==null||weapon.getSourceProfile().rangeTypeRaw()==1)return new SourceCinematicCallbackSession.Vector(0,0,0);
                    //6BC4B0 does not query T_node_01. Non-CUnit mobs are the
                    // explicit world-combat extension, not original entities.
                    var point=target instanceof UnitEntity g?target.position().add(0,g.getUnitDefinition().getSourceMovementProfile().unitScaleRaw25B()*10.0/40,0):target.getBoundingBox().getCenter();
                    return sourceVector(point);
                }
                @Override public boolean rangedAttackEffectScript(SourceCinematicCallbackSession.RayRequest request){
                    var target=select(request.randomTarget(),"RangedAttackEffectScript");
                    if(target==null||weapon.getSourceProfile().rangeTypeRaw()==1)return false;
                    var start=mcSource(request.start());var end=mcSource(request.end());var raw=weapon.getSourceProfile();
                    var plan=SourceCinematicTargetEffect.ray(request.target(),request.trace().effectivePath(raw.muzzleEffectPath()),raw.impactEffectPath(),raw.projectileScaleRaw(),v(start),v(end));
                    var delta=v(end).subtract(v(start));var forward=delta.length()==0?SourceRangedAimRuntime.Vec3.ZERO:delta.normalize();
                    var up=forward.cross(new SourceRangedAimRuntime.Vec3(0,1,0).cross(forward));
                    int trace=plan.traceActive()?spawn(owner,plan.tracePath(),v(start),request.trace().effectiveScale(delta.length()*40),forward,up):-1;
                    int impact=plan.impactActive()?spawn(owner,plan.impactPath(),plan.impactPosition(),plan.impactScale(),plan.forward(),plan.up()):-1;
                    var row=new Observation(p,target.getId(),impact,plan.impactPath(),"literal-custom-callback-ray",start,end,null,mc(plan.impactPosition()),request.target(),selected,weapon.getSourceWeaponId(),request.pc(),raw.rangeTypeRaw(),"","custom-callback-ray",trace,plan.tracePath());
                    row.traceState=request.trace();row.callbackFunction=live.callback;row.callbackDisposition="actual-source-bytecode-ray";
                    sound(row,p,owner,target,weapon);rows.add(row);return true;
                }
            });
            live.trace=result.traceAfter();live.value=result.targetAfter();
            var summary=new Observation(p,genericVictim.getId(),-1,"","literal-custom-callback-return",owner.position(),genericVictim.position(),null,genericVictim.position(),live.value,selected,weapon.getSourceWeaponId(),-1,weapon.getSourceProfile().rangeTypeRaw(),"","custom-callback-return",-1,"");
            summary.callbackFunction=live.callback;summary.callbackDisposition=Boolean.toString(result.actualReturn());rows.add(summary);
            for(var row:rows){row.callbackExecution=result;row.callbackTargetChoices=List.copyOf(choices);retain(row);}
            return result.actualReturn()?SourceCinematicTargetEffect.CallbackResult.TRUE:SourceCinematicTargetEffect.CallbackResult.FALSE;
        }catch(UnsupportedOperationException unknown){
            // The session preflights unbound native APIs BEFORE any scene side
            // effect. Do not alias an unknown method or silently fake success.
            // A real Lua argument error may follow valid setters; those writes
            // survive, unlike an unbound-API preflight refusal with no writes.
            live.trace=live.callbackSession.traceState();live.value=live.callbackSession.targetState();
            live.callbackOpenReason=unknown.getMessage();return SourceCinematicTargetEffect.CallbackResult.UNRESOLVED;
        }
    }
    private static SourceCinematicCallbackSession.Vector sourceVector(Vec3 p){return new SourceCinematicCallbackSession.Vector((float)(-p.x*40),(float)(p.y*40),(float)(p.z*40));}
    private static Vec3 mcSource(SourceCinematicCallbackSession.Vector p){return new Vec3(-p.x()/40.0,p.y()/40.0,p.z()/40.0);}
    private static void sound(Observation row,Pending p,UnitEntity owner,LivingEntity victim,dev.capsulearena.data.UnitDefinition.CombatWeapon weapon){
        row.soundPath=weapon.getSourceProfile().soundPath();
        var submitted=dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance.submitCinematic(owner,victim,weapon.getSourceWeaponId(),row.soundPath,new SourceCinematicContactSound.Marker(row.epoch,row.action,row.frame,row.ordinal,row.sourceUpdate,row.member));
        row.soundSourceAdmitted=submitted.sourceAdmitted();row.soundDisposition=submitted.disposition();row.voice=submitted.voice();
    }
    private static int spawn(UnitEntity owner,String path,SourceRangedAimRuntime.Vec3 position,SourceRangedAimRuntime.Vec3 scale,SourceRangedAimRuntime.Vec3 forward,SourceRangedAimRuntime.Vec3 up){
        var manager=ArenaEffectManager.getInstance();var def=manager.getOrLoadEffectDef(path);if(def==null)throw new IllegalStateException("literal cinematic effect missing "+path);
        int id=manager.createEffect(def,owner.getId(),mc(position));var fx=manager.getEffect(id);fx.setSourceSceneObjectOwnsExpiry(true);fx.setSourceAttachmentTransform(Vec3.ZERO,Vec3.ZERO,mc(scale));
        var basis=dev.capsulearena.client.camera.SourceCinematicSceneEffects.effectBasis(new dev.capsulearena.client.camera.SourceSpecialCameraScriptVm.VectorValue((float)-forward.x(),(float)forward.y(),(float)forward.z()),new dev.capsulearena.client.camera.SourceSpecialCameraScriptVm.VectorValue((float)-up.x(),(float)up.y(),(float)up.z()));
        fx.setWorldBasis(basis[0],basis[1],basis[2]);fx.initializeSourceControllerIfNeeded();return id;
    }
    private static SourceRangedAimRuntime.Vec3 v(Vec3 p){return new SourceRangedAimRuntime.Vec3(p.x,p.y,p.z);}
    private static Vec3 mc(SourceRangedAimRuntime.Vec3 p){return new Vec3(p.x(),p.y(),p.z());}
    private static void retain(Observation row){
        if(!Boolean.getBoolean("capsulearena.tests.enabled"))return;
        var state=STATES.get(rowOwnerUuid(row.owner));
        if(state!=null){row.presentationSelectionRaw=state.selectionRaw;row.presentationRoster=state.roster;
            row.selectionScope=state.selectionRaw>=0?"native-CRT-modulo;MC-view-local-seed-and-admitted-roster-adapter":"native-primary-or-delivery-branch";}
        var rows=OBSERVED.computeIfAbsent(row.owner,k->new ArrayList<>());if(rows.size()>512)throw new IllegalStateException("bounded cinematic target contact trace exceeded");rows.add(row);
    }
    private static UUID rowOwnerUuid(int id){var level=Minecraft.getInstance().level;var owner=level==null?null:level.getEntity(id);return owner==null?null:owner.getUUID();}
    public static List<Observation> observations(int owner){
        var rows=OBSERVED.getOrDefault(owner,List.of());for(var row:rows){snapshotDelivery(row);if(row.voice!=null){var v=row.voice;row.sound=new SoundSnapshot(v.sourceEvent(),v.handle(),v.requestedHandle(),v.sampleSlotIndex(),v.getVolume(),.5f,0,v.isRelative(),v.getAttenuation().name(),v.getSource().name(),v.retired(),v.channelStartObservation(),v.hostRejectionObservation(),v.startFence().snapshot(),v.preparedSource().observation(),v.preparedSource().hostObservation());}}
        return List.copyOf(rows);
    }
    public static void recordSubmission(int id,int particles){if(particles<=0)return;for(var list:OBSERVED.values())for(var row:list){if(row.effectId==id){row.drawCalls++;row.submittedParticles+=particles;}if(row.traceEffectId==id){row.traceDrawCalls++;row.traceSubmittedParticles+=particles;}}}
    public static void clear(){SourceCinematicMissiles.clear();SourceCinematicVictimReactions.clear();ARRIVALS.clear();SEEN.clear();PENDING.clear();OBSERVED.clear();ROLE_CACHE.clear();CALLBACK_CACHE.clear();STATES.clear();}
    public static void clearForTests(){if(!Boolean.getBoolean("capsulearena.tests.enabled"))throw new IllegalStateException("test-only target contact reset");clear();}
}
