package dev.capsulearena.client;

import com.mojang.logging.LogUtils;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceTerrainFlags;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectDef;
import dev.capsulearena.vfx.ArenaEffectManager;
import dev.capsulearena.vfx.SourceTerrainBoostVfxRuntime;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Client-side visual effect bridge for mech entities.
 *
 * <p>OBS animation frame events are the primary source of original effects. This
 * class keeps the renderer-side binding cache needed to attach generated ZFX
 * effects to animated bones.</p>
 */
public final class MechVfx {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Map<Integer, double[][]> boosterCache = new HashMap<>();
    private static final Map<Integer, WeaponNodeSample[]> weaponCache = new HashMap<>();
    private record WeaponMembers(String form, int tick, Map<Integer, List<dev.capsulearena.combat.SourceWeaponMemberSnapshot>> slots) { }
    private static final Map<Integer, WeaponMembers> weaponMemberCache = new HashMap<>();
    private static final Map<Integer, BindingInfo> bindingCache = new HashMap<>();
    /** CUnit::DiveControl owns one immediate-release 0108 effect per unit. */
    private static final Map<Integer, Integer> diveEffects = new HashMap<>();
    /** The stopped-terrain effect of a unit: its handle, the server code last applied and the
     * form whose model it was attached to. */
    private record StopEffect(int handle, int code, String form) { }
    private static final Map<Integer, StopEffect> stopEffects = new HashMap<>();
    private static final String STOP_EFFECT_NODE = "NULL";
    /** CUnitMoveFSM owns separately preloaded raw-0x1800 auxiliary boost objects. */
    private static final Map<Integer, List<TerrainBoostEffectEntry>> terrainBoostEffects =
            new HashMap<>();
    private static final Map<Integer, TerrainBoostSignature> terrainBoostSignatures =
            new HashMap<>();
    private static final Map<Integer, Integer> combatItemEffectSequences = new HashMap<>();
    private static final Map<Integer, String> combatItemEffectPaths = new HashMap<>();
    private static long combatItemEffectSpawnCount;
    private static final Map<Integer, dev.capsulearena.vfx.SourceEffectOpacityState.Root> opacityRoots = new HashMap<>();
    private static final Map<Integer, List<ObsEffectEntry>> activeObsEffects = new HashMap<>();
    /** Physical child bindings outlive an action's CModelObs tracking entry. */
    private static final Map<Integer, Set<Integer>> trackedObsEffects = new HashMap<>();
    private static final Map<Integer, dev.capsulearena.vfx.SourceWeaponEffectReset> weaponEffectResets =
            new HashMap<>();
    /** OBS resource-table effects removed from frame attachment tracking but still alive. */
    private static final Map<Integer, List<ObsEffectEntry>> detachedObsEffects = new HashMap<>();
    private static final Map<Integer, Map<Integer, ObsEffectTransform>> globalObsEffectTransforms =
            new HashMap<>();
    private static final Map<Integer, Map<Integer, ObsEffectTransform>> actionObsEffectTransforms =
            new HashMap<>();
    private record SavedObsModel(BakedArenaModel asset, List<ObsEffectEntry> attached, Set<Integer> tracked,
            List<ObsEffectEntry> detached, Map<Integer, ObsEffectTransform> globalTransforms,
            Map<Integer, ObsEffectTransform> actionTransforms,
            dev.capsulearena.vfx.SourceWeaponEffectReset weaponReset,
            dev.capsulearena.vfx.SourceEffectOpacityState.Root opacity) {}
    private static final Map<Integer, Map<String, SavedObsModel>> parkedObsModels = new HashMap<>();
    private static final Map<Integer, String> activeObsModelOwners = new HashMap<>();
    private static final Map<Integer, BakedArenaModel> activeObsModelAssets = new HashMap<>();
    private record LoadedEffectTable(BakedArenaModel asset, Map<Integer, Integer> effects) { }
    public record LogicalCall(int id,String phase,int secondsBits,boolean attached,boolean initializedBefore,
                              float lifetimeBefore,float lifetimeAfter,List<Integer> committedWorld,
                              dev.capsulearena.vfx.ArenaEffect.ParentSample firstInitParent,List<Integer> precedingNode,List<Integer> currentRoot){}
    public record LogicalEffectState(int id,float logicalSeconds,boolean attached,boolean parked,boolean initialized){}
    public static List<LogicalEffectState> preparedLogicalEffects(int entityId){
        var manager=ArenaEffectManager.getInstance();var rows=new ArrayList<LogicalEffectState>();
        for(int id:manager.getEffectsForEntity(entityId)){var effect=manager.getEffect(id);if(effect!=null&&effect.hasSourceModelLogicalOwner())
            rows.add(new LogicalEffectState(id,effect.getSourceLogicalLifetimeSeconds(),effect.isBoneAttached(),effect.isSourceModelParked(),effect.isSourceInitialized()));}
        return List.copyOf(rows);
    }
    public record PreparedLogicalSnapshot(String form,long host,long scope,int baseCalls,int attachRows,List<LogicalCall> calls){
        public PreparedLogicalSnapshot{calls=List.copyOf(calls);}
    }
    private static final Map<Integer,PreparedLogicalSnapshot> preparedLogicalSnapshots=new HashMap<>();
    public static PreparedLogicalSnapshot preparedLogicalSnapshot(int entityId){return preparedLogicalSnapshots.get(entityId);}

