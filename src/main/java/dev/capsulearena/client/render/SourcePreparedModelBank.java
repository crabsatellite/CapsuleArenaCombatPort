package dev.capsulearena.client.render;

import java.util.*;
import dev.capsulearena.animation.obs.*;
import dev.capsulearena.client.audio.SourceModelSoundInitialization.PreparedResources;
import dev.capsulearena.client.animation.*;
import dev.capsulearena.client.model.*;
import dev.capsulearena.data.*;
import dev.capsulearena.entity.UnitEntity;

/** Generation-bound ordinary Common ownership. This certificate deliberately
 * excludes transform/foreign/direct producers; it is not native whole-CModel
 * readiness. Qualification uses live parsed resources and complete route union,
 * never unit-name allowlists or packaged filenames as bank identity. */
public final class SourcePreparedModelBank {
    private final PreparedResources resources;
    private final UnitDefinition definition;
    private final SourceModelAppearanceBank.Entry entry;
    private final long models,animations,definitions;
    private final String rejection;
    private SourceWorldLogicalClock.Frame lastPass;
    private boolean faulted;
    private final Set<String> reachableActions=new HashSet<>();
    public SourcePreparedModelBank(PreparedResources resources,UnitDefinition definition,SourceModelAppearanceBank.Entry entry) {
        this.resources=Objects.requireNonNull(resources);this.definition=Objects.requireNonNull(definition);this.entry=Objects.requireNonNull(entry);
        models=ArenaModelManager.cacheGeneration();animations=ArenaAnimationManager.cacheGeneration();definitions=UnitRegistry.contentGeneration();
        if(entry.initialization()!=SourceModelAppearanceBank.Entry.Initialization.LOADING||entry.asset()!=resources.model()
                ||!definition.getUnitId().equals(resources.form())||resources.store()!=resources.model().getObsDataStore())
            throw new IllegalStateException("certificate must be issued inside the exact model load transaction");
        rejection=qualify();
    }
    public PreparedResources resources(){return resources;}
    public String rejection(){return rejection;}
    public boolean eligible(){return rejection.isEmpty();}
    public long passes(){return passes;}
    private long passes;
    private String qualify(){
        if(definition.getTransformation()!=null)return "transform-source-bank";
        for(var unit:UnitRegistry.getAllUnits())if(unit.getTransformation()!=null
                &&(definition.getUnitId().equals(unit.getTransformation().getTargetUnitId())
                    ||definition.getUnitId().equals(unit.getTransformation().getAnimationCarrierUnitId())))return "transform-target-or-carrier-bank";
        for(var profile:dev.capsulearena.combat.SourceTransformActionTimeline.profiles().values())
            if(definition.getUnitId().equals(profile.source())||definition.getUnitId().equals(profile.target())
                    ||definition.getUnitId().equals(profile.carrier()))return "transform-profile-bank";
        var weaponBank=dev.capsulearena.combat.SourceWeaponBank.definition(definition.getUnitId());
        if(weaponBank!=null&&!weaponBank.alternateFormId().isBlank()&&!weaponBank.alternateFormId().equals(definition.getUnitId()))return "paired-controller-bank";
        var declaredAnimations = new HashSet<>(definition.getNamedAnimationIds().values());
        reachableActions.addAll(definition.getNamedAnimationIds().keySet());
        for(var weapon:definition.getCombatWeapons().values())for(var route:weapon.getSourceActionRoutes()){
            if(route.carrierModelId()!=null&&!route.carrierModelId().isBlank()&&!route.carrierModelId().equals(definition.getModelId()))return "foreign-action-carrier";
            if(route.animationId()==null)return "incomplete-action-route";
            declaredAnimations.add(route.animationId());reachableActions.add(route.obsAction()==null||route.obsAction().isBlank()?route.token():route.obsAction());
            if(route.obsAction()!=null){var action=resources.store().getAnimation(route.obsAction());
                if(action!=null&&!sameAnimation(action,route.animationId()))return "route-animation-domain";}
        }
        var item=dev.capsulearena.combat.SourceItemActionTimeline.get(definition);
        if(item!=null&&!item.nullHandle()){reachableActions.add(item.action());declaredAnimations.add(item.animation());}
        var rush=definition.getServerRushProfile();
        if(rush!=null&&rush.clientPresentation()!=null){reachableActions.addAll(rush.clientPresentation().actionNames());declaredAnimations.addAll(rush.clientPresentation().animations().values());}
        var store=resources.store();if(!store.hasCompleteCommonActionTable())return "incomplete-common";
        var names=new HashSet<String>();
        for(var common:store.getCommonActions())if(!common.action().isBlank()&&!common.action().equals("Global_Script")&&!names.add(common.action()))return "duplicate-common-action";
        // Include every literal Common alias in a declared ANI domain, not just
        // one preferred spelling. Unrelated export/preview/child programs are
        // not reachable ordinary CUnit actions and do not veto this bank.
        for(var action:store.getAnimations().values())if(declaredAnimations.stream().anyMatch(id->sameAnimation(action,id)))reachableActions.add(action.getAnimationName());
        for(var action:store.getAnimations().values())if(!action.getAnimationName().equals("Global_Script")&&reachableActions.contains(action.getAnimationName())){
            for(var group:action.getEvents().entrySet())if(group.getKey()>=0)for(var event:group.getValue()){
                String error=validateRow(action,event);if(!error.isEmpty())return error+"@"+action.getAnimationName()+":"+group.getKey()+"/"+event.rawEventType;
            }
        }
        return "";
    }
    public static boolean sameAnimation(ObsAnimationData action,String id){
        String path=action.getAnimationPath().replace('\\','/');path=path.substring(path.lastIndexOf('/')+1);
        return path.equalsIgnoreCase(id.endsWith(".ani")?id:id+".ani");
    }
    /** Validate the actual ordinary handler boundary, including resource kind.
     * Native unsupported model/direct-child branches stay on the whole legacy
     * bank rather than being discovered after a partially executed pass. */
    public String validateRow(ObsAnimationData action,AnimEventDef event){
        int type=event.rawEventType,index=-1,kind=0;
        if(event.resourceIndex < -1)return "invalid-native-self-index";
        if(type==0||type==4||type==5||type==14||type==25||type==26)return "";
        if(type==2||type==3||type==6||type==7){
            if(event.resourceIndex>=0)return "child-attach-not-qualified";
            index=event.effectSlotIndex();kind=ObsDataStore.RES_TYPE_EFFECT;
        }else if(type==11){
            if(event.resourceIndex>=0)return "child-sound-not-qualified";
            index=event.resourceSlotIndex();kind=ObsDataStore.RES_TYPE_SOUND;
        }else if(event.resourceIndex>=0){
            if(type==8||type==9||type==10){index=event.resourceIndex;kind=ObsDataStore.RES_TYPE_EFFECT;}
            else if(type==1||type==17||type==24)return ""; // explicit native child no-op
            else return "other-child-handler-not-qualified";
        }else if(type==15||type==16||type==18||type==27)return authoritativeMotion(action,event)?"":"unowned-source-action-control";
        else if(type==8||type==9||type==10||type==13)
            return "model-root-writer-not-qualified";
        else if(type==22||type==23)return ""; // explicit native self no-op
        else if(type==12)return ""; // rounded source messages are owned by the authoritative raw action clock
        else if(type==19)return "inert-bridge-not-qualified";
        else if(type!=1&&type!=17&&type!=20&&type!=21&&type!=24)return "unknown-self-opcode";
        if(index<0)return kind==0?"":"missing-row-resource";
        var descriptor=resources.store().getSourceResource(action,index);
        if(descriptor==null||descriptor.global()||descriptor.type()!=kind)return "row-descriptor-kind";
        if(kind==ObsDataStore.RES_TYPE_EFFECT&&!resources.effects().containsKey(descriptor.index()))return "missing-prepared-effect";
        if(kind==ObsDataStore.RES_TYPE_SOUND&&resources.sounds().stream().noneMatch(s->s.commonIndex()==descriptor.index()&&!s.global()))return "missing-prepared-sound";
        return "";
    }
    public void requireCurrent(UnitEntity actor,UnitDefinition actual,SourceModelAppearanceBank.Entry actualEntry,BakedArenaModel model){
        if(!eligible()||faulted||actor.getId()!=resources.actorId()||!actor.getUUID().equals(resources.actorUuid())
                ||!actor.getUnitId().equals(resources.form())||actor.getMovementState()==UnitEntity.STATE_TRANSFORM
                ||!actor.getTransformAnimationAction().isBlank()||actor.getActiveSourceFormPresentationSequence()!=0
                ||actual!=definition||actualEntry!=entry||entry.asset()!=model
                ||model!=resources.model()||model.getObsDataStore()!=resources.store()||!entry.initialized()
                ||UnitRegistry.getUnit(resources.form())!=definition||models!=ArenaModelManager.cacheGeneration()
                ||animations!=ArenaAnimationManager.cacheGeneration()||definitions!=UnitRegistry.contentGeneration())
            throw new IllegalStateException("ordinary model certificate is not current: "+resources.form()+" "+rejection);
    }
    public void beginPass(SourceWorldLogicalClock.Frame current){
        if(faulted||current==null||current.status()!=SourceWorldLogicalClock.Status.ADMITTED
                ||lastPass!=null&&(lastPass.scope()!=current.scope()||lastPass.hostFrame()>=current.hostFrame()))
            throw new IllegalStateException("no current chronological admitted model pass");
        lastPass=current;passes++;
    }
    public void fault(){faulted=true;}
    public long modelInstance(){return entry.id();}
    public String modelId(){return definition.getModelId();}
    /** A source root motion is not implemented by an inert renderer bridge.
     * It must already belong to the exact unit's authoritative action control
     * profile, consumed by AttackFSM/SourceOwnerAxisMotionCursor. */
    public boolean authoritativeMotion(ObsAnimationData action,AnimEventDef event){
        if(action.getEvents().values().stream().noneMatch(group->group.contains(event)))return false;
        var common=resources.store().getCommonActions().stream().filter(c->c.action().equals(action.getAnimationName())).findFirst().orElse(null);
        if(common==null)return false;
        for(var weapon:definition.getCombatWeapons().values())for(var profile:weapon.getSourceActionControls().values())
            if(profile.model().equals(definition.getModelId())&&profile.action().equals(action.getAnimationName())&&sameAnimation(action,profile.animation())
                    &&matchesControlProfile(common.selfControls(),profile))return true;
        return false;
    }
    /** Complete positive ordinary control vector, including ORIGINAL serialized
     * ordinals (not query-local row ordinals). Added/reordered same-value rows
     * in a live model cannot borrow a static authoritative profile. */
    public static boolean matchesControlProfile(List<ObsDataStore.RawSelfControl> raw,dev.capsulearena.combat.SourceActionTiming.Profile profile){
        var positive=raw.stream().filter(c->c.frame()>=0).toList();var expected=profile.controls();
        if(positive.size()!=expected.size())return false;
        for(int i=0;i<positive.size();i++){
            var a=positive.get(i);var b=expected.get(i);
            if(a.frame()!=b.frame()||a.ordinal()!=b.ordinal()||a.type()!=b.type()
                    ||Float.floatToRawIntBits(a.value())!=Float.floatToRawIntBits(b.value()))return false;
        }
        return true;
    }
    public boolean includesAction(ObsAnimationData action){return action==null||reachableActions.contains(action.getAnimationName());}
    public void material(dev.capsulearena.animation.obs.AnimEventDef event){
        entry.materials().write((int)event.paramY,(int)event.paramZ,new SourceModelMaterialState.Colour(
                event.extraFloats[1],event.extraFloats[2],event.extraFloats[3],event.extraFloats[0]),event.paramW);
    }
}