    /** One exact current ordinary-model opportunity. Construction preflights
     * BOTH queried slots before beginBase performs any effect mutation. Once
     * begun, failure is fatal to the pass, never a partial legacy replay. */
    public static final class PreparedObsLogicalPass {
        private final UnitEntity actor;
        private final dev.capsulearena.client.render.SourcePreparedModelBank bank;
        private final dev.capsulearena.client.animation.SourceWorldLogicalClock.Frame frame;
        private final BindingInfo binding;
        private final Vec3 renderPosition;
        private final float renderYaw;
        private final float[] renderRoot;
        private final List<dev.capsulearena.animation.obs.ObsEventProcessor.FrameSelection> selections;
        private dev.capsulearena.animation.obs.ObsEventProcessor.FrameSelection activeSelection;
        private int nextSelection,rowCursor;
        private record SoundKey(dev.capsulearena.animation.obs.ObsAnimationData action,int local){}
        private final Map<SoundKey,dev.capsulearena.client.audio.SourceObsSoundInstance.PreparedSoundPlay> sounds=new HashMap<>();
        private final Set<Integer> ordinaryIds=new HashSet<>();
        private final List<LogicalCall> calls=new ArrayList<>();
        private boolean begun,finished;
        private int baseCalls,attachRows;
        private PreparedObsLogicalPass(UnitEntity actor,dev.capsulearena.client.render.SourcePreparedModelBank bank,
                dev.capsulearena.client.animation.SourceWorldLogicalClock.Frame frame,
                List<dev.capsulearena.animation.obs.ObsEventProcessor.FrameSelection> selections,Vec3 renderPosition,float renderYaw,float[] renderRoot){
            this.actor=actor;this.bank=bank;this.frame=frame;this.binding=bindingCache.get(actor.getId());
            this.renderPosition=renderPosition;this.renderYaw=renderYaw;
            this.renderRoot=renderRoot.clone();
            this.selections=List.copyOf(selections);
            var resources=bank.resources();var table=loadedEffectTables.getOrDefault(actor.getId(),Map.of())
                    .get(dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(resources.form()));
            if(frame==null||frame.status()!=dev.capsulearena.client.animation.SourceWorldLogicalClock.Status.ADMITTED
                    ||dev.capsulearena.client.SourceReactionClientRuntime.currentLogicalFrame(actor)!=frame
                    ||binding==null||binding.model()!=resources.model()||binding.binding().getModel()!=resources.model()
                    ||table==null||table.asset()!=resources.model()||!table.effects().equals(resources.effects()))
                throw new IllegalStateException("exact current model/binding/Common receipt required: form="+resources.form()
                        +" actor="+actor.getId()+" host="+(frame==null?-1:frame.hostFrame())+" status="+(frame==null?"missing":frame.status())
                        +" currentFrameIdentity="+(dev.capsulearena.client.SourceReactionClientRuntime.currentLogicalFrame(actor)==frame)
                        +" bindingPresent="+(binding!=null)+" bindingModel="+(binding!=null&&binding.model()==resources.model())
                        +" bindingSkeleton="+(binding!=null&&binding.binding().getModel()==resources.model())
                        +" tablePresent="+(table!=null)+" tableModel="+(table!=null&&table.asset()==resources.model())
                        +" tableMapping="+(table!=null&&table.effects().equals(resources.effects()))
                        +" expectedEffects="+resources.effects().size()+" actualEffects="+(table==null?-1:table.effects().size()));
            var manager=ArenaEffectManager.getInstance();
            for(var descriptor:resources.store().getSourceResources().resources())if(!descriptor.global()
                    &&descriptor.type()==dev.capsulearena.animation.obs.ObsDataStore.RES_TYPE_EFFECT){
                int id=resources.effects().getOrDefault(descriptor.index(),-1);var effect=manager.getEffect(id);
                if(effect==null||effect.entityId!=actor.getId()||!effect.isSourceModelResourceOwned()||!ordinaryIds.add(id)
                        ||effect.hasSourceModelLogicalOwner()&&!effect.belongsToSourceModelLogicalOwner(bank))
                    throw new IllegalStateException("prepared ordinary CEffect identity changed");
            }
            for(var selection:selections){
                if(selection.store()!=resources.store())throw new IllegalStateException("foreign selected model store");
                var action=selection.action();if(action==null)continue;
                if(resources.store().getAnimation(action.getAnimationName())!=action||action.getAnimationName().equals("Global_Script")||!bank.includesAction(action))
                    throw new IllegalStateException("foreign/Global ordinary selection");
                for(var row:selection.rows()){
                    var event=row.event();String error=bank.validateRow(action,event);
                    if(!error.isEmpty())throw new IllegalStateException("unqualified selected row: "+error);
                    if(event.rawEventType==15||event.rawEventType==16||event.rawEventType==18||event.rawEventType==27){
                        boolean cinematicPause=false;
                        if(event.rawEventType==18&&dev.capsulearena.combat.AttackFSM.isSpecialState(actor.getSyncedAttackFsmState())
                                &&binding.binding().getClip()!=null){
                            var definition=actor.getUnitDefinition();
                            var sample=dev.capsulearena.client.animation.SourceCinematicActionDrawClock.sample(
                                    definition==null?null:definition.getCombatWeapon(actor.getCombatActiveSlot()),actor.getSourceCinematicClock(),
                                    actor.getCombatAnimationToken(),bank.modelId(),actor.getCombatAnimationId(),binding.binding().getClip().getFrameCount(),0);
                            cinematicPause=sample!=null&&sample.profile().action().equals(action.getAnimationName())
                                    &&dev.capsulearena.client.render.SourcePreparedModelBank.sameAnimation(action,sample.profile().animation());
                        }
                        boolean localPredictedOwner=dev.capsulearena.client.renderer.UnitMeshRenderer.isLocallyPredictedObsAction(actor,bank.modelId(),action)
                                &&bank.authoritativeMotion(action,event);
                        if(!cinematicPause&&!localPredictedOwner&&(!bank.modelId().equals(actor.getCombatPlaybackSourceModel())||!action.getAnimationName().equals(actor.getCombatPlaybackSourceAction())
                                ||!dev.capsulearena.client.render.SourcePreparedModelBank.sameAnimation(action,actor.getCombatPlaybackAnimationId())
                                ||actor.getReplicatedSourcePlaybackSnapshot()==null))
                            throw new IllegalStateException("source root control has no current authoritative owner: type="+event.rawEventType
                                    +" unit="+actor.getUnitId()+" action="+action.getAnimationName()+" token="+actor.getCombatAnimationToken());
                    }
                    if(!(event.rawEventType==2||event.rawEventType==3||event.rawEventType==6||event.rawEventType==7
                            ||event.rawEventType==8||event.rawEventType==9||event.rawEventType==10||event.rawEventType==11))continue;
                    int slot=event.rawEventType==2||event.rawEventType==3||event.rawEventType==6||event.rawEventType==7||event.rawEventType==11
                            ?event.resourceSlotIndex():event.resourceIndex;
                    var descriptor=resources.store().getSourceResource(action,slot);
                    if(descriptor==null)continue;
                    if(descriptor.type()==dev.capsulearena.animation.obs.ObsDataStore.RES_TYPE_EFFECT){
                        var view=inspectPreparedObsEffect(actor.getId(),resources.form(),resources.model(),resources.store(),action,slot);
                        if(view.status()!=EffectLookupStatus.EXACT_HANDLE)throw new IllegalStateException("ordinary row has no exact prepared effect: "+view.status());
                    }else if(descriptor.isSound()){
                        var view=dev.capsulearena.client.audio.SourceObsSoundInstance.inspectPreparedModelSound(actor.getId(),
                                dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(resources.form()),resources.store(),action,slot);
                        if(view.status()!=dev.capsulearena.client.audio.SourceSoundResources.LookupStatus.READY)
                            throw new IllegalStateException("ordinary row has no prepared sound identity: "+view.status());
                        sounds.computeIfAbsent(new SoundKey(action,slot),unused->dev.capsulearena.animation.obs.ObsEventProcessor.preflightPreparedSound(
                                actor.getId(),dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(resources.form()),resources.store(),action,slot));
                    }
                }
            }
            for(var child:activeObsEffects.getOrDefault(actor.getId(),List.of()))if(!child.globalScope()&&!ordinaryIds.contains(child.effectId()))
                throw new IllegalStateException("foreign physical ordinary child cannot enter self-bank pass");
        }
        private void requireLive(){
            if(finished||dev.capsulearena.client.SourceReactionClientRuntime.currentLogicalFrame(actor)!=frame
                    ||bindingCache.get(actor.getId())!=binding)throw new IllegalStateException("model pass retired or live parent replaced");
            var model=dev.capsulearena.client.renderer.UnitMeshRenderer.inspectSourceModelControls(actor,bank.resources().form(),bank.resources().store(),null);
            if(model.status()!=dev.capsulearena.client.renderer.UnitMeshRenderer.ModelControlStatus.EXACT_ACTIVE
                    ||model.modelInstance()!=bank.modelInstance()||!model.initialized()||model.asset()!=bank.resources().model())
                throw new IllegalStateException("logical pass lost exact live form owner");
        }
        private boolean logical(ArenaEffect effect,String phase){
            if (!dev.capsulearena.util.ArenaTestFlags.captureDiagnostics()) {
                return effect.updateSourceLogical(frame.logicalSeconds());
            }
            var before=effect.stateSnapshot();
            List<Integer> preceding=List.of(),root=List.of();
            if(!before.initialized()&&effect.isBoneAttached()){
                preceding=floatBits(binding.binding().getSourceNodeWorldTMExact(before.bone()));root=floatBits(renderRoot);
            }
            boolean alive=effect.updateSourceLogical(frame.logicalSeconds());
            calls.add(new LogicalCall(effect.effectId,phase,frame.logicalBits(),
                    effect.isBoneAttached(),before.initialized(),before.logicalLifetime(),effect.getSourceLogicalLifetimeSeconds(),effect.stateSnapshot().committedWorld(),
                    before.initialized()?null:effect.lastParentSample(),preceding,root));
            return alive;
        }
        private static List<Integer> floatBits(float[] values){var bits=new ArrayList<Integer>();for(float v:values)bits.add(Float.floatToRawIntBits(v));return List.copyOf(bits);}
        public void beginBase(){
            requireLive();if(begun)throw new IllegalStateException("base child sweep already performed");
            bank.beginPass(frame);begun=true;
            try{
                for(var child:List.copyOf(activeObsEffects.getOrDefault(actor.getId(),List.of())))if(ordinaryIds.contains(child.effectId())){
                    var effect=ArenaEffectManager.getInstance().getEffect(child.effectId());
                    if(effect==null||!effect.isBoneAttached())throw new IllegalStateException("ordinary child parent/membership changed before base sweep");
                    ArenaEffectManager.getInstance().attachEffect(effect.effectId,binding.binding(),child.boneName(),binding.scale(),binding.floorMinY(),renderPosition,renderYaw);
                    bindModelOpacity(effect,actor.getId());
                    effect.claimSourceModelLogicalOwner(bank);baseCalls++;
                    if(!logical(effect,"base"))retainDetachedObsEffect(actor.getId(),child);
                }
            }catch(RuntimeException|Error failure){bank.fault();throw failure;}
        }
        public void requireSelection(UnitEntity actor,dev.capsulearena.animation.obs.ObsEventProcessor.FrameSelection selection,String owner){
            requireLive();if(!begun||actor!=this.actor||nextSelection>=selections.size()||selections.get(nextSelection)!=selection
                    ||activeSelection!=null&&rowCursor!=activeSelection.rows().size()
                    ||!owner.equals(dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(bank.resources().form())))
                throw new IllegalStateException("selection does not belong to this exact whole-model pass");
            activeSelection=selection;rowCursor=0;nextSelection++;
        }
        public void requireRow(UnitEntity actor,dev.capsulearena.animation.obs.ObsAnimationData action,
                dev.capsulearena.animation.obs.ObsDataStore store,dev.capsulearena.animation.obs.AnimEventDef event){
            requireLive();if(actor!=this.actor||activeSelection==null||activeSelection.action()!=action||activeSelection.store()!=store
                    ||rowCursor>=activeSelection.rows().size()||activeSelection.rows().get(rowCursor).event()!=event)
                throw new IllegalStateException("event is not the next preflighted ordinary row");
            rowCursor++;
        }
        public dev.capsulearena.client.audio.SourceObsSoundInstance.PreparedSoundPlay preparedSound(dev.capsulearena.animation.obs.ObsAnimationData action,
                dev.capsulearena.animation.obs.ObsDataStore store,int local){
            requireLive();var sound=store==bank.resources().store()?sounds.get(new SoundKey(action,local)):null;
            if(sound==null)throw new IllegalStateException("exact preflighted SOUND operation lost");return sound;
        }
        public void executeRow(UnitEntity actor,dev.capsulearena.animation.obs.ObsAnimationData action,
                dev.capsulearena.animation.obs.ObsDataStore store,dev.capsulearena.animation.obs.AnimEventDef event,int sourceFrame){
            String owner=dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(bank.resources().form());
            int type=event.rawEventType;
            switch(type){
                case 2,6 -> attach(actor,action,store,event,type==6);
                case 3,7 -> {
                    var view=inspectPreparedObsEffect(actor.getId(),bank.resources().form(),bank.resources().model(),store,action,event.effectSlotIndex());
                    if(view.status()!=EffectLookupStatus.EXACT_HANDLE)throw new IllegalStateException("exact DETACH resource lost: "+view.status());
                    Integer result=detachPreparedObsEffect(actor,owner,view.descriptor().index(),store,event.boneName);
                    if(result==null)throw new IllegalStateException("DETACH bank lost; legacy fallback forbidden");
                    var effect=ArenaEffectManager.getInstance().getEffect(view.effectId());if(!effect.isBoneAttached())effect.bindSourceOpacityRoot(null);
                }
                case 8,9,10 -> {
                    var view=inspectPreparedObsEffect(actor.getId(),bank.resources().form(),bank.resources().model(),store,action,event.resourceIndex);
                    if(view.status()!=EffectLookupStatus.EXACT_HANDLE)throw new IllegalStateException("exact child setter resource lost: "+view.status());
                    var effect=ArenaEffectManager.getInstance().getEffect(view.effectId());var value=new Vec3(event.paramX,event.paramY,event.paramZ);
                    effect.setSourceAttachmentTransform(type==9?value:effect.getSourceAttachmentPosition(),
                            type==8?value:effect.getSourceAttachmentRotationDegrees(),type==10?value:effect.getSourceAttachmentScale());
                }
                case 1 -> {if(event.resourceIndex==-1)bank.material(event);}
                case 17 -> {if(event.resourceIndex==-1&&!dev.capsulearena.client.renderer.UnitMeshRenderer.applyObsModelPlayRate(
                        actor,event.paramX,store,owner,action.getAnimationName(),sourceFrame))throw new IllegalStateException("exact PLAYRATE owner lost");}
                case 20,21 -> binding.visibility().writeObs(event.boneName,type==21);
                case 24 -> {if(event.resourceIndex==-1&&!dev.capsulearena.client.renderer.UnitMeshRenderer.applyObsModelFade(
                        actor,event.paramX,event.paramY,event.paramZ,store,owner,action.getAnimationName(),sourceFrame))throw new IllegalStateException("exact FADE owner lost");}
                case 12 -> {
                    // These direct cinematic producers have separate resource
                    // owners and stay LEGACY_COMBINED. They are enqueued here
                    // exactly once; their later node sampling stays post-pose.
                    int command=(int)Math.rint(event.paramX),ordinal=activeSelection.rows().get(rowCursor-1).ordinal();
                    if(command==1)dev.capsulearena.client.render.SourceCinematicTargetEffects.attackPoint(actor,action,sourceFrame,ordinal);
                    else if(command==5)dev.capsulearena.client.render.SourceCinematicTargetEffects.terminalMessage(actor,action,sourceFrame,ordinal);
                    // Other source messages are already produced by the
                    // authoritative raw action clock (SourceActionTiming /
                    // AttackFSM.sourceAttackMessage), never a client sleep or
                    // second combat-message dispatch. This pass owns FX only.
                }
                case 15,16,18,27 -> { /* exact authoritative owner was preflighted; never move/pause the client root twice */ }
                case 0,4,5,14,22,23,25,26 -> { /* explicitly preflighted native no-op shapes */ }
                default -> throw new IllegalStateException("uncompiled ordinary operation "+type);
            }
        }
        public void attach(UnitEntity actor,dev.capsulearena.animation.obs.ObsAnimationData action,
                dev.capsulearena.animation.obs.ObsDataStore store,dev.capsulearena.animation.obs.AnimEventDef event,boolean forced){
            requireLive();if(!begun||actor!=this.actor||store!=bank.resources().store())throw new IllegalStateException("foreign attach pass");
            var view=inspectPreparedObsEffect(actor.getId(),bank.resources().form(),bank.resources().model(),store,action,event.effectSlotIndex());
            if(view.status()!=EffectLookupStatus.EXACT_HANDLE||!ordinaryIds.contains(view.effectId()))
                throw new IllegalStateException("exact prepared attach lost: "+view.status());
            var manager=ArenaEffectManager.getInstance();var effect=manager.getEffect(view.effectId());effect.claimSourceModelLogicalOwner(bank);
            var entry=new ObsEffectEntry(effect.effectId,view.descriptor().path(),event.boneName,event.effectSlotIndex(),false);
            attachRows++;
            try{
                var result=dev.capsulearena.vfx.SourceObsEffectLogicalTransaction.attach(frame,forced?6:2,effect.def.detachOption,
                        new dev.capsulearena.vfx.SourceObsEffectLogicalTransaction.Driver(){
                    public void detach(){
                        effect.detachFromBone();effect.bindSourceOpacityRoot(null);
                        var active=activeObsEffects.get(actor.getId());if(active!=null)active.removeIf(e->e.effectId()==effect.effectId);
                        var detached=detachedObsEffects.get(actor.getId());if(detached!=null)detached.removeIf(e->e.effectId()==effect.effectId);
                    }
                    public void forcedRestore(){effect.forcedRestoreSourceController();}
                    public boolean logical(float seconds){
                        if(Float.floatToRawIntBits(seconds)!=frame.logicalBits())throw new IllegalStateException("logical value changed inside transaction");
                        return PreparedObsLogicalPass.this.logical(effect,effect.isBoneAttached()?"event-attached":"event-detached");
                    }
                    public boolean attachLiteralNode(){
                        if(!binding.model().hasSourceNodeExact(event.boneName)){exactNodeAttachFailureCount++;return false;}
                        exactNodeAttachSuccessCount++;effect.setSourceModelParked(false);
                        manager.attachEffect(effect.effectId,binding.binding(),event.boneName,binding.scale(),binding.floorMinY(),renderPosition,renderYaw);
                        bindModelOpacity(effect,actor.getId());return true;
                    }
                    public void publishTracking(){upsertActiveObsEffect(actor.getId(),entry);}
                });
                if(!result.attached())retainDetachedObsEffect(actor.getId(),entry);
            }catch(RuntimeException|Error failure){bank.fault();throw failure;}
        }
        public void finish(){
            requireLive();if(!begun||nextSelection!=selections.size()||activeSelection!=null&&rowCursor!=activeSelection.rows().size())
                throw new IllegalStateException("incomplete whole model pass");finished=true;
            if(Boolean.getBoolean("capsulearena.tests.enabled"))preparedLogicalSnapshots.put(actor.getId(),new PreparedLogicalSnapshot(
                    bank.resources().form(),frame.hostFrame(),frame.scope(),baseCalls,attachRows,calls));
        }
    }
    public static PreparedObsLogicalPass prepareObsLogicalPass(UnitEntity actor,dev.capsulearena.client.render.SourcePreparedModelBank bank,
            dev.capsulearena.client.animation.SourceWorldLogicalClock.Frame frame,
            List<dev.capsulearena.animation.obs.ObsEventProcessor.FrameSelection> selections,Vec3 renderPosition,float renderYaw,float[] renderRoot){
        return new PreparedObsLogicalPass(actor,bank,frame,selections,renderPosition,renderYaw,renderRoot);
    }
    private static final Map<Integer, Map<String, LoadedEffectTable>> loadedEffectTables = new HashMap<>();
    private static final Map<Integer, dev.capsulearena.vfx.SourceSkillAttachmentState> skillAttachments = new HashMap<>();
    private static final Map<java.util.UUID,Long> skillFlashSequences=new HashMap<>();
    private static final Map<Integer,List<dev.capsulearena.network.SkillActivationFlashPayload>> pendingSkillFlashes=new HashMap<>();
    private record SkillFlashEntry(dev.capsulearena.network.SkillActivationFlashPayload event,int id,boolean sourceNodePresent,double nativeDeadline){}
    private static final Map<Integer,List<SkillFlashEntry>> skillFlashes=new HashMap<>();
    public static void receiveSkillActivationFlash(dev.capsulearena.network.SkillActivationFlashPayload event){
        var level=net.minecraft.client.Minecraft.getInstance().level;if(level==null)return;
        var actor=level.getEntity(event.actorId());if(!(actor instanceof UnitEntity)||!actor.getUUID().equals(event.actorUuid()))return;
        if(event.sequence()<=skillFlashSequences.getOrDefault(event.actorUuid(),0L))return;
        skillFlashSequences.put(event.actorUuid(),event.sequence());pendingSkillFlashes.computeIfAbsent(event.actorId(),ignored->new ArrayList<>()).add(event);
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player != null && player.getVehicle() == actor) {
            dev.capsulearena.client.audio.SourceAcquiredSoundInstance.playCue(
                    actor.getId(), "source-hud-skill-activate-2D", "0185");
        }
    }
    /** A packet event is kept across the metadata fence. AddEntity's active
     * snapshot, R, material refresh and every-frame polls never create flashes. */
    public static void synchronizeSkillActivationFlashes(UnitEntity actor,dev.capsulearena.client.render.SourceModelAppearanceBank models,Vec3 position,float yaw){
        var manager=ArenaEffectManager.getInstance();var pending=pendingSkillFlashes.get(actor.getId());
        if(pending!=null){var it=pending.iterator();while(it.hasNext()){
            var event=it.next();var bank=models.get(event.form());if(bank==null)continue;
            if(!event.actorUuid().equals(actor.getUUID())){it.remove();continue;}
            var asset=(BakedArenaModel)bank.asset();String path=dev.capsulearena.vfx.SourceSkillActivationFlash.path(event.skillId());var def=manager.getOrLoadEffectDef(path);
            if(def==null)throw new IllegalStateException("missing source skill activation flash "+path);
            int id=manager.createEffect(def,actor.getId(),position);var e=manager.getEffect(id);e.setSourceModelChildOwnsExpiry(true);e.setSourceModelParked(true);
            e.setSourceAttachmentTransform(new Vec3(0,10,0),Vec3.ZERO,new Vec3(.1f,.1f,.1f));
            boolean present=asset.hasSourceNodeExact(dev.capsulearena.vfx.SourceSkillActivationFlash.NODE);
            if(present){var unit=dev.capsulearena.data.UnitRegistry.getUnit(event.form());manager.attachEffect(id,AnimationBinding.sourceModelLoadedPose(asset),"NULL",unit.getScale(),asset.getMinY(),position,yaw);}
            double deadline=(double)def.emitters.stream().map(v->v.lifetimeMax).max(Float::compare).orElse(0f)*1.2;
            skillFlashes.computeIfAbsent(actor.getId(),ignored->new ArrayList<>()).add(new SkillFlashEntry(event,id,present,deadline));it.remove();
        }if(pending.isEmpty())pendingSkillFlashes.remove(actor.getId());}
        var binding=bindingCache.get(actor.getId());
        for(var entry:skillFlashes.getOrDefault(actor.getId(),List.of())){
            var e=manager.getEffect(entry.id());if(e==null)continue;
            boolean active=entry.sourceNodePresent()&&entry.event().form().equals(actor.getUnitId())&&binding!=null;
            e.setSourceModelParked(!active);
            if(active){bindModelOpacity(e,actor.getId());boolean admitted=binding.model().isEffectAttachmentVisible("NULL",binding.visibility().snapshot());
                e.setRenderEnabled(admitted);e.setSourceChildRenderAdmission(admitted);manager.attachEffect(entry.id(),binding.binding(),"NULL",binding.scale(),binding.floorMinY(),position,yaw);manager.updateBoneTransform(entry.id(),position,yaw);}
        }
    }
    public record SkillFlashSnapshot(dev.capsulearena.network.SkillActivationFlashPayload event,int id,String path,boolean sourceNodePresent,boolean present,boolean parked,
            boolean attached,float elapsed,float logicalSeconds,double nativeDeadline,Vec3 localPosition,Vec3 localScale){}
    public static List<SkillFlashSnapshot> skillFlashSnapshot(int actor){
        var manager=ArenaEffectManager.getInstance();return skillFlashes.getOrDefault(actor,List.of()).stream().map(i->{var e=manager.getEffect(i.id());
            return new SkillFlashSnapshot(i.event(),i.id(),dev.capsulearena.vfx.SourceSkillActivationFlash.path(i.event().skillId()),i.sourceNodePresent(),e!=null,e!=null&&e.isSourceModelParked(),
                e!=null&&e.isBoneAttached(),e==null?0:e.getElapsedTime(),e==null?0:e.getSourceLogicalLifetimeSeconds(),i.nativeDeadline(),e==null?Vec3.ZERO:e.getSourceAttachmentPosition(),e==null?Vec3.ZERO:e.getSourceAttachmentScale());}).toList();
    }

    private static final int CONTACT_STATUS_RENDER_GRACE_TICKS = 20;
    private static final Map<Integer, List<dev.capsulearena.network.ContactStatusEffectPayload>> pendingContactStatusEffects = new HashMap<>();
    private record ContactStatusEffect(int id, String form) {}
    private static final Map<Integer, List<ContactStatusEffect>> contactStatusEffects = new HashMap<>();

    public static void receiveContactStatusEffect(dev.capsulearena.network.ContactStatusEffectPayload payload) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null || !(level.getEntity(payload.victimId()) instanceof UnitEntity victim)
                || !victim.getUUID().equals(payload.victimUuid())) return;
        var pending = pendingContactStatusEffects.computeIfAbsent(victim.getId(), ignored -> new ArrayList<>());
        pending.removeIf(event -> payload.gameTick() - event.gameTick() > CONTACT_STATUS_RENDER_GRACE_TICKS);
        pending.add(payload);
    }

    public static void synchronizeContactStatusEffects(UnitEntity victim, Vec3 position, float yaw) {
        int entityId = victim.getId();
        if (!pendingContactStatusEffects.containsKey(entityId) && !contactStatusEffects.containsKey(entityId)) return;
        var binding = bindingCache.get(entityId);
        if (binding == null) return;
        var manager = ArenaEffectManager.getInstance();
        var pending = pendingContactStatusEffects.remove(entityId);
        boolean rootPresent = binding.model().hasSourceNodeExact("NULL");
        if (pending != null && rootPresent) {
            for (var event : pending) {
                if (!event.form().equals(victim.getUnitId()) || !event.victimUuid().equals(victim.getUUID())
                        || victim.level().getGameTime() - event.gameTick() > CONTACT_STATUS_RENDER_GRACE_TICKS) continue;
                var profile = dev.capsulearena.combat.SourceCombatItemRegistry.getStatusProfile(event.statusId());
                var scales = dev.capsulearena.combat.SourceContactStatusEffects.find(event.statusId());
                if (profile == null || scales == null) continue;
                var bounds = binding.model().getSourceCommonBounds();
                double effectY = Math.abs(bounds.maxY() - bounds.minY()) * victim.getSourceModelBaseScaleRaw() / 6.0;
                createContactStatusEffect(victim, profile.appliedEffectPath(), scales.applied(), 10.0, position);
                createContactStatusEffect(victim, profile.impactEffectPath(), scales.impact(), effectY, position);
            }
        }
        var active = contactStatusEffects.get(entityId);
        if (active == null) return;
        var iterator = active.iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var effect = manager.getEffect(entry.id());
            if (effect == null) {
                iterator.remove();
            } else if (!entry.form().equals(victim.getUnitId()) || !rootPresent) {
                manager.destroyEffect(entry.id());
                iterator.remove();
            } else {
                bindModelOpacity(effect, entityId);
                boolean visible = binding.model().isEffectAttachmentVisible("NULL", binding.visibility().snapshot());
                effect.setRenderEnabled(visible);
                effect.setSourceChildRenderAdmission(visible);
                manager.attachEffect(entry.id(), binding.binding(), "NULL", binding.scale(), binding.floorMinY(), position, yaw);
                manager.updateBoneTransform(entry.id(), position, yaw);
            }
        }
        if (active.isEmpty()) contactStatusEffects.remove(entityId);
    }

    private static void createContactStatusEffect(UnitEntity victim, String path, float scale, double y, Vec3 position) {
        if (scale <= 0 || path.isBlank()) return;
        var manager = ArenaEffectManager.getInstance();
        var definition = manager.getOrLoadEffectDef(path);
        if (definition == null) return;
        int id = manager.createEffect(definition, victim.getId(), position);
        var effect = manager.getEffect(id);
        effect.setSourceModelChildOwnsExpiry(true);
        effect.setSourceAttachmentTransform(new Vec3(0, y, 0), Vec3.ZERO, new Vec3(scale, scale, scale));
        contactStatusEffects.computeIfAbsent(victim.getId(), ignored -> new ArrayList<>())
                .add(new ContactStatusEffect(id, victim.getUnitId()));
    }

    /** CSkill shared/independent allocations and literal child memberships.
     * Current20 imported forms have at most ONE exact skill node per shared
     * pair. Multiple live parents need the parked world-matrix adapter, not
     * a guessed current-form reparent or a duplicate effect. */
    public static void synchronizeSkillAttachments(UnitEntity entity,
            dev.capsulearena.client.render.SourceModelAppearanceBank models,Vec3 position,float yaw) {
        var state=skillAttachments.computeIfAbsent(entity.getId(),unused->new dev.capsulearena.vfx.SourceSkillAttachmentState());
        var manager=ArenaEffectManager.getInstance();
        var forms=models.snapshot(0).stream().map(dev.capsulearena.client.render.SourceModelAppearanceBank.Snapshot::form).toList();
        state.synchronize(entity.getUnitId(),forms,entity.getSourceActiveUnitSkillIds(),new dev.capsulearena.vfx.SourceSkillAttachmentState.Driver(){
            public dev.capsulearena.vfx.SourceSkillAttachmentState.Creation create(dev.capsulearena.vfx.SourceSkillAttachmentState.Profile p,List<String> requested){
                var members=requested.stream().filter(form->((BakedArenaModel)models.get(form).asset()).hasSourceNodeExact(p.node())).toList();
                if(p.shared()&&members.size()>1)throw new IllegalStateException("shared skill multiple-parent world-matrix adapter remains OPEN: "+p.skillId()+" "+members);
                var definition=manager.getOrLoadEffectDef(p.path());
                if(definition==null)throw new IllegalStateException("missing source CSkill effect "+p.path());
                int id=manager.createEffect(definition,entity.getId(),position);var effect=manager.getEffect(id);
                effect.setSourceControllerPersistent(true);effect.setSourceModelParked(true);
                effect.setSourceAttachmentTransform(new Vec3(p.x(),p.y(),p.z()),Vec3.ZERO,new Vec3(p.scale(),p.scale(),p.scale()));
                // Native allocates even when Attach returns0. No root/NULL or
                // case-insensitive fallback is a substitute for its exact node.
                for(String form:members){
                    var asset=(BakedArenaModel)models.get(form).asset();
                    var formDef=dev.capsulearena.data.UnitRegistry.getUnit(form);if(formDef==null)throw new IllegalStateException("missing CSkill form "+form);
                    manager.attachEffect(id,AnimationBinding.sourceModelLoadedPose(asset),p.node(),formDef.getScale(),asset.getMinY(),position,yaw);
                }
                return new dev.capsulearena.vfx.SourceSkillAttachmentState.Creation(id,members,members.isEmpty()?"":members.getLast());
            }
            public void detach(int id){var effect=manager.getEffect(id);if(effect!=null){effect.detachFromBone();effect.setSourceModelParked(true);}}
            public void destroy(int id){manager.destroyEffect(id);}
        });
        BindingInfo info=bindingCache.get(entity.getId());
        for(var instance:state.snapshot()){
            var effect=manager.getEffect(instance.handle());if(effect==null)continue;
            boolean current=instance.memberships().contains(entity.getUnitId())&&!instance.released();
            boolean attached=current&&info!=null&&info.model().hasSourceNodeExact(instance.profile().node());
            effect.setSourceModelParked(!attached);
            if(attached){
                bindModelOpacity(effect,entity.getId());
                boolean admitted=info.model().isEffectAttachmentVisible(instance.profile().node(),info.visibility().snapshot());
                effect.setRenderEnabled(admitted);effect.setSourceChildRenderAdmission(admitted);
                manager.attachEffect(instance.handle(),info.binding(),instance.profile().node(),info.scale(),info.floorMinY(),position,yaw);
                manager.updateBoneTransform(instance.handle(),position,yaw);
            }
        }
    }
    public record SkillAttachmentSnapshot(int skillId,String form,int id,String path,String node,boolean released,
            boolean present,boolean attached,boolean parked,boolean renderEnabled,float elapsed,int particles,
            Vec3 position,Vec3 localPosition,Vec3 localScale,List<String> memberships,String parentForm,float logicalSeconds,boolean childRenderAdmitted) { }
    public static List<SkillAttachmentSnapshot> skillAttachmentSnapshot(int entityId){
        var state=skillAttachments.get(entityId);if(state==null)return List.of();var manager=ArenaEffectManager.getInstance();
        return state.snapshot().stream().map(i->{var e=manager.getEffect(i.handle());return new SkillAttachmentSnapshot(i.skillId(),i.form(),i.handle(),i.profile().path(),i.profile().node(),
                i.released(),e!=null,e!=null&&e.isBoneAttached(),e!=null&&e.isSourceModelParked(),e!=null&&e.isRenderEnabled(),e==null?0:e.getElapsedTime(),e==null?0:e.activeParticleCount(),
                e==null?Vec3.ZERO:e.getPosition(),e==null?Vec3.ZERO:e.getSourceAttachmentPosition(),e==null?Vec3.ZERO:e.getSourceAttachmentScale(),i.memberships(),i.parentForm(),e==null?0:e.getSourceLogicalLifetimeSeconds(),e!=null&&e.isSourceChildRenderAdmitted());}).toList();
    }
    /** A charge stage's start effect: one effect per node name of the attached record (0x6B5580). */
    private record ChargeAttachment(int record, List<Integer> effects, List<String> nodes) { }
    private record ChargeReachedEffect(int record, int effect, String node) { }
    private static final Map<Integer, ChargeAttachment> chargeAttachments = new HashMap<>();
    private static final Map<Integer, List<dev.capsulearena.network.ChargeCuePayload>> pendingChargeReached = new HashMap<>();
    private static final Map<Integer, List<ChargeReachedEffect>> chargeReachedEffects = new HashMap<>();
    private static final Map<java.util.UUID, Long> chargeCueSequences = new HashMap<>();
    private record PredictedChargeCue(boolean reached, int record, long gameTime) {}
    private static final Map<java.util.UUID, List<PredictedChargeCue>> predictedChargeCues = new HashMap<>();
    private static final Map<java.util.UUID, List<PredictedChargeCue>> serverPlayedChargeCues = new HashMap<>();
    private static long predictedChargeCueCount, suppressedChargeCueEchoCount;

    public static long predictedChargeCueCount() { return predictedChargeCueCount; }
    public static long suppressedChargeCueEchoCount() { return suppressedChargeCueEchoCount; }

    public static void clearServerPlayedChargeCues(java.util.UUID actorUuid) {
        if (actorUuid != null) serverPlayedChargeCues.remove(actorUuid);
    }

    public static void playLocalPredictedChargeCue(
            int actorId, java.util.UUID actorUuid, dev.capsulearena.combat.SourceChargePresentation.Cue cue) {
        var minecraft = net.minecraft.client.Minecraft.getInstance();
        var level = minecraft.level;
        if (level == null || minecraft.player == null || minecraft.player.getVehicle() == null
                || minecraft.player.getVehicle().getId() != actorId) return;
        boolean reached = cue.kind() == dev.capsulearena.combat.SourceChargePresentation.Kind.REACHED;
        int record = cue.stage().record();
        var stage = chargeStage(record);
        var effect = reached ? stage.reached() : stage.start();
        if (!effect.sound().isEmpty()) {
            predictedChargeCueCount++;
            long nowTick = level.getGameTime();
            if (consumeChargeCue(serverPlayedChargeCues, actorUuid, reached, record, nowTick, 20)) {
                suppressedChargeCueEchoCount++;
                return;
            }
            var voice = dev.capsulearena.client.audio.SourceAcquiredSoundInstance.playCue(actorId,
                    reached ? "source-charge-reached-2D" : "source-charge-start-2D", effect.sound());
            if (voice != null) {
                predictedChargeCues.computeIfAbsent(actorUuid, ignored -> new ArrayList<>())
                        .add(new PredictedChargeCue(reached, record, nowTick));
            }
        }
    }

    /**
     * A charge cue of a unit. 0x6B6340 and 0x6B6470 play their sound only for
     * the local unit, so only its pilot hears it; a reached cue's one-time
     * effect waits for the unit's next frame.
     */
    public static void receiveChargeCue(dev.capsulearena.network.ChargeCuePayload cue) {
        var minecraft = net.minecraft.client.Minecraft.getInstance();
        var level = minecraft.level;
        if (level == null) return;
        var actor = level.getEntity(cue.actorId());
        if (!(actor instanceof UnitEntity) || !actor.getUUID().equals(cue.actorUuid())) return;
        if (cue.sequence() <= chargeCueSequences.getOrDefault(cue.actorUuid(), 0L)) return;
        chargeCueSequences.put(cue.actorUuid(), cue.sequence());
        var stage = chargeStage(cue.record());
        var effect = cue.reached() ? stage.reached() : stage.start();
        boolean pilot = minecraft.player != null && minecraft.player.getVehicle() == actor;
        if (pilot && !effect.sound().isEmpty()) {
            long nowTick = level.getGameTime();
            boolean suppressed = consumeChargeCue(predictedChargeCues, cue.actorUuid(), cue.reached(), cue.record(), nowTick, 60);
            if (!suppressed) {
                var voice = dev.capsulearena.client.audio.SourceAcquiredSoundInstance.playCue(actor.getId(),
                        cue.reached() ? "source-charge-reached-2D" : "source-charge-start-2D", effect.sound());
                if (voice != null) {
                    serverPlayedChargeCues.computeIfAbsent(cue.actorUuid(), ignored -> new ArrayList<>())
                            .add(new PredictedChargeCue(cue.reached(), cue.record(), nowTick));
                }
            } else {
                suppressedChargeCueEchoCount++;
            }
        }
        if (cue.reached())
            pendingChargeReached.computeIfAbsent(actor.getId(), ignored -> new ArrayList<>()).add(cue);
    }

    private static boolean consumeChargeCue(
            Map<java.util.UUID, List<PredictedChargeCue>> store,
            java.util.UUID actorUuid, boolean reached, int record, long nowTick, long maxAgeTicks) {
        var list = store.get(actorUuid);
        if (list == null || list.isEmpty()) return false;
        list.removeIf(entry -> Math.abs(nowTick - entry.gameTime()) > maxAgeTicks);
        for (int i = 0; i < list.size(); i++) {
            var entry = list.get(i);
            if (entry.reached() == reached && entry.record() == record) {
                list.remove(i);
                return true;
            }
        }
        return false;
    }

    /**
     * The unit's charge effects for this frame. The attached record's start
     * effect is created at each of its node names and kept until the record
     * changes (0x6B4690 then deletes them); a reached stage's effect plays once
     * at each of its nodes (0x6B58E0). An effect attaches only to a node of
     * exactly its name (0xBEFAB0).
     */
    public static void synchronizeChargeEffects(UnitEntity entity, Vec3 position, float yaw) {
        var manager = ArenaEffectManager.getInstance();
        int entityId = entity.getId();
        int record = entity.getSourceChargeAttachedRecord();
        var attachment = chargeAttachments.get(entityId);
        if (attachment != null && attachment.record() != record) {
            attachment.effects().forEach(manager::destroyEffect);
            chargeAttachments.remove(entityId);
            attachment = null;
        }
        if (attachment == null && record != 0) {
            var start = chargeStage(record).start();
            var effects = new ArrayList<Integer>();
            for (String ignored : start.nodeNames())
                effects.add(createChargeEffect(manager, start, entityId, position, true));
            attachment = new ChargeAttachment(record, List.copyOf(effects), start.nodeNames());
            chargeAttachments.put(entityId, attachment);
        }
        var info = bindingCache.get(entityId);
        if (attachment != null)
            for (int index = 0; index < attachment.effects().size(); index++)
                showModelKeptEffect(manager, attachment.effects().get(index), attachment.nodes().get(index),
                        info, entityId, position, yaw);
        var pending = pendingChargeReached.remove(entityId);
        if (pending != null) {
            for (var cue : pending) {
                var reached = chargeStage(cue.record()).reached();
                for (String node : reached.nodeNames()) {
                    // 0xBEFAB0 attaches nothing to a missing node; such an effect is never shown.
                    if (info == null || !info.model().hasSourceNodeExact(node)) continue;
                    chargeReachedEffects.computeIfAbsent(entityId, ignored -> new ArrayList<>()).add(
                            new ChargeReachedEffect(cue.record(),
                                    createChargeEffect(manager, reached, entityId, position, false), node));
                }
            }
        }
        var reachedEffects = chargeReachedEffects.get(entityId);
        if (reachedEffects != null) {
            reachedEffects.removeIf(entry -> manager.getEffect(entry.effect()) == null);
            for (var entry : reachedEffects)
                showModelKeptEffect(manager, entry.effect(), entry.node(), info, entityId, position, yaw);
            if (reachedEffects.isEmpty()) chargeReachedEffects.remove(entityId);
        }
    }

    private static dev.capsulearena.combat.SourceChargeWeapons.Stage chargeStage(int record) {
        var stage = dev.capsulearena.combat.SourceChargeWeapons.stage(record);
        if (stage == null) throw new IllegalStateException("unknown charge record " + record);
        return stage;
    }

    /** 0x6B5580 (start, kept by its model: +0x109 = 1) and 0x6B58E0 (reached, a one-time child). */
    private static int createChargeEffect(ArenaEffectManager manager,
                                          dev.capsulearena.combat.SourceChargeWeapons.Effect source,
                                          int entityId, Vec3 position, boolean keptByModel) {
        var definition = manager.getOrLoadEffectDef(source.path());
        if (definition == null) throw new IllegalStateException("missing charge effect " + source.path());
        int handle = manager.createEffect(definition, entityId, position);
        var effect = manager.getEffect(handle);
        if (keptByModel) effect.setSourceModelResourceOwned(true);
        else effect.setSourceModelChildOwnsExpiry(true);
        effect.setSourceModelParked(true);
        float scale = source.scale();
        effect.setSourceAttachmentTransform(Vec3.ZERO, Vec3.ZERO, new Vec3(scale, scale, scale));
        return handle;
    }

    /** Shows a model-kept effect at its node, or parks it when there is no node to hold it
     * ({@code info} null or without that node) or its run has ended. */
    private static void showModelKeptEffect(ArenaEffectManager manager, int handle, String node, BindingInfo info,
                                         int entityId, Vec3 position, float yaw) {
        var effect = manager.getEffect(handle);
        if (effect == null) return;
        // A model-kept effect whose run ended stays detached (BEA570).
        boolean ended = effect.isSourceModelResourceOwned() && effect.wasSourceEverAttached()
                && !effect.isSourceLogicalActive();
        String attachNode = info == null ? null : resolveRootNodeOrFallback(info.model(), node);
        boolean attached = !ended && info != null && attachNode != null;
        effect.setSourceModelParked(!attached);
        if (!attached) return;
        bindModelOpacity(effect, entityId);
        boolean admitted = info.model().isEffectAttachmentVisible(attachNode, info.visibility().snapshot());
        effect.setRenderEnabled(admitted);
        effect.setSourceChildRenderAdmission(admitted);
        manager.attachEffect(handle, info.binding(), attachNode, info.scale(), info.floorMinY(), position, yaw);
        manager.updateBoneTransform(handle, position, yaw);
    }

    public record ChargeEffectSnapshot(int record, boolean reached, String node, boolean present,
                                       boolean attached, boolean parked, Vec3 localScale) { }

    /** The unit's charge effects: the attached start effects, then the playing reached ones. */
    public static List<ChargeEffectSnapshot> chargeEffectSnapshot(int entityId) {
        var manager = ArenaEffectManager.getInstance();
        var snapshot = new ArrayList<ChargeEffectSnapshot>();
        var attachment = chargeAttachments.get(entityId);
        if (attachment != null)
            for (int index = 0; index < attachment.effects().size(); index++)
                snapshot.add(chargeEffectSnapshot(manager, attachment.record(), false,
                        attachment.nodes().get(index), attachment.effects().get(index)));
        for (var entry : chargeReachedEffects.getOrDefault(entityId, List.of()))
            snapshot.add(chargeEffectSnapshot(manager, entry.record(), true, entry.node(), entry.effect()));
        return List.copyOf(snapshot);
    }

    private static ChargeEffectSnapshot chargeEffectSnapshot(ArenaEffectManager manager, int record, boolean reached,
                                                             String node, int handle) {
        var effect = manager.getEffect(handle);
        return new ChargeEffectSnapshot(record, reached, node, effect != null,
                effect != null && effect.isBoneAttached(), effect != null && effect.isSourceModelParked(),
                effect == null ? Vec3.ZERO : effect.getSourceAttachmentScale());
    }

    public static List<Integer> unconsumedSharedSkillAttachments(int entityId){
        var state=skillAttachments.get(entityId);return state==null?List.of():state.unconsumedShared();
    }

    /** CModelObs MakeResArray constructs every CEffect before Global/ATTACH.
     * +109 is resource ownership. No parent/scene admission yet: park the MC
     * adapter until ATTACH; this is not a native visibility-flag assertion. */
    public static int prepareObsEffectResource(UnitEntity entity, String modelOwner, BakedArenaModel asset,
                                               dev.capsulearena.animation.obs.ObsResourceTable.Resource resource) {
        var tables = loadedEffectTables.computeIfAbsent(entity.getId(), unused -> new HashMap<>());
        var table = tables.get(modelOwner);
        if (table != null && table.asset() != asset) {
            table.effects().values().forEach(ArenaEffectManager.getInstance()::destroyEffect); tables.remove(modelOwner); table = null;
        }
        if (table == null) { table = new LoadedEffectTable(asset, new HashMap<>()); tables.put(modelOwner, table); }
        Integer existing = table.effects().get(resource.index());
        if (existing != null) return existing;
        var manager = ArenaEffectManager.getInstance();
        var definition = manager.getOrLoadEffectDefForModel(asset.getSourceAssetModelKey(),resource.path());
        if (definition == null) throw new IllegalStateException("missing source CEffect resource: " + resource.path());
        int id = manager.createEffect(definition, entity.getId(), initialObsPosition(entity));
        var effect = manager.getEffect(id); effect.setSourceModelResourceOwned(true); effect.setSourceControllerPersistent(true); effect.setSourceModelParked(true);
        if(resource.global())effect.requireSourceParentPush(null);
        table.effects().put(resource.index(), id); return id;
    }

    /** A model whose resource vector constructs no effect still owns a loaded (empty) effect table, as one
     * whose effects were all constructed does; the frame receipt names the model through it. Every original
     * model constructs at least one effect, so for them the table already exists. */
    public static void ensureObsEffectTable(UnitEntity entity, String modelOwner, BakedArenaModel asset) {
        var tables = loadedEffectTables.computeIfAbsent(entity.getId(), unused -> new HashMap<>());
        var table = tables.get(modelOwner);
        if (table != null && table.asset() != asset) {
            table.effects().values().forEach(ArenaEffectManager.getInstance()::destroyEffect); tables.remove(modelOwner); table = null;
        }
        if (table == null) tables.put(modelOwner, new LoadedEffectTable(asset, new HashMap<>()));
    }

    /** The already-loaded model resource table owns an OBS effect's bank.
     * Parked forms retain their own asset; never infer it from the active unit. */
    public static ArenaEffectDef loadObsEffectDefinition(int entityId, String modelOwner,
            dev.capsulearena.animation.obs.ObsDataStore store, String nativeEffectPath) {
        var table = loadedEffectTables.getOrDefault(entityId, Map.of()).get(modelOwner);
        if (table != null && table.asset().getObsDataStore() == store)
            return ArenaEffectManager.getInstance().getOrLoadEffectDefForModel(
                    table.asset().getSourceAssetModelKey(),nativeEffectPath);
        if (table != null && dev.capsulearena.data.SourceAssetNamespace.historicalModel(
                table.asset().getSourceAssetModelKey()))
            throw new IllegalStateException("historical OBS store requires explicit effect-bank attribution: " + modelOwner);
        // Unprepared legacy/test callers have no attributed model bank. Do not
        // manufacture historical attribution from the entity's current form.
        return ArenaEffectManager.getInstance().getOrLoadEffectDef(nativeEffectPath);
    }
    public record LoadedEffectSnapshot(String owner, int commonIndex, int id, String path, boolean attached,
                                       boolean parked, boolean renderEnabled, float elapsed, boolean everAttached) { }
    public static List<LoadedEffectSnapshot> loadedEffectSnapshot(int entityId) {
        var rows = new ArrayList<LoadedEffectSnapshot>(); var manager = ArenaEffectManager.getInstance();
        loadedEffectTables.getOrDefault(entityId, Map.of()).forEach((owner, table) -> table.effects().forEach((index, id) -> {
            var effect = manager.getEffect(id);
            if (effect != null) rows.add(new LoadedEffectSnapshot(owner, index, id, effect.def.sourcePath,
                    effect.isBoneAttached(), effect.isSourceModelParked(), effect.isRenderEnabled(), effect.getElapsedTime(), effect.wasSourceEverAttached()));
        }));
        return List.copyOf(rows);
    }
    private static int preparedEffect(int entityId, String owner, int commonIndex) {
        var table = loadedEffectTables.getOrDefault(entityId, Map.of()).get(owner);
        return table == null ? -1 : table.effects().getOrDefault(commonIndex, -1);
    }
    public enum EffectLookupStatus { EXACT_HANDLE,INVALID_OWNER,FOREIGN_ACTION,MISSING_DESCRIPTOR,WRONG_KIND,
        MISSING_BANK,WRONG_BANK,MISSING_MAPPING,MISSING_LIVE_EFFECT,MAPPED_IDENTITY_MISMATCH,INCOHERENT_MEMBERSHIP }
    public record EffectMembership(String form,boolean active,int attached,int detached,boolean tracked){}
    /** Asset/store references identify owners only. The effect-state values
     * and memberships are immutable reads, not a reservation or type-6 commit. */
    public record PreparedEffectView(EffectLookupStatus status,String form,String modelOwner,int localIndex,
            dev.capsulearena.animation.obs.ObsResourceTable.Resource descriptor,BakedArenaModel asset,
            dev.capsulearena.animation.obs.ObsDataStore store,int effectId,
            ArenaEffect.StateSnapshot state,List<EffectMembership> memberships,int descriptorMappings){
        public PreparedEffectView {memberships=List.copyOf(memberships);}
    }
    /** Pure unit-form bank lookup. No construction, detach, restore, path
     * search, active-form inference, parent sampling or logical update. */
    public static PreparedEffectView inspectPreparedObsEffect(int entityId,String form,BakedArenaModel asset,
            dev.capsulearena.animation.obs.ObsDataStore store,dev.capsulearena.animation.obs.ObsAnimationData action,int localIndex){
        EffectLookupStatus status;var descriptor=store==null||action==null?null:store.getSourceResource(action,localIndex);
        String owner=form==null||form.isBlank()?"":dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(form);
        int id=-1;ArenaEffect.StateSnapshot state=null;var membership=new ArrayList<EffectMembership>();int mappings=0;
        if(owner.isBlank()||asset==null||store==null)status=EffectLookupStatus.INVALID_OWNER;
        else if(store.getAnimations().get(action==null?"":action.getAnimationName())!=action||action==null)status=EffectLookupStatus.FOREIGN_ACTION;
        else if(descriptor==null)status=EffectLookupStatus.MISSING_DESCRIPTOR;
        else if(descriptor.type()!=dev.capsulearena.animation.obs.ObsDataStore.RES_TYPE_EFFECT)status=EffectLookupStatus.WRONG_KIND;
        else{
            var table=loadedEffectTables.getOrDefault(entityId,Map.of()).get(owner);
            if(table==null)status=EffectLookupStatus.MISSING_BANK;
            else if(table.asset()!=asset||asset.getObsDataStore()!=store)status=EffectLookupStatus.WRONG_BANK;
            else{
                var mapped=table.effects().get(descriptor.index());
                if(mapped==null)status=EffectLookupStatus.MISSING_MAPPING;
                else{
                    id=mapped;state=ArenaEffectManager.getInstance().effectStateSnapshot(id).orElse(null);
                    if(state==null)status=EffectLookupStatus.MISSING_LIVE_EFFECT;
                    else{
                        status=state.entityId()==entityId&&state.resourceOwned()?EffectLookupStatus.EXACT_HANDLE:EffectLookupStatus.MAPPED_IDENTITY_MISMATCH;
                        String active=activeObsModelOwners.get(entityId);
                        addEffectMembership(membership,active,true,activeObsEffects.get(entityId),detachedObsEffects.get(entityId),trackedObsEffects.get(entityId),id);
                        for(var bank:parkedObsModels.getOrDefault(entityId,Map.of()).entrySet())
                            addEffectMembership(membership,bank.getKey(),false,bank.getValue().attached(),bank.getValue().detached(),bank.getValue().tracked(),id);
                        for(var loaded:loadedEffectTables.getOrDefault(entityId,Map.of()).values())
                            for(int effectId:loaded.effects().values())if(effectId==id)mappings++;
                        if(mappings!=1||membership.stream().anyMatch(m->!form.equals(m.form())))status=EffectLookupStatus.MAPPED_IDENTITY_MISMATCH;
                        int attached=membership.stream().mapToInt(EffectMembership::attached).sum();
                        int detached=membership.stream().mapToInt(EffectMembership::detached).sum();
                        if(status==EffectLookupStatus.EXACT_HANDLE&&(membership.size()>1||attached>1||detached>1
                                ||attached>0&&detached>0||state.attached()!=(attached==1)
                                ||state.everAttached()&&membership.isEmpty()))status=EffectLookupStatus.INCOHERENT_MEMBERSHIP;
                    }
                }
            }
        }
        return new PreparedEffectView(status,form,owner,localIndex,descriptor,asset,store,id,state,membership,mappings);
    }
    private static void addEffectMembership(List<EffectMembership> output,String form,boolean active,
            List<ObsEffectEntry> attached,List<ObsEffectEntry> detached,Set<Integer> tracked,int id){
        int a=attached==null?0:(int)attached.stream().filter(e->e.effectId()==id).count();
        int d=detached==null?0:(int)detached.stream().filter(e->e.effectId()==id).count();
        boolean t=tracked!=null&&tracked.contains(id);
        if(a!=0||d!=0||t)output.add(new EffectMembership(form,active,a,d,t));
    }
    private static long animationScopeStopCount;
    private static long exactNodeAttachSuccessCount;
    private static long exactNodeAttachFailureCount;
    private static final String SOURCE_DIVE_EFFECT_NODE = "NULL";
    private static final Vec3 SOURCE_DIVE_EFFECT_ROTATION = new Vec3(90.0, 0.0, 0.0);
    private static final Vec3 SOURCE_DIVE_EFFECT_SCALE = new Vec3(0.2, 0.2, 0.2);

    private static @org.jetbrains.annotations.Nullable String resolveRootNodeOrFallback(
            @org.jetbrains.annotations.Nullable BakedArenaModel model, String preferredNode) {
        if (model == null) return null;
        if (model.hasSourceNodeExact(preferredNode)) return preferredNode;
        String rootName = model.getRootBoneName();
        return rootName != null && !rootName.isBlank() && model.hasSourceNodeExact(rootName) ? rootName : null;
    }

    private MechVfx() {}

    /** Adapter rollback for one failed form load. Exact asset/form guards
     * prevent failure cleanup from deleting a different model generation. */
    public static void retireFailedObsModel(int entityId,String form,BakedArenaModel asset) {
        String owner=dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(form);
        var ids=new HashSet<Integer>();
        var tables=loadedEffectTables.get(entityId);
        var table=tables==null?null:tables.get(owner);
        if(table!=null&&table.asset()==asset){ids.addAll(table.effects().values());tables.remove(owner);}
        if(tables!=null)for(var other:tables.values())ids.removeAll(other.effects().values());
        var removedChildren=new HashSet<Integer>();
        if(form.equals(activeObsModelOwners.get(entityId))&&activeObsModelAssets.get(entityId)==asset){
            var attached=activeObsEffects.remove(entityId);if(attached!=null)attached.forEach(e->removedChildren.add(e.effectId()));
            var detached=detachedObsEffects.remove(entityId);if(detached!=null)detached.forEach(e->removedChildren.add(e.effectId()));
            trackedObsEffects.remove(entityId);globalObsEffectTransforms.remove(entityId);actionObsEffectTransforms.remove(entityId);
            weaponEffectResets.remove(entityId);opacityRoots.remove(entityId);
            activeObsModelOwners.remove(entityId);activeObsModelAssets.remove(entityId);
            bindingCache.remove(entityId);weaponCache.remove(entityId);boosterCache.remove(entityId);
        }
        var parked=parkedObsModels.get(entityId);var saved=parked==null?null:parked.get(form);
        if(saved!=null&&saved.asset()==asset){
            if(saved.attached()!=null)saved.attached().forEach(e->removedChildren.add(e.effectId()));
            if(saved.detached()!=null)saved.detached().forEach(e->removedChildren.add(e.effectId()));
            parked.remove(form);
        }
        // Physical child-list membership is NOT Common-table ownership: a
        // different form's prepared resource can attach to this model. Keep
        // such objects allocated, but never keep a failed model as parent.
        for(int id:removedChildren)if(!ids.contains(id)){
            var effect=ArenaEffectManager.getInstance().getEffect(id);
            if(effect!=null){effect.detachFromBone();effect.setSourceModelParked(true);}
            removeParkedAttachmentAliases(entityId,id);
        }
        // A prepared source object may have aliases after a carrier-form
        // attach. Remove only these failed IDs, never another form's bank.
        for(int id:ids){
            var attached=activeObsEffects.get(entityId);if(attached!=null)attached.removeIf(e->e.effectId()==id);
            var detached=detachedObsEffects.get(entityId);if(detached!=null)detached.removeIf(e->e.effectId()==id);
            var tracked=trackedObsEffects.get(entityId);if(tracked!=null)tracked.remove(id);
            removeParkedAttachmentAliases(entityId,id);
            ArenaEffectManager.getInstance().destroyEffect(id);
        }
    }

    /** Native CUnit swaps two existing CModel pointers; it does not release either resource table. */
    public static void activateObsModelResources(int entityId, String form, BakedArenaModel asset) {
        String previous = activeObsModelOwners.get(entityId);
        if (form.equals(previous) && activeObsModelAssets.get(entityId) == asset) return;
        var banks = parkedObsModels.computeIfAbsent(entityId, unused -> new HashMap<>());
        if (previous != null) {
            var saved = new SavedObsModel(activeObsModelAssets.get(entityId),
                    activeObsEffects.remove(entityId), trackedObsEffects.remove(entityId), detachedObsEffects.remove(entityId),
                    globalObsEffectTransforms.remove(entityId), actionObsEffectTransforms.remove(entityId),
                    weaponEffectResets.remove(entityId), opacityRoots.remove(entityId));
            parkAttachedEffects(saved, true); banks.put(previous, saved);
        }
        var restored = banks.remove(form);
        if (restored != null && restored.asset() != asset) {
            destroySavedModelEffects(restored); restored = null; // real asset reload, not an R swap
        }
        if (restored != null) {
            putIfPresent(activeObsEffects, entityId, restored.attached());
            putIfPresent(trackedObsEffects, entityId, restored.tracked());
            putIfPresent(detachedObsEffects, entityId, restored.detached());
            putIfPresent(globalObsEffectTransforms, entityId, restored.globalTransforms());
            putIfPresent(actionObsEffectTransforms, entityId, restored.actionTransforms());
            putIfPresent(weaponEffectResets, entityId, restored.weaponReset());
            putIfPresent(opacityRoots, entityId, restored.opacity());
            parkAttachedEffects(restored, false);
        }
        activeObsModelOwners.put(entityId, form); activeObsModelAssets.put(entityId, asset);
        bindingCache.remove(entityId); weaponCache.remove(entityId); boosterCache.remove(entityId);
    }
    private static <T> void putIfPresent(Map<Integer, T> map, int entityId, T value) {
        if (value != null) map.put(entityId, value);
    }
    private static void parkAttachedEffects(SavedObsModel bank, boolean parked) {
        if (bank.attached() == null) return;
        var manager = ArenaEffectManager.getInstance();
        for (var entry : bank.attached()) {
            var effect = manager.getEffect(entry.effectId());
            if (effect != null && effect.isBoneAttached()) effect.setSourceModelParked(parked);
        }
    }
    private static void destroySavedModelEffects(SavedObsModel bank) {
        var manager = ArenaEffectManager.getInstance();
        if (bank.attached() != null) for (var entry : bank.attached()) manager.destroyEffect(entry.effectId());
        if (bank.detached() != null) for (var entry : bank.detached()) manager.destroyEffect(entry.effectId());
    }

    public record BindingInfo(AnimationBinding binding, BakedArenaModel model,
                              float scale, float floorMinY,
                              dev.capsulearena.vfx.SourceWeaponVisibilityState visibility,
                              dev.capsulearena.client.render.SourceModelAppearanceBank.Entry modelOwner) {}

    /** Publish the three independent source-owned CModel opacity channels. */
    public static void publishModelOpacity(int entityId,float factor368,float factorEc,
                                           float factor388,long sourceUpdate) {
        opacityRoots.computeIfAbsent(entityId,key -> new dev.capsulearena.vfx.SourceEffectOpacityState.Root(true))
                .publish(factor368,factorEc,factor388,sourceUpdate);
    }

    private static void bindModelOpacity(ArenaEffect effect,int entityId) {
        if(effect!=null)effect.bindSourceOpacityRoot(opacityRoots.computeIfAbsent(entityId,
                key -> new dev.capsulearena.vfx.SourceEffectOpacityState.Root(true)));
    }
    /** A C56080 setter mutation is independent of camera-only EC publication.
     * Invalidate the child's opacity observation, not its particle/lifetime clock. */
    public static void publishModelOpacityWithFade(int entityId,float factor368,float factorEc,float factor388,
                                                   long sourceUpdate,long fadeCommands){
        opacityRoots.computeIfAbsent(entityId,key->new dev.capsulearena.vfx.SourceEffectOpacityState.Root(true))
                .publishWithFade(factor368,factorEc,factor388,sourceUpdate,fadeCommands);
    }

    private record ObsEffectEntry(int effectId, String effectPath, String boneName,
                                  int resourceIndex, boolean globalScope) {}
    private record TerrainBoostEffectEntry(
            int effectId, SourceTerrainBoostVfxRuntime.Profile profile) {}
    private record TerrainBoostSignature(int terrainMask, int direction,
                                         List<String> paths) {}
    private record ObsEffectTransform(Vec3 position, Vec3 rotation, Vec3 scale) {
        private static final ObsEffectTransform IDENTITY = new ObsEffectTransform(
                Vec3.ZERO, Vec3.ZERO, new Vec3(1.0, 1.0, 1.0));
        private ObsEffectTransform withPosition(Vec3 value) {
            return new ObsEffectTransform(value, rotation, scale);
        }
        private ObsEffectTransform withRotation(Vec3 value) {
            return new ObsEffectTransform(position, value, scale);
        }
        private ObsEffectTransform withScale(Vec3 value) {
            return new ObsEffectTransform(position, rotation, value);
        }
    }

    /** Called by UnitMeshRenderer after computing animated booster bone transforms. */
    public static void setBoosterPositions(int entityId, double[][] positions) {
        boosterCache.put(entityId, positions);
    }

    public record WeaponNodeSample(dev.capsulearena.combat.SourceHardpointSnapshot snapshot,
                                   Vec3 worldPosition, int capturedTick) {}

    /** Identity and relative offset are sampled atomically with the actual ANI pose. */
    public static void setWeaponPositions(int entityId, WeaponNodeSample[] positions) {
        weaponCache.put(entityId, positions.clone());
    }
    public static void setWeaponMemberPositions(UnitEntity entity,
            Map<Integer, List<dev.capsulearena.combat.SourceWeaponMemberSnapshot>> slots) {
        var copy = new HashMap<Integer, List<dev.capsulearena.combat.SourceWeaponMemberSnapshot>>();
        slots.forEach((slot,list) -> copy.put(slot,List.copyOf(list)));
        weaponMemberCache.put(entity.getId(),new WeaponMembers(entity.getUnitId(),entity.tickCount,Map.copyOf(copy)));
    }
    public static List<dev.capsulearena.combat.SourceWeaponMemberSnapshot> getWeaponMembers(UnitEntity entity, int slot) {
        var bank = weaponMemberCache.get(entity.getId());
        return bank != null && bank.form().equals(entity.getUnitId())
                && dev.capsulearena.combat.SourceHardpointSnapshot.fresh(entity.tickCount,bank.tick(),2)
                ? bank.slots().getOrDefault(slot,List.of()) : List.of();
    }
    /** Empty fresh bank = actual model lookup absence; no fresh bank = no
     * new sample. They must never share one transport representation. */
    public static boolean hasFreshWeaponSamples(UnitEntity entity){
        var bank=weaponMemberCache.get(entity.getId());
        return bank!=null&&bank.form().equals(entity.getUnitId())
                &&dev.capsulearena.combat.SourceHardpointSnapshot.fresh(entity.tickCount,bank.tick(),2);
    }

    public static dev.capsulearena.combat.SourceHardpointSnapshot getWeaponSnapshot(
            UnitEntity entity, int slot) {
        var sample = getWeaponSample(entity, slot);
        return sample == null ? null : sample.snapshot();
    }

    /** Keep validated identity, offset and rendered world position together.
     * HUD preview must not substitute the entity's next-tick origin. */
    public static WeaponNodeSample getWeaponSample(UnitEntity entity, int slot) {
        var positions = weaponCache.get(entity.getId());
        if (positions == null || slot < 0 || slot >= positions.length || positions[slot] == null)
            return null;
        var sample = positions[slot];
        var snapshot = sample.snapshot();
        return snapshot.matches(entity.getId(), entity.getUnitId(), slot,
                entity.getSourceHardpointAmmoIdentity(slot))
                && dev.capsulearena.combat.SourceHardpointSnapshot.fresh(
                entity.tickCount, sample.capturedTick(), 2) ? sample : null;
    }

    /** Latest animated world-space hardpoint for one source weapon slot. */
    public static Vec3 getWeaponPosition(int entityId, int slot) {
        var positions = weaponCache.get(entityId);
        if (positions == null || slot < 0 || slot >= positions.length
                || positions[slot] == null) {
            return null;
        }
        return positions[slot].worldPosition();
    }

    /** Stores the latest animation binding for OBS/ZFX bone attachment. */
    public static void setAnimationBinding(int entityId, AnimationBinding binding,
                                           BakedArenaModel model,
                                           float scale, float floorMinY,
                                           dev.capsulearena.vfx.SourceWeaponVisibilityState visibility,
                                           dev.capsulearena.client.render.SourceModelAppearanceBank.Entry modelOwner) {
        if(modelOwner==null||modelOwner.asset()!=model||binding.getModel()!=model)
            throw new IllegalArgumentException("exact live model/binding owner required");
        bindingCache.put(entityId, new BindingInfo(binding, model, scale, floorMinY, visibility,modelOwner));
    }

    /** Current EXE C560D0 -> BEDED0 -> C13800 -> BEA3E0. This is
     * per actual world-model Push, including render-only frames: no parent
     * sampling, logical advance, constructor, ForcedRestore or Play here.
     * Only authenticated Global children are covered by this source audit. */
    public static void admitGlobalChildrenForRender(UnitEntity actor,UnitDefinition definition,BakedArenaModel model,
            dev.capsulearena.client.render.SourceModelAppearanceBank.Entry owner,
            dev.capsulearena.vfx.SourceWeaponVisibility.Mask visibility,boolean modelQueueEntered,int activeWeaponSlot){
        var info=bindingCache.get(actor.getId());
        if(dev.capsulearena.client.renderer.UnitMeshRenderer.worldModelFrameSerial()<0)return;
        if(owner==null||owner.asset()!=model||info==null||info.model()!=model||info.modelOwner()!=owner
                ||info.binding().getModel()!=model||activeObsModelAssets.get(actor.getId())!=model)return;
        var manager=ArenaEffectManager.getInstance();
        for(var entry:activeObsEffects.getOrDefault(actor.getId(),List.of())){
            if(!entry.globalScope())continue;
            var effect=manager.getEffect(entry.effectId());if(effect==null||effect.entityId!=actor.getId()||!effect.requiresSourceParentPush())continue;
            boolean visible=model.hasSourceNodeExact(entry.boneName())&&model.isEffectAttachmentVisible(entry.boneName(),visibility);
            effect.setRenderEnabled(visible);
            effect.admitSourceParentPush(owner,modelQueueEntered&&visible&&effect.isSourceAttachedToModel(model)
                    &&entry.boneName().equals(effect.getBoneName()));
            if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaGlobalLightClientTest.observeAdmission(
                    actor.getId(),entry.effectId(),entry.boneName(),visible,effect.isRenderEnabled(),
                    definition!=null&&definition.isSourceWeaponAttachmentActive(entry.boneName(),activeWeaponSlot));
        }
    }
    /** Literal current scene node, including the cinematic model root. A miss
     * remains null; never borrow a similarly named bone or physical anchor. */
    /** The live binding's exact source node matrix (a copy), or null without an exact node. */
    public static float[] exactSourceNodeMatrix(UnitEntity entity,String name){
        var info=bindingCache.get(entity.getId());if(info==null||info.binding()==null||!info.model().hasSourceNodeExact(name))return null;
        var node=info.binding().getSourceNodeWorldTMExact(name);return node==null?null:node.clone();
    }
    /** Identity hash of the entity's current live binding (0 if none), for test diagnostics. */
    public static int liveBindingIdentityHash(UnitEntity entity){
        var info=bindingCache.get(entity.getId());return info==null||info.binding()==null?0:System.identityHashCode(info.binding());
    }
    public static Vec3 exactSourceNodeWorldPosition(UnitEntity entity,String name){
        var info=bindingCache.get(entity.getId());if(info==null||info.binding()==null||!info.model().hasSourceNodeExact(name))return null;
        var node=info.binding().getSourceNodeWorldTMExact(name);if(node==null)return null;
        var root=info.binding().getCinematicRenderRoot();
        if(root==null)root=dev.capsulearena.client.render.SourceCinematicParentMatrix.meshRoot(info.scale(),entity.getYRot(),info.floorMinY(),entity.getX(),entity.getY(),entity.getZ());
        var world=dev.capsulearena.client.render.SourceCinematicParentMatrix.meshNode(root,node);return new Vec3(world[12],world[13],world[14]);
    }

    public record SourceNodePosition(Vec3 point,String resolution,
            dev.capsulearena.format.SourceModelCommonBounds.Bounds commonBounds,float unitScale,Vec3 sceneOrigin,float speedMultiplier) {}
    /**670420 word anchor: source scene origin + common MAXY*C88*1.1.
     * Not6703D0's half height, collision centre or an animated T_node. */
    public static Vec3 sourceHitWordWorldPosition(UnitEntity entity){
        var info=bindingCache.get(entity.getId());var unit=entity.getUnitDefinition();
        if(info==null||unit==null)return null;
        float scale=dev.capsulearena.combat.SourceCombatOriginRuntime.effectiveSourceUnitScaleRaw(unit.getSourceMovementProfile().unitScaleRaw25B(),entity.getSourceSpeedMultiplier());
        return entity.position().add(0,dev.capsulearena.format.SourceModelCommonBounds.wordOffsetY(info.model().getSourceCommonBounds(),scale)/40,0);
    }

    /**699810 exact lookup/null/miss ->6703D0. A failed exact lookup must not
     * borrow an OBS spelling, a head node, mesh floor or collision height. */
    public static SourceNodePosition sourceNodeWorldPositionOrBounds(UnitEntity entity,String name) {
        var exact=exactSourceNodeWorldPosition(entity,name);
        if(exact!=null)return new SourceNodePosition(exact,"literal-exact-node",null,0,entity.position(),entity.getSourceSpeedMultiplier());
        var info=bindingCache.get(entity.getId());var unit=entity.getUnitDefinition();
        if(info==null||unit==null)return null;
        var common=info.model().getSourceCommonBounds();float scale=dev.capsulearena.combat.SourceCombatOriginRuntime.effectiveSourceUnitScaleRaw(
                unit.getSourceMovementProfile().unitScaleRaw25B(),entity.getSourceSpeedMultiplier());
        var point=dev.capsulearena.format.SourceModelCommonBounds.fallbackPoint(common,
                new float[]{(float)(-entity.getX()*40),(float)(entity.getY()*40),(float)(entity.getZ()*40)},scale);
        return new SourceNodePosition(new Vec3(-point[0]/40.0,point[1]/40.0,point[2]/40.0),
                "literal-6703D0-model-common-maxY",common,scale,entity.position(),entity.getSourceSpeedMultiplier());
    }

    /**
     * Update active OBS effects from the current render-frame binding.
     */
    public static void updateEffectPositionsFromRender(UnitEntity entity,
                                                       UnitDefinition definition,
                                                       BakedArenaModel model,
                                                       int activeWeaponSlot,
                                                       Vec3 entityPos,
                                                       float entityYaw, int currentAmmo,
                                                       dev.capsulearena.vfx.SourceWeaponVisibility.Mask visibility) {
        int entityId = entity.getId();
        ArenaEffectManager mgr = ArenaEffectManager.getInstance();
        BindingInfo info = bindingCache.get(entityId);
        List<ObsEffectEntry> obsEntries = activeObsEffects.get(entityId);
        for (ObsEffectEntry entry : obsEntries != null ? obsEntries : List.<ObsEffectEntry>of()) {
            ArenaEffect effect = mgr.getEffect(entry.effectId());
            if (effect == null) {
                continue;
            }
            if (effect.isSourceModelResourceOwned() && !effect.isBoneAttached()) continue;
            // Global_Script CEffect resources are independent of CUnit's
            // CSwordLight Play/Stop calls. They remain simulated and are
            // submitted only through their literal recursive model-node
            // visibility below; action changes never invent a playback gate.
            boolean exactNode = model != null
                    && model.hasSourceNodeExact(entry.boneName());
            // +902 is an attack-origin query bank, not a second render mask.
            // C146E0 -> BEA3E0 consumes the actual node/child hide state after
            // group, OBS and SCP writes; no selected-hardpoint membership test.
            effect.setRenderEnabled(exactNode
                    && model.isEffectAttachmentVisible(entry.boneName(), visibility));
            if (info != null && exactNode) {
                mgr.attachEffect(entry.effectId(), info.binding(), entry.boneName(),
                        info.scale(), info.floorMinY(), entityPos, entityYaw);
                mgr.updateBoneTransform(entry.effectId(), entityPos, entityYaw);
            } else {
                effect.setPosition(entityPos);
            }
        }
        // Resource-not-ready never clears a native object or invents Stop.
        dev.capsulearena.vfx.ArenaSwordLightRuntime.update(
                entity, definition, model, info == null ? null : info.binding(), info == null ? 1 : info.scale(),
                info == null ? 0 : info.floorMinY(), entityPos, entityYaw, visibility);
    }

    /**
     * Reproduce the separately owned CUnit::DiveControl effect. The source
     * creates the dive effect (engine resource effect {@code dive}) on the physical-V press edge, writes an exact
     * 0.2/0.2/0.2 local scale, attaches to the literal CModel node "NULL",
     * and destroys it immediately on release or incompatible state.
     */
    public static void updateDiveEffectFromRender(UnitEntity entity, boolean enabled,
                                                  Vec3 entityPos, float entityYaw) {
        if (entity == null || !entity.level().isClientSide) return;
        int entityId = entity.getId();
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        Integer effectId = diveEffects.get(entityId);
        ArenaEffect effect = effectId == null ? null : manager.getEffect(effectId);
        if (effectId != null && effect == null) {
            diveEffects.remove(entityId);
            effectId = null;
        }
        boolean contact = entity.onGround()
                || entity.getSourceEnvironment().surfaceContact()
                || dev.capsulearena.movement.SourceObjectContact.at(entity.level(), entity.getBoundingBox());
        boolean admissible = enabled && !contact
                && entity.isSourceDiveEligible()
                && entity.isSourceDiveAllowedByState()
                && !entity.isSourceRushDiveOverrideActive()
                && entity.getTransformAnimationAction().isBlank();
        if (!admissible) {
            if (effectId != null) {
                manager.destroyEffect(effectId);
                diveEffects.remove(entityId);
            }
            return;
        }

        BindingInfo info = bindingCache.get(entityId);
        String diveNode = info == null ? null : resolveRootNodeOrFallback(info.model(), SOURCE_DIVE_EFFECT_NODE);
        boolean exactNodeResolved = diveNode != null;
        if (effectId == null) {
            ArenaEffectDef definition = manager.getOrLoadEffectDef(dev.capsulearena.content.SourceEngineResources.get().effect("dive"));
            if (definition == null) return;
            effectId = manager.createEffect(definition, entityId, entityPos);
            effect = manager.getEffect(effectId);
            diveEffects.put(entityId, effectId);
            bindModelOpacity(effect, entityId);
            if (effect != null) {
                effect.setSourceAttachmentTransform(
                        Vec3.ZERO, SOURCE_DIVE_EFFECT_ROTATION, SOURCE_DIVE_EFFECT_SCALE);
            }
        }
        if (effect == null) return;
        effect.setRenderEnabled(exactNodeResolved);
        if (exactNodeResolved) {
            manager.attachEffect(effectId, info.binding(), diveNode,
                    info.scale(), info.floorMinY(), entityPos, entityYaw);
            manager.updateBoneTransform(effectId, entityPos, entityYaw);
        }
    }

    public static boolean hasActiveDiveEffect(int entityId) {
        Integer effectId = diveEffects.get(entityId);
        return effectId != null && ArenaEffectManager.getInstance().getEffect(effectId) != null;
    }

    /**
     * The stopped-terrain effect (0x0068C100). The original creates it with the unit
     * (0x0067FEC5), kept by its model (+0x109 = 1) at the table's local scale. Each restart in
     * the server's code resets it (0xBFD5C0) and attaches it to the current model's root node
     * "NULL" (0xBEFAB0); taking it off detaches it (0xBECF60). It stays with the model it was
     * attached to, so a transform that does not restart it leaves the new model without it.
     */
    public static void updateStopEffectFromRender(UnitEntity entity, Vec3 entityPos, float entityYaw) {
        if (entity == null || !entity.level().isClientSide) return;
        int entityId = entity.getId();
        int code = entity.getSourceStopEffect();
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        StopEffect current = stopEffects.get(entityId);
        if (current != null && manager.getEffect(current.handle()) == null) {
            stopEffects.remove(entityId);
            current = null;
        }
        if (current == null) {
            if ((code & 1) == 0) return;
            var terrain = dev.capsulearena.movement.SourceUnitEnvironment.get().terrain();
            ArenaEffectDef definition = manager.getOrLoadEffectDef(terrain.stopEffect());
            if (definition == null) return;
            int handle = manager.createEffect(definition, entityId, entityPos);
            ArenaEffect effect = manager.getEffect(handle);
            effect.setSourceModelResourceOwned(true);
            effect.setSourceModelParked(true);
            double scale = terrain.stopEffectScale();
            effect.setSourceAttachmentTransform(Vec3.ZERO, Vec3.ZERO, new Vec3(scale, scale, scale));
            current = new StopEffect(handle, 0, "");
        }
        if (code != current.code()) {
            boolean restart = (code & 1) != 0 && (code >>> 1) != (current.code() >>> 1);
            if (restart) manager.getEffect(current.handle()).resetSourceController();
            current = new StopEffect(current.handle(), code, restart ? entity.getUnitId() : current.form());
            stopEffects.put(entityId, current);
        }
        boolean held = (code & 1) != 0 && current.form().equals(entity.getUnitId());
        showModelKeptEffect(manager, current.handle(), STOP_EFFECT_NODE, held ? bindingCache.get(entityId) : null,
                entityId, entityPos, entityYaw);
    }

    /** Test observation: the stopped-terrain effect's handle and whether it is attached now. */
    public record StopEffectSnapshot(boolean present, boolean attached, String node, Vec3 localScale, long resets) { }

    public static StopEffectSnapshot stopEffectSnapshot(int entityId) {
        StopEffect current = stopEffects.get(entityId);
        ArenaEffect effect = current == null ? null : ArenaEffectManager.getInstance().getEffect(current.handle());
        if (effect == null) return new StopEffectSnapshot(false, false, "", Vec3.ZERO, 0);
        return new StopEffectSnapshot(true, !effect.isSourceModelParked(), String.valueOf(effect.getBoneName()),
                effect.getSourceAttachmentScale(), effect.getSourceExplicitResetCount());
    }

    public static int activeDiveEffectCount(int entityId) {
        Integer effectId = diveEffects.get(entityId);
        return effectId != null
                && ArenaEffectManager.getInstance().getEffect(effectId) != null ? 1 : 0;
    }

    public static String diveEffectBoneName(int entityId) {
        Integer effectId = diveEffects.get(entityId);
        ArenaEffect effect = effectId == null ? null
                : ArenaEffectManager.getInstance().getEffect(effectId);
        return effect == null ? "" : String.valueOf(effect.getBoneName());
    }

    public static Vec3 diveEffectSourceScale(int entityId) {
        Integer effectId = diveEffects.get(entityId);
        ArenaEffect effect = effectId == null ? null
                : ArenaEffectManager.getInstance().getEffect(effectId);
        return effect == null ? Vec3.ZERO : effect.getSourceAttachmentScale();
    }

    /**
     * Reproduce the auxiliary scene objects selected by CUnitMoveFSM::BoostInit.
     * They are attached only during source BOOST_START/BOOST_DASH and destroyed
     * before BOOST_END, matching BoostCleanup's detach boundary.
     */
    public static void updateTerrainBoostEffectsFromRender(
            UnitEntity entity, Vec3 entityPos, float entityYaw) {
        if (entity == null || !entity.level().isClientSide) return;
        int entityId = entity.getId();
        MovementState state = entity.getVisualMovementFsmState();
        boolean active = state == MovementState.BOOST_START
                || state == MovementState.BOOST_DASH;
        int terrainFlags = entity.sourceTerrainFlags();
        int direction = entity.getVisualBoostDirection();
        List<SourceTerrainBoostVfxRuntime.Profile> profiles = active
                ? SourceTerrainBoostVfxRuntime.select(
                        terrainFlags, direction,
                        SourceTerrainBoostVfxRuntime.MINECRAFT_SOURCE_EFFECT_LEVEL)
                : List.of();
        if (profiles.isEmpty()) {
            destroyTerrainBoostEffects(entityId);
            return;
        }

        TerrainBoostSignature requested = new TerrainBoostSignature(
                terrainFlags & SourceTerrainBoostVfxRuntime.SPECIAL_TERRAIN_MASK,
                direction, profiles.stream().map(
                SourceTerrainBoostVfxRuntime.Profile::effectPath).toList());
        if (!requested.equals(terrainBoostSignatures.get(entityId))) {
            destroyTerrainBoostEffects(entityId);
            List<TerrainBoostEffectEntry> created = new ArrayList<>(profiles.size());
            ArenaEffectManager manager = ArenaEffectManager.getInstance();
            for (SourceTerrainBoostVfxRuntime.Profile profile : profiles) {
                ArenaEffectDef definition = manager.getOrLoadEffectDef(profile.effectPath());
                if (definition == null) continue;
                int effectId = manager.createEffect(definition, entityId, entityPos);
                ArenaEffect effect = manager.getEffect(effectId);
                if (effect == null) continue;
                bindModelOpacity(effect, entityId);
                effect.setSourceAttachmentTransform(
                        new Vec3(profile.localXRaw(), profile.localYRaw(), profile.localZRaw()),
                        Vec3.ZERO,
                        new Vec3(profile.uniformScale(), profile.uniformScale(),
                                profile.uniformScale()));
                created.add(new TerrainBoostEffectEntry(effectId, profile));
            }
            if (!created.isEmpty()) {
                terrainBoostEffects.put(entityId, List.copyOf(created));
                terrainBoostSignatures.put(entityId, requested);
            }
        }

        BindingInfo info = bindingCache.get(entityId);
        String rootNode = info == null ? null : resolveRootNodeOrFallback(info.model(), SourceTerrainBoostVfxRuntime.ROOT_NODE);
        boolean exactRoot = rootNode != null;
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        for (TerrainBoostEffectEntry entry : terrainBoostEffects.getOrDefault(
                entityId, List.of())) {
            ArenaEffect effect = manager.getEffect(entry.effectId());
            if (effect == null) continue;
            effect.setRenderEnabled(exactRoot);
            if (exactRoot) {
                String attachNode = SourceTerrainBoostVfxRuntime.ROOT_NODE.equals(entry.profile().nodeName())
                        ? rootNode : entry.profile().nodeName();
                manager.attachEffect(entry.effectId(), info.binding(),
                        attachNode, info.scale(), info.floorMinY(),
                        entityPos, entityYaw);
                manager.updateBoneTransform(entry.effectId(), entityPos, entityYaw);
            }
        }
    }

    private static void destroyTerrainBoostEffects(int entityId) {
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        for (TerrainBoostEffectEntry entry : terrainBoostEffects.getOrDefault(
                entityId, List.of())) {
            manager.destroyEffect(entry.effectId());
        }
        terrainBoostEffects.remove(entityId);
        terrainBoostSignatures.remove(entityId);
    }

    public static int activeTerrainBoostEffectCount(int entityId) {
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        return (int) terrainBoostEffects.getOrDefault(entityId, List.of()).stream()
                .filter(entry -> manager.getEffect(entry.effectId()) != null).count();
    }

    public static List<String> activeTerrainBoostEffectPaths(int entityId) {
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        return terrainBoostEffects.getOrDefault(entityId, List.of()).stream()
                .filter(entry -> manager.getEffect(entry.effectId()) != null)
                .map(entry -> entry.profile().effectPath()).toList();
    }

    /** Spawn the item record's literal applied ZFX once its source release tick arrives. */
    public static void updateCombatItemEffectFromRender(UnitEntity owner) {
        if (owner == null || !owner.level().isClientSide) return;
        int sequence = owner.getSourceCombatItemUseSequence();
        String path = owner.getLastSourceCombatItemEffectPath();
        if (sequence <= 0 || path == null || path.isBlank()
                || combatItemEffectSequences.getOrDefault(owner.getId(), 0) >= sequence) return;
        net.minecraft.world.entity.Entity target = owner.level().getEntity(
                owner.getLastSourceCombatItemTargetId());
        Vec3 position = target != null ? target.position() : owner.position();
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        ArenaEffectDef definition = manager.getOrLoadEffectDef(path);
        if (definition == null) return;
        manager.createEffect(definition, target != null ? target.getId() : owner.getId(), position);
        combatItemEffectSequences.put(owner.getId(), sequence);
        combatItemEffectPaths.put(owner.getId(), path);
        combatItemEffectSpawnCount++;
    }

    public static long combatItemEffectSpawnCount() { return combatItemEffectSpawnCount; }
    public static String lastCombatItemEffectPath(int ownerId) {
        return combatItemEffectPaths.getOrDefault(ownerId, "");
    }

    /** Called when an entity is removed to prevent leaked effect instances. */
    public static void clearCache(int entityId) {
        preparedLogicalSnapshots.remove(entityId);
        var flashed=skillFlashes.remove(entityId);if(flashed!=null){for(var e:flashed){skillFlashSequences.remove(e.event().actorUuid());ArenaEffectManager.getInstance().destroyEffect(e.id());}}
        pendingSkillFlashes.remove(entityId);
        pendingContactStatusEffects.remove(entityId);
        contactStatusEffects.remove(entityId); // The effect manager retires the entity's handles.
        skillAttachments.remove(entityId); // Entity-removal manager cleanup owns all skill objects, including detached ones.
        var charge = chargeAttachments.remove(entityId);
        if (charge != null) charge.effects().forEach(ArenaEffectManager.getInstance()::destroyEffect);
        var chargeReached = chargeReachedEffects.remove(entityId);
        if (chargeReached != null)
            chargeReached.forEach(entry -> ArenaEffectManager.getInstance().destroyEffect(entry.effect()));
        pendingChargeReached.remove(entityId);
        trackedObsEffects.remove(entityId);
        var loaded = loadedEffectTables.remove(entityId);
        if (loaded != null) loaded.values().forEach(table -> table.effects().values().forEach(ArenaEffectManager.getInstance()::destroyEffect));
        var parked = parkedObsModels.remove(entityId);
        if (parked != null) parked.values().forEach(MechVfx::destroySavedModelEffects);
        activeObsModelOwners.remove(entityId); activeObsModelAssets.remove(entityId);
        weaponEffectResets.remove(entityId);
        Integer diveEffect = diveEffects.remove(entityId);
        if (diveEffect != null) {
            ArenaEffectManager.getInstance().destroyEffect(diveEffect);
        }
        StopEffect stopEffect = stopEffects.remove(entityId);
        if (stopEffect != null) ArenaEffectManager.getInstance().destroyEffect(stopEffect.handle());
        destroyTerrainBoostEffects(entityId);
        boosterCache.remove(entityId);
        combatItemEffectSequences.remove(entityId);
        combatItemEffectPaths.remove(entityId);
        weaponCache.remove(entityId);
        weaponMemberCache.remove(entityId);
        bindingCache.remove(entityId);
        opacityRoots.remove(entityId);
        dev.capsulearena.vfx.ArenaSwordLightRuntime.clear(entityId);
        globalObsEffectTransforms.remove(entityId);
        actionObsEffectTransforms.remove(entityId);
        stopObsEffects(entityId);
        stopDetachedObsEffects(entityId);
    }

    /** Read-only retirement observation; never recreates or clears a model resource. */
    public static int preparedResourceTableCount(int entityId) {
        var tables = loadedEffectTables.get(entityId);
        return tables == null ? 0 : tables.size();
    }

    /** Test-session boundary: clear entity-owned mutable bindings, not immutable assets. */
    public static void clearAllTestCaches() {
        preparedLogicalSnapshots.clear();
        if (!Boolean.getBoolean("capsulearena.tests.enabled")) {
            throw new IllegalStateException("test-only MechVfx reset is disabled");
        }
        for (int effectId : List.copyOf(diveEffects.values())) {
            ArenaEffectManager.getInstance().destroyEffect(effectId);
        }
        diveEffects.clear();
        for (StopEffect stopEffect : List.copyOf(stopEffects.values()))
            ArenaEffectManager.getInstance().destroyEffect(stopEffect.handle());
        stopEffects.clear();
        for (int entityId : List.copyOf(terrainBoostEffects.keySet())) {
            destroyTerrainBoostEffects(entityId);
        }
        terrainBoostEffects.clear();
        terrainBoostSignatures.clear();
        combatItemEffectSequences.clear();
        combatItemEffectPaths.clear();
        combatItemEffectSpawnCount = 0;
        boosterCache.clear();
        weaponCache.clear();
        weaponMemberCache.clear();
        bindingCache.clear();
        opacityRoots.clear();
        activeObsEffects.clear();
        trackedObsEffects.clear();
        weaponEffectResets.clear();
        detachedObsEffects.clear();
        globalObsEffectTransforms.clear();
        actionObsEffectTransforms.clear();
        parkedObsModels.clear(); activeObsModelOwners.clear(); activeObsModelAssets.clear();
        loadedEffectTables.clear();
        skillAttachments.clear();
        skillFlashSequences.clear();pendingSkillFlashes.clear();skillFlashes.clear();
        pendingContactStatusEffects.clear();
        contactStatusEffects.clear();
        chargeAttachments.clear();chargeReachedEffects.clear();pendingChargeReached.clear();chargeCueSequences.clear();
        predictedChargeCues.clear();
        serverPlayedChargeCues.clear();
        animationScopeStopCount = 0;
        exactNodeAttachSuccessCount = 0;
        exactNodeAttachFailureCount = 0;
    }

    /** Apply source recursive HIDE/SHOW state to model meshes and attached ZFX. */
    public static void setObsNodeVisible(int entityId, String nodeName, boolean visible) {
        BindingInfo info = bindingCache.get(entityId);
        if (info == null || info.model() == null || info.visibility() == null) return;
        // Keep literal SetNodeHide grammar (including lists, '$' and '~').
        // This is an ordered write, not a permanent extra ancestor veto.
        info.visibility().writeObs(nodeName, visible);
    }

    /** Before this frame's OBS attach events, reset existing direct type-5 children. */
    public static void consumeWeaponSelectionEffects(UnitEntity entity) {
        consumeWeaponSelectionEffects(entity, 0, false);
    }

    /**
     * {@code absorbedChanges} replicated changes this client had already made through its
     * cinematic role reset nothing here; {@code roleChangeAccepted} is this client's own accepted
     * change from such a call, which resets now.
     */
    public static void consumeWeaponSelectionEffects(UnitEntity entity, int absorbedChanges,
                                                     boolean roleChangeAccepted) {
        int entityId = entity.getId();
        Runnable reset = () -> {
            var manager = ArenaEffectManager.getInstance();
            for (var entry : activeObsEffects.getOrDefault(entityId, List.of())) {
                if (!dev.capsulearena.vfx.SourceWeaponEffectReset.matches(entry.boneName())) continue;
                var effect = manager.getEffect(entry.effectId());
                if (effect != null) effect.resetSourceController();
            }
        };
        var cursor = weaponEffectResets.computeIfAbsent(entityId,
                ignored -> new dev.capsulearena.vfx.SourceWeaponEffectReset());
        cursor.absorb(absorbedChanges);
        cursor.consume(entity.getSourceWeaponSelectionSequence(), reset);
        if (roleChangeAccepted) reset.run();
    }

    /** A model switch releases OBS resource objects, not another visibility layer. */
    public static void resetObsModelResources(int entityId) {
        trackedObsEffects.remove(entityId);
        weaponEffectResets.remove(entityId);
        globalObsEffectTransforms.remove(entityId);
        actionObsEffectTransforms.remove(entityId);
        stopObsEffects(entityId);
        // Detached effects still occupy the CModel resource table even though
        // they are absent from its child list. A model/form replacement releases
        // that table as one ownership boundary.
        stopDetachedObsEffects(entityId);
    }

    /**
     * Attach an OBS/ZFX effect to a model bone using the latest renderer binding.
     *
     * @return created effect ID, or -1 if creation failed
     */
    public static int attachObsEffect(UnitEntity entity, ArenaEffectDef def,
                                      String effectPath, String boneName, boolean forced) {
        return attachObsEffect(entity, def, effectPath, boneName, forced, false, -1);
    }

    public static int attachObsEffect(UnitEntity entity, ArenaEffectDef def,
                                      String effectPath, String boneName, boolean forced,
                                      boolean globalScope) {
        return attachObsEffect(
                entity, def, effectPath, boneName, forced, globalScope, -1);
    }

    public static int attachObsEffect(UnitEntity entity, ArenaEffectDef def,
                                      String effectPath, String boneName, boolean forced,
                                      boolean globalScope, int resourceIndex) {
        return attachObsEffect(entity, def, effectPath, boneName, forced, globalScope, resourceIndex, -1);
    }
    public static int attachPreparedObsEffect(UnitEntity entity, ArenaEffectDef def, String effectPath, String boneName,
            boolean forced, boolean globalScope, int localIndex, String owner, int commonIndex,
            dev.capsulearena.animation.obs.ObsDataStore store) {
        var table = loadedEffectTables.getOrDefault(entity.getId(), Map.of()).get(owner);
        return attachObsEffect(entity, def, effectPath, boneName, forced, globalScope, localIndex,
                table != null && table.asset().getObsDataStore() == store
                        ? preparedEffect(entity.getId(), owner, commonIndex) : -1);
    }
    private static int attachObsEffect(UnitEntity entity, ArenaEffectDef def, String effectPath, String boneName,
            boolean forced, boolean globalScope, int resourceIndex, int preloaded) {
        if (entity == null || def == null || !entity.level().isClientSide) {
            return -1;
        }

        int entityId = entity.getId();
        String cleanPath = effectPath == null ? "" : effectPath;
        String cleanBone = boneName == null ? "" : boneName;

        Vec3 entityPos = entity.position();
        float entityYaw = entity.getYRot();
        ArenaEffectManager mgr = ArenaEffectManager.getInstance();
        BindingInfo info = bindingCache.get(entityId);
        boolean exactNodeResolved = info != null && info.model() != null
                && info.model().hasSourceNodeExact(cleanBone);
        if (exactNodeResolved) exactNodeAttachSuccessCount++;
        else exactNodeAttachFailureCount++;
        ObsEffectEntry requestedEntry = new ObsEffectEntry(
                -1, cleanPath, cleanBone, resourceIndex, globalScope);

        int existingEffectId = preloaded >= 0 ? preloaded : findMatchingObsEffect(entityId, cleanPath, cleanBone,resourceIndex,globalScope);
        if(existingEffectId<0)existingEffectId=takeDetachedObsEffect(entityId,cleanPath,resourceIndex,globalScope);
        if (existingEffectId >= 0) {
            ArenaEffect existing=mgr.getEffect(existingEffectId);
            if (preloaded >= 0) {
                // One source resource object has one current attachment. It
                // must not remain duplicated under an earlier action/bone.
                var active = activeObsEffects.get(entityId);
                if (active != null) active.removeIf(entry -> entry.effectId() == preloaded);
                var detached = detachedObsEffects.get(entityId);
                if (detached != null) detached.removeIf(entry -> entry.effectId() == preloaded);
                // The native resource object has only one current parent.
                // A carrier action can attach its prepared resource while the
                // other visual model is active. Reattaching after the swap
                // must remove that id from the parked model's stale child /
                // tracking lists, not leave one live object in two banks.
                removeParkedAttachmentAliases(entityId,preloaded);
                if (existing != null) existing.setSourceModelParked(false);
            }
            bindModelOpacity(existing, entityId);
            forcedRestoreForAttach(existing,def,forced);
            if (globalScope) {
                promoteMatchingEffectToGlobal(entityId, existingEffectId);
                if (existing != null) {existing.setSourceControllerPersistent(true);
                    existing.requireSourceParentPush(info==null?null:info.modelOwner());}
            }
            // A source object retains its local TM across action changes. Only
            // setters crossed in this action may replace it on reattachment.
            if (preloaded < 0 || hasObsEffectTransform(entityId, resourceIndex, globalScope))
                applyObsEffectTransform(entityId, existingEffectId, resourceIndex, globalScope);
            ObsEffectEntry entry = new ObsEffectEntry(existingEffectId,
                    requestedEntry.effectPath(), requestedEntry.boneName(),
                    requestedEntry.resourceIndex(), requestedEntry.globalScope());
            if (exactNodeResolved) {
                refreshObsEffectAttachment(mgr, existingEffectId, entityId,
                        cleanBone, entityPos, entityYaw);
                upsertActiveObsEffect(entityId, entry);
            } else {
                retainDetachedObsEffect(entityId, entry);
            }
            LOGGER.debug("[MechVfx] OBS ATTACH REUSE: entity={} effectId={} path='{}' bone='{}' exactNode={} forced={} global={}",
                    entityId, existingEffectId, cleanPath, cleanBone,
                    exactNodeResolved, forced, globalScope);
            return existingEffectId;
        }

        destroyMatchingObsEffects(entityId, cleanPath, cleanBone);

        int effectId = mgr.createEffect(def, entityId, initialObsPosition(entity));
        ArenaEffect created = mgr.getEffect(effectId);
        bindModelOpacity(created, entityId);
        forcedRestoreForAttach(created,def,forced);
        if (created != null) created.setSourceControllerPersistent(globalScope);
        if(created!=null&&globalScope)created.requireSourceParentPush(info==null?null:info.modelOwner());
        applyObsEffectTransform(entityId, effectId, resourceIndex, globalScope);

        if (exactNodeResolved) {
            mgr.attachEffect(effectId, info.binding(), cleanBone,
                    info.scale(), info.floorMinY(), entityPos, entityYaw);
            mgr.updateBoneTransform(effectId, entityPos, entityYaw);
            upsertActiveObsEffect(entityId, new ObsEffectEntry(
                    effectId, cleanPath, cleanBone, resourceIndex, globalScope));
        } else {
            retainDetachedObsEffect(entityId, new ObsEffectEntry(
                    effectId, cleanPath, cleanBone, resourceIndex, globalScope));
        }

        LOGGER.debug("[MechVfx] OBS ATTACH: entity={} effectId={} path='{}' bone='{}' exactNode={} forced={} global={}",
                entityId, effectId, cleanPath, cleanBone,
                exactNodeResolved, forced, globalScope);
        return effectId;
    }

    private static void removeParkedAttachmentAliases(int entityId,int effectId) {
        var banks=parkedObsModels.get(entityId);if(banks==null)return;
        banks.replaceAll((owner,bank)->{
            var attached=bank.attached()==null?null:new ArrayList<>(bank.attached());
            var detached=bank.detached()==null?null:new ArrayList<>(bank.detached());
            var tracked=bank.tracked()==null?null:new HashSet<>(bank.tracked());
            if(attached!=null)attached.removeIf(e->e.effectId()==effectId);
            if(detached!=null)detached.removeIf(e->e.effectId()==effectId);
            if(tracked!=null)tracked.remove(effectId);
            return new SavedObsModel(bank.asset(),attached,tracked,detached,bank.globalTransforms(),bank.actionTransforms(),bank.weaponReset(),bank.opacity());
        });
    }

    /** CModelObs Update ends outgoing tracking, not the owning resource table. */
    public static int stopAnimationEffects(int entityId) {
        return stopAnimationEffects(entityId, Set.of());
    }
    public static int stopAnimationEffects(int entityId, String owner,
            dev.capsulearena.animation.obs.ObsDataStore store, dev.capsulearena.animation.obs.ObsAnimationData incoming) {
        return stopAnimationEffects(entityId,owner,store,incoming==null?List.of():List.of(incoming));
    }
    public static int stopAnimationEffects(int entityId,String owner,dev.capsulearena.animation.obs.ObsDataStore store,
            List<dev.capsulearena.animation.obs.ObsAnimationData> incomingPrograms){
        Set<Integer> referenced = new HashSet<>();
        var table = loadedEffectTables.getOrDefault(entityId, Map.of()).get(owner);
        if (table != null && table.asset().getObsDataStore() == store)for(var incoming:incomingPrograms)
            for (int local = 0; local < incoming.getResourceTable().size(); local++) {
                var descriptor = store.getSourceResource(incoming, local);
                if (descriptor != null && descriptor.type() == dev.capsulearena.animation.obs.ObsDataStore.RES_TYPE_EFFECT) {
                    int id = preparedEffect(entityId, owner, descriptor.index()); if (id >= 0) referenced.add(id);
                }
            }
        return stopAnimationEffects(entityId, referenced);
    }
    private static int stopAnimationEffects(int entityId, Set<Integer> incoming) {
        var manager = ArenaEffectManager.getInstance();
        Set<Integer> tracked = trackedObsEffects.remove(entityId);
        int stopped = 0;
        // Native skips a resource already detached (+F8=0), and Global has no
        // action tracking row. Neither is forcibly stopped at this boundary.
        for (var entry : List.copyOf(activeObsEffects.getOrDefault(entityId, List.of()))) {
            if (entry.globalScope() || tracked == null || !tracked.contains(entry.effectId())) continue;
            var effect = manager.getEffect(entry.effectId()); if (effect == null) continue;
            if (!effect.isSourceModelResourceOwned()) { effect.stop(); stopped++; continue; } // unattributed legacy adapter
            var exit = dev.capsulearena.vfx.SourceObsEffectExitPolicy.select(false, incoming.contains(entry.effectId()),
                    effect.isBoneAttached(), true, effect.def.detachOption);
            switch (exit) {
                case DETACH -> detachObsEffectId(entityId, entry, effect);
                case FORCED_END -> effect.forcedEndSourceController();
                case SET_FORCED_END -> effect.setForcedEndSourceController();
                case RETAIN -> { trackedObsEffects.computeIfAbsent(entityId,ignored->new HashSet<>()).add(entry.effectId()); }
            }
            if (exit != dev.capsulearena.vfx.SourceObsEffectExitPolicy.Exit.RETAIN) stopped++;
        }
        actionObsEffectTransforms.remove(entityId);
        animationScopeStopCount += stopped;
        return stopped;
    }
    private static void detachObsEffectId(int entityId, ObsEffectEntry entry, ArenaEffect effect) {
        effect.detachFromBone();
        if (effect.isSourceModelResourceOwned()) effect.setSourceModelParked(true);
        var active = activeObsEffects.get(entityId); if (active != null) active.removeIf(e -> e.effectId() == entry.effectId());
        detachedObsEffects.computeIfAbsent(entityId, unused -> new ArrayList<>()).add(entry);
    }

    public static int activeObsEffectCount(int entityId) {
        List<ObsEffectEntry> entries = activeObsEffects.get(entityId);
        return entries != null ? entries.size() : 0;
    }

    /** Renderer-frame audit of the live attachment owner, not a registry-file check. */
    public static boolean bindingMatchesModel(int entityId, BakedArenaModel model) {
        BindingInfo info=bindingCache.get(entityId);
        return info!=null && info.model()==model && info.binding()!=null && info.binding().getModel()==model;
    }

    public record ObsEffectSnapshot(int id,String path,String bone,int resourceIndex,
                                    boolean globalScope,boolean live,boolean renderEnabled) {}
    public static java.util.List<ObsEffectSnapshot> obsEffectSnapshot(int entityId) {
        var manager=ArenaEffectManager.getInstance();
        var entries=activeObsEffects.getOrDefault(entityId,java.util.List.of());
        return entries.stream().map(entry -> {
            var effect=manager.getEffect(entry.effectId());
            return new ObsEffectSnapshot(entry.effectId(),entry.effectPath(),entry.boneName(),
                    entry.resourceIndex(),entry.globalScope(),effect!=null,effect!=null&&effect.isRenderEnabled());
        }).toList();
    }
    public record ObsModelEffectSnapshot(String form, boolean active, int id, String path,
            String bone, boolean globalScope, boolean live, boolean attached,
            boolean parked, boolean renderEnabled, float elapsedSeconds) {}
    public static List<ObsModelEffectSnapshot> obsModelEffectSnapshot(int entityId) {
        var result = new ArrayList<ObsModelEffectSnapshot>();
        appendModelEffectSnapshot(result, activeObsModelOwners.getOrDefault(entityId, ""), true,
                activeObsEffects.get(entityId));
        var banks = parkedObsModels.getOrDefault(entityId, Map.of());
        for (var entry : banks.entrySet()) appendModelEffectSnapshot(result, entry.getKey(), false, entry.getValue().attached());
        return List.copyOf(result);
    }
    private static void appendModelEffectSnapshot(List<ObsModelEffectSnapshot> result, String form,
            boolean active, List<ObsEffectEntry> entries) {
        if (entries == null) return;
        for (var entry : entries) {
            var effect = ArenaEffectManager.getInstance().getEffect(entry.effectId());
            result.add(new ObsModelEffectSnapshot(form, active, entry.effectId(), entry.effectPath(),
                    entry.boneName(), entry.globalScope(), effect != null, effect != null && effect.isBoneAttached(),
                    effect != null && effect.isSourceModelParked(), effect != null && effect.isRenderEnabled(),
                    effect == null ? -1 : effect.getElapsedTime()));
        }
    }

    /** Test observation. A model's resource object exists once per OBS resource index, and two
     * indices may name the same ZFX and node (an action can attach one ZFX to the same node from
     * two indices with mirrored transforms). Those are two effects. A duplicate is one
     * effect listed twice, or listed both active and detached; unattributed legacy effects keep the
     * path+node key. */
    public static boolean hasDuplicateObsEffectKeys(int entityId) {
        List<ObsEffectEntry> entries = activeObsEffects.get(entityId);
        if (entries == null) return false;
        java.util.HashSet<Integer> effectIds = new java.util.HashSet<>();
        java.util.HashSet<String> legacyKeys = new java.util.HashSet<>();
        for (ObsEffectEntry entry : entries) {
            if (!effectIds.add(entry.effectId())) return true;
            var effect = ArenaEffectManager.getInstance().getEffect(entry.effectId());
            if (effect != null && effect.isSourceModelResourceOwned()) continue;
            String key = entry.effectPath().toLowerCase(java.util.Locale.ROOT) + "\u0000"
                    + entry.boneName().toLowerCase(java.util.Locale.ROOT);
            if (!legacyKeys.add(key)) return true;
        }
        for (ObsEffectEntry entry : detachedObsEffects.getOrDefault(entityId, List.of()))
            if (effectIds.contains(entry.effectId())) return true;
        return false;
    }

    public static long animationScopeStopCount() {
        return animationScopeStopCount;
    }

    public static long exactNodeAttachSuccessCount() {
        return exactNodeAttachSuccessCount;
    }

    public static long exactNodeAttachFailureCount() {
        return exactNodeAttachFailureCount;
    }

    public static int detachedObsEffectCount(int entityId) {
        List<ObsEffectEntry> entries = detachedObsEffects.get(entityId);
        return entries != null ? entries.size() : 0;
    }

    private static void promoteMatchingEffectToGlobal(int entityId, int effectId) {
        List<ObsEffectEntry> entries = activeObsEffects.get(entityId);
        if (entries == null) return;
        for (int i = 0; i < entries.size(); i++) {
            ObsEffectEntry entry = entries.get(i);
            if (entry.effectId() == effectId && !entry.globalScope()) {
                entries.set(i, new ObsEffectEntry(entry.effectId(), entry.effectPath(),
                        entry.boneName(), entry.resourceIndex(), true));
                return;
            }
        }
    }

    /** Native descriptor identity and exact requested-node gate, including an inactive form. */
    public static Integer detachPreparedObsEffect(UnitEntity entity, String owner, int commonIndex,
            dev.capsulearena.animation.obs.ObsDataStore store, String requestedNode) {
        if (entity == null || !entity.level().isClientSide) return 0;
        int entityId = entity.getId();
        var table = loadedEffectTables.getOrDefault(entityId, Map.of()).get(owner);
        if (table == null || table.asset().getObsDataStore() != store) return null;
        int selectedId = preparedEffect(entityId, owner, commonIndex);
        var effect = ArenaEffectManager.getInstance().getEffect(selectedId);
        if (effect == null) throw new IllegalStateException("missing constructed OBS detach resource: " + owner + "/" + commonIndex);
        if (!dev.capsulearena.vfx.SourceObsEffectDetachPolicy.mayDetach(effect.isBoneAttached(),
                table.asset().hasSourceNodeExact(requestedNode))) return 0;
        var active = activeObsEffects.get(entityId);
        var selected = active == null ? null : active.stream().filter(entry -> entry.effectId() == selectedId).findFirst().orElse(null);
        if (selected != null) {
            detachObsEffectId(entityId, selected, effect);
            var tracked = trackedObsEffects.get(entityId); if (tracked != null) tracked.remove(selectedId);
            return 1;
        }
        // Source dispatch can still address the independent inactive form.
        // Do not apply its descriptor to the currently displayed model bank.
        var banks = parkedObsModels.getOrDefault(entityId, Map.of());
        for (var bankEntry : banks.entrySet()) {
            var bank = bankEntry.getValue();
            selected = bank.attached() == null ? null : bank.attached().stream()
                    .filter(entry -> entry.effectId() == selectedId).findFirst().orElse(null);
            if (selected == null) continue;
            effect.detachFromBone(); effect.setSourceModelParked(true);
            bank.attached().removeIf(entry -> entry.effectId() == selectedId);
            if (bank.tracked() != null) bank.tracked().remove(selectedId);
            var detached = bank.detached() == null ? new ArrayList<ObsEffectEntry>() : bank.detached();
            detached.removeIf(entry -> entry.effectId() == selectedId); detached.add(selected);
            bankEntry.setValue(new SavedObsModel(bank.asset(), bank.attached(), bank.tracked(), detached,
                    bank.globalTransforms(), bank.actionTransforms(), bank.weaponReset(), bank.opacity()));
            return 1;
        }
        throw new IllegalStateException("attached OBS resource has no owning form-model bank: " + selectedId);
    }

    /** Compatibility helper for explicitly controlled/unconstructed carriers.
     * Production constructed models must use detachPreparedObsEffect instead. */
    public static int detachObsEffect(UnitEntity entity, String effectPath, String boneName) {
        if (entity == null || !entity.level().isClientSide) {
            return 0;
        }
        return stopMatchingObsEffects(entity.getId(),
                effectPath == null ? "" : effectPath,
                boneName == null ? "" : boneName);
    }

    private static int stopMatchingObsEffects(int entityId, String effectPath, String boneName) {
        return removeMatchingObsEffects(entityId, effectPath, boneName, false);
    }

    private static void forcedRestoreForAttach(ArenaEffect effect,ArenaEffectDef def,boolean forced){
        if(!forced||effect==null||def==null)return;
        // CModelObs::ThisEvent type 6 skips restore only for DetachOption 3
        // while CEffect::Update still reports an active resource.
        if(!dev.capsulearena.vfx.SourceEffectLifetime.requiresForcedRestore(
                def.detachOption, effect.isSourceLogicalActive()))return;
        effect.forcedRestoreSourceController();
    }

    private static int findMatchingObsEffect(int entityId, String effectPath, String boneName,int resourceIndex,boolean globalScope) {
        List<ObsEffectEntry> entries = activeObsEffects.get(entityId);
        if (entries == null || entries.isEmpty()) {
            return -1;
        }

        int matchedEffectId = -1;
        ArenaEffectManager mgr = ArenaEffectManager.getInstance();
        Iterator<ObsEffectEntry> it = entries.iterator();
        while (it.hasNext()) {
            ObsEffectEntry entry = it.next();
            if (mgr.getEffect(entry.effectId()) == null) {
                it.remove();
                continue;
            }
            boolean slotMatches=resourceIndex>=0&&entry.resourceIndex()==resourceIndex&&entry.globalScope()==globalScope;
            boolean pathMatches = effectPath.isBlank() || entry.effectPath().equalsIgnoreCase(effectPath);
            boolean boneMatches = boneName.isBlank() || entry.boneName().equalsIgnoreCase(boneName);
            if (matchedEffectId < 0 && (slotMatches||(pathMatches && boneMatches))) {
                matchedEffectId = entry.effectId();
            } else if (slotMatches||(pathMatches && boneMatches)) {
                mgr.destroyEffect(entry.effectId());
                it.remove();
            }
        }
        if (entries.isEmpty()) {
            activeObsEffects.remove(entityId);
        }
        return matchedEffectId;
    }

    private static int takeDetachedObsEffect(int entityId,String effectPath,int resourceIndex,boolean globalScope){
        List<ObsEffectEntry> entries=detachedObsEffects.get(entityId);if(entries==null)return -1;ArenaEffectManager mgr=ArenaEffectManager.getInstance();
        Iterator<ObsEffectEntry> it=entries.iterator();while(it.hasNext()){ObsEffectEntry entry=it.next();
            if(mgr.getEffect(entry.effectId())==null){it.remove();continue;}
            boolean slot=resourceIndex>=0&&entry.resourceIndex()==resourceIndex&&entry.globalScope()==globalScope;
            boolean path=resourceIndex<0&&entry.effectPath().equalsIgnoreCase(effectPath);
            if(slot||path){it.remove();if(entries.isEmpty())detachedObsEffects.remove(entityId);return entry.effectId();}}
        if(entries.isEmpty())detachedObsEffects.remove(entityId);return -1;
    }

    private static void upsertActiveObsEffect(int entityId,ObsEffectEntry replacement){
        List<ObsEffectEntry> entries=activeObsEffects.computeIfAbsent(entityId,ignored->new ArrayList<>());
        entries.removeIf(entry->entry.effectId()==replacement.effectId());entries.add(replacement);
        if (!replacement.globalScope()) trackedObsEffects.computeIfAbsent(entityId, unused -> new HashSet<>()).add(replacement.effectId());
    }

    /** Native AttachSceneObject failure retains the resource but not a model child. */
    private static void retainDetachedObsEffect(int entityId, ObsEffectEntry replacement) {
        List<ObsEffectEntry> active = activeObsEffects.get(entityId);
        if (active != null) {
            active.removeIf(entry -> entry.effectId() == replacement.effectId());
            if (active.isEmpty()) activeObsEffects.remove(entityId);
        }
        ArenaEffect effect = ArenaEffectManager.getInstance().getEffect(replacement.effectId());
        if (effect != null) {
            effect.detachFromBone();
            if (effect.isSourceModelResourceOwned()) effect.setSourceModelParked(true);
            effect.setRenderEnabled(false);
        }
        List<ObsEffectEntry> detached = detachedObsEffects.computeIfAbsent(
                entityId, ignored -> new ArrayList<>());
        detached.removeIf(entry -> entry.effectId() == replacement.effectId());
        detached.add(replacement);
    }

    private static void refreshObsEffectAttachment(ArenaEffectManager mgr, int effectId, int entityId,
                                                   String boneName, Vec3 entityPos, float entityYaw) {
        BindingInfo info = bindingCache.get(entityId);
        if (info != null && info.model() != null
                && info.model().hasSourceNodeExact(boneName)) {
            mgr.attachEffect(effectId, info.binding(), boneName,
                    info.scale(), info.floorMinY(), entityPos, entityYaw);
            mgr.updateBoneTransform(effectId, entityPos, entityYaw);
            return;
        }

        ArenaEffect effect = mgr.getEffect(effectId);
        if (effect != null) {
            effect.setPosition(entityPos);
        }
    }

    private static int destroyMatchingObsEffects(int entityId, String effectPath, String boneName) {
        return removeMatchingObsEffects(entityId, effectPath, boneName, true);
    }

    private static int removeMatchingObsEffects(int entityId, String effectPath, String boneName, boolean destroyNow) {
        List<ObsEffectEntry> entries = activeObsEffects.get(entityId);
        if (entries == null || entries.isEmpty()) {
            return 0;
        }

        int removed = 0;
        ArenaEffectManager mgr = ArenaEffectManager.getInstance();
        Iterator<ObsEffectEntry> it = entries.iterator();
        while (it.hasNext()) {
            ObsEffectEntry entry = it.next();
            boolean pathMatches = effectPath.isBlank() || entry.effectPath().equalsIgnoreCase(effectPath);
            boolean boneMatches = boneName.isBlank() || entry.boneName().equalsIgnoreCase(boneName);
            if (pathMatches && boneMatches) {
                if (destroyNow) {
                    mgr.destroyEffect(entry.effectId());
                } else {
                    ArenaEffect effect=mgr.getEffect(entry.effectId());
                    if(effect!=null){effect.detachFromBone();if(effect.isSourceModelResourceOwned())effect.setSourceModelParked(true);detachedObsEffects.computeIfAbsent(entityId,ignored->new ArrayList<>()).add(entry);}
                }
                it.remove();
                removed++;
            }
        }
        if (entries.isEmpty()) {
            activeObsEffects.remove(entityId);
        }
        return removed;
    }

    private static void stopObsEffects(int entityId) {
        List<ObsEffectEntry> entries = activeObsEffects.remove(entityId);
        if (entries == null) {
            return;
        }
        ArenaEffectManager mgr = ArenaEffectManager.getInstance();
        for (ObsEffectEntry entry : entries) {
            mgr.stopEffect(entry.effectId());
        }
    }

    private static void stopDetachedObsEffects(int entityId){
        List<ObsEffectEntry> entries=detachedObsEffects.remove(entityId);if(entries==null)return;ArenaEffectManager mgr=ArenaEffectManager.getInstance();
        for(ObsEffectEntry entry:entries)mgr.stopEffect(entry.effectId());
    }

    public static void setObsEffectPosition(
            int entityId, int resourceIndex, Vec3 value, boolean globalScope) {
        updateObsEffectTransform(entityId, resourceIndex, globalScope,
                transform(entityId, resourceIndex, globalScope).withPosition(value));
    }

    public static void setObsEffectRotation(
            int entityId, int resourceIndex, Vec3 value, boolean globalScope) {
        updateObsEffectTransform(entityId, resourceIndex, globalScope,
                transform(entityId, resourceIndex, globalScope).withRotation(value));
    }

    public static void setObsEffectScale(
            int entityId, int resourceIndex, Vec3 value, boolean globalScope) {
        updateObsEffectTransform(entityId, resourceIndex, globalScope,
                transform(entityId, resourceIndex, globalScope).withScale(value));
    }

    private static ObsEffectTransform transform(
            int entityId, int resourceIndex, boolean globalScope) {
        if (resourceIndex < 0) return ObsEffectTransform.IDENTITY;
        Map<Integer, Map<Integer, ObsEffectTransform>> scopes = globalScope
                ? globalObsEffectTransforms : actionObsEffectTransforms;
        return scopes.getOrDefault(entityId, Map.of()).getOrDefault(
                resourceIndex, ObsEffectTransform.IDENTITY);
    }
    private static boolean hasObsEffectTransform(int entityId, int resourceIndex, boolean globalScope) {
        return (globalScope ? globalObsEffectTransforms : actionObsEffectTransforms)
                .getOrDefault(entityId, Map.of()).containsKey(resourceIndex);
    }
    /** Resource setters also operate before ATTACH and after a prior action ended. */
    public static void setPreparedObsEffectTransform(int entityId, String owner, int commonIndex,
            dev.capsulearena.animation.obs.ObsDataStore store, dev.capsulearena.animation.obs.AnimEventType type, Vec3 value) {
        var table = loadedEffectTables.getOrDefault(entityId, Map.of()).get(owner);
        if (table == null || table.asset().getObsDataStore() != store) return;
        var effect = ArenaEffectManager.getInstance().getEffect(preparedEffect(entityId, owner, commonIndex));
        if (effect == null) return;
        Vec3 position = effect.getSourceAttachmentPosition(), rotation = effect.getSourceAttachmentRotationDegrees(), scale = effect.getSourceAttachmentScale();
        switch (type) {
            case POSITION -> position = value;
            case ROTATION -> rotation = value;
            case SCALE -> scale = value;
            default -> throw new IllegalArgumentException("not a source effect transform setter");
        }
        effect.setSourceAttachmentTransform(position, rotation, scale);
    }

    private static void updateObsEffectTransform(
            int entityId, int resourceIndex, boolean globalScope,
            ObsEffectTransform transform) {
        if (resourceIndex < 0 || transform == null) return;
        Map<Integer, Map<Integer, ObsEffectTransform>> scopes = globalScope
                ? globalObsEffectTransforms : actionObsEffectTransforms;
        scopes.computeIfAbsent(entityId, ignored -> new HashMap<>())
                .put(resourceIndex, transform);
        List<ObsEffectEntry> entries = activeObsEffects.get(entityId);
        if (entries == null) return;
        for (ObsEffectEntry entry : entries) {
            if (entry.globalScope() == globalScope
                    && entry.resourceIndex() == resourceIndex
                    && (globalScope || trackedObsEffects.getOrDefault(entityId, Set.of()).contains(entry.effectId()))) {
                applyObsEffectTransform(
                        entityId, entry.effectId(), resourceIndex, globalScope);
            }
        }
    }

    private static void applyObsEffectTransform(
            int entityId, int effectId, int resourceIndex, boolean globalScope) {
        ArenaEffect effect = ArenaEffectManager.getInstance().getEffect(effectId);
        if (effect == null) return;
        if (effect.isSourceModelResourceOwned()) return; // exact descriptor setters already retained its native local TM
        ObsEffectTransform transform = transform(
                entityId, resourceIndex, globalScope);
        effect.setSourceAttachmentTransform(
                transform.position(), transform.rotation(), transform.scale());
    }

    private static Vec3 initialObsPosition(UnitEntity entity) {
        return new Vec3(
                entity.getX(),
                entity.getY() + entity.getBbHeight() * 0.5,
                entity.getZ());
    }
}
