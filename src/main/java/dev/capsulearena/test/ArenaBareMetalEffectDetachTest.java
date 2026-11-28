package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectManager;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/** Controlled real detach/reparent, actual effect/GPU/world frames. Observers
 * never evaluate a pose, install a matrix or alter production return values. */
public final class ArenaBareMetalEffectDetachTest {
    public static final String SCENARIO="runtime_render_effect_detach";
    private static final String NODE="booster_01",PATH="Fxrs\\0089.zfx";
    /** Model 0209 owns 0089.zfx as a prepared resource; this action's local slot 0 names it. The
     * prepared bank admits only the model's own objects as ordinary children. */
    private static final String RESOURCE_ACTION="boost_forward_02";
    private static final int RESOURCE_LOCAL=0;
    private static String preparedOwner;
    private static int preparedCommon=-1;
    private static dev.capsulearena.animation.obs.ObsDataStore preparedStore;
    private static final List<JsonObject> ARTIFACTS=new ArrayList<>(),EVENTS=new ArrayList<>(),FRAMES=new ArrayList<>();
    private static int ticks,phase,generation,ownerId=-1,effectId=-1,phaseFrames,renderFrame;
    private static int preTruthChecks,postTruthChecks,resetCount;
    private static long submitted;
    private static boolean done,submittedThisFrame;
    private static String failure="";
    private static Path output;
    private static Vec3 detachedPosition;
    /** The detached object's clock at the detach: no update may advance it while parked. */
    private static float detachedElapsed;
    /** The live node matrices just before recent effect updates. TruthUpdate takes a new parent
     * sample only on some updates, so the effect's sample may come from an earlier frame. */
    private static final ArrayDeque<float[]> RECENT_LIVE_NODES = new ArrayDeque<>();
    private static final int RECENT_LIVE_NODE_FRAMES = 8;
    /** Controlled attaches restarted because the resource expired before the pre-detach window. */
    private static int attachRestarts;
    private static final int ATTACH_RESTART_LIMIT = 3;
    /** Boosts repeated because the model detached the object again before three drawn frames. */
    private static int reattachRestarts;
    private static final int REATTACH_RESTART_LIMIT = 3;
    /** Per-frame identity of the effect's parent binding and the cached live binding, for the failure report. */
    private static final StringBuilder BINDING_TRACE = new StringBuilder();
    private static final Map<Integer,Character> BINDING_LABELS = new HashMap<>();
    private static Object lastTracedSample;
    /** Client ticks of the W double-tap that starts the forward boost (0 = not started). */
    private static int boostInputTicks;
    /** Ticks a double-tap boost may take before boost_forward_02 reattaches the object. */
    private static final int REATTACH_LIMIT_TICKS = 60;
    private ArenaBareMetalEffectDetachTest(){}
    public static void resetForBatch(){
        ticks=phase=generation=phaseFrames=renderFrame=preTruthChecks=postTruthChecks=resetCount=0;
        ownerId=effectId=-1;submitted=0;done=submittedThisFrame=false;failure="";detachedPosition=null;
        preparedOwner=null;preparedCommon=-1;preparedStore=null;boostInputTicks=0;RECENT_LIVE_NODES.clear();
        BINDING_TRACE.setLength(0);BINDING_LABELS.clear();lastTracedSample=null;attachRestarts=0;reattachRestarts=0;
        ARTIFACTS.clear();EVENTS.clear();FRAMES.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/effect-detach-")+UUID.randomUUID());
    }
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static boolean active(){return SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))&&!done&&effectId>=0;}
    private static UnitEntity owner(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g&&g.getTestFixtureGeneration()==generation?g:null;}
    private static ArenaEffect effect(){return ArenaEffectManager.getInstance().getEffect(effectId);}
    private static int resets(ArenaEffect effect){return effect.getEmitters().stream().mapToInt(dev.capsulearena.vfx.ArenaEmitter::getSourceResetCount).sum();}
    private static void require(boolean value,String text){if(!value)throw new IllegalStateException(text);}
    public static Integer tick(){
        if(done)return failure.isBlank()?0:1;
        try{
            if(++ticks>260)throw new IllegalStateException("detach frame window timeout phase="+phase+" "+effectState());
            if(generation==0){var request=new BareMetalCombatFixturePayload("10001","named_missile_miss");generation=request.generation();PacketDistributor.sendToServer(request);return null;}
            var g=owner();if(g==null)return null;ownerId=g.getId();
            if(effectId<0){
                if(!g.hasAppliedUnitDefinition()||MechVfx.exactSourceNodeWorldPosition(g,NODE)==null)return null;
                verifyActorAttachmentAdmission(g);
                var manager=ArenaEffectManager.getInstance();var def=manager.getOrLoadEffectDef(PATH);
                require(def!=null&&def.trailerFlag39==0&&def.detachOption==3,"literal 0089 source profile changed");
                preparedStore=dev.capsulearena.client.model.ArenaModelManager
                        .getModel(g.getUnitDefinition().getModelLocation()).getObsDataStore();
                var resource=preparedStore.getSourceResource(preparedStore.getAnimation(RESOURCE_ACTION),RESOURCE_LOCAL);
                require(resource!=null&&PATH.equalsIgnoreCase(resource.path()),"model 0209 no longer owns 0089.zfx at "+RESOURCE_ACTION);
                preparedOwner=dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(g.getUnitId());
                preparedCommon=resource.index();
                effectId=attachPrepared(g,def);
                require(effect()!=null&&effect().isBoneAttached(),"initial exact-node attach failed");
                resetCount=resets(effect());return null;
            }
            if(!failure.isBlank())return finish();
            if(phase==0&&!effect().isBoneAttached()){
                // The prepared resource's own logical lifetime can end before three drawn frames when
                // the client renders slowly; the model then parks it. Restart the controlled attach.
                require(++attachRestarts<=ATTACH_RESTART_LIMIT,"prepared resource expired before the pre-detach window "+effectState());
                var def=ArenaEffectManager.getInstance().getOrLoadEffectDef(PATH);
                require(attachPrepared(g,def)==effectId&&effect().isBoneAttached(),"restarted exact-node attach failed");
                phaseFrames=0;resetCount=resets(effect());return null;
            }
            if(phase==1&&phaseFrames>=3)driveForwardBoost();
            if(phase==2&&phaseFrames>=3){Minecraft.getInstance().options.keyUp.setDown(false);return finish();}
        }catch(Throwable error){failure=error.toString();return finish();}
        return null;
    }
    /** Controlled calls to the actual actor dispatcher, not natural combat or
     * the still-open type2/6 logical-Update transaction. Reflection selects the
     * private entry point only; it does not replace its lookup or return value. */
    private static void verifyActorAttachmentAdmission(UnitEntity fixture)throws Exception{
        var model=new dev.capsulearena.client.model.BakedArenaModel(dev.capsulearena.format.ZoaModParser.parse(
                resourceBytes(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/0209.mod")),"0209.mod"));
        var clip=new dev.capsulearena.client.animation.AnimationClip(dev.capsulearena.format.ZoaAniParser.parse(
                resourceBytes(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/0645.ani")),"0645.ani"));
        var binding=new dev.capsulearena.client.animation.AnimationBinding(clip,model);
        Class<?> stateClass=Class.forName("dev.capsulearena.client.renderer.ArenaProjectileRenderer$FunnelAnimationState");
        Class<?> entryClass=Class.forName("dev.capsulearena.client.renderer.ArenaProjectileRenderer$FunnelEffectEntry");
        var entryConstructor=entryClass.getDeclaredConstructor(int.class,String.class,int.class,String.class);entryConstructor.setAccessible(true);
        var attach=stateClass.getDeclaredMethod("attachEffect",dev.capsulearena.entity.ArenaProjectileEntity.class,
                dev.capsulearena.client.animation.AnimationBinding.class,entryClass,boolean.class);attach.setAccessible(true);
        var manager=ArenaEffectManager.getInstance();var def=manager.getOrLoadEffectDef(PATH);
        int checked=0;
        for(String unit:List.of("10010","10235","14004")){
            var actor=serverActor(fixture,unit,owner->owner.getAttackFSM().getWeaponSlot(2));
            require(actor!=null,"actor fixture weapon differs unit="+unit);
            for(String missing:List.of("","BOOSTER_01")){
                require(binding.getSourceNodeWorldTMExact(missing)==null,"literal negative node fixture differs");
                int id=manager.createEffect(def,actor.getId(),fixture.position());
                try{
                    var effect=manager.getEffect(id);effect.setSourceModelResourceOwned(true);
                    attach.invoke(null,actor,binding,entryConstructor.newInstance(id,PATH,77,missing),true);
                    require(!effect.isBoneAttached()&&effect.isSourceModelParked()&&!effect.isRenderEnabled()
                                    &&effect.getFirstTruthUpdateSnapshot()==null,
                            "fresh actor lookup miss escaped model parking unit="+unit+" node="+missing);checked++;
                    attach.invoke(null,actor,binding,entryConstructor.newInstance(id,PATH,77,NODE),false);
                    require(!effect.isBoneAttached()&&effect.isSourceModelParked()&&!effect.isRenderEnabled()
                                    &&manager.getEffect(id)==effect,
                            "a fresh failed resource cannot attach on a later passive refresh unit="+unit);
                    attach.invoke(null,actor,binding,entryConstructor.newInstance(id,PATH,77,NODE),true);
                    require(effect.isBoneAttached()&&!effect.isSourceModelParked(),"actor exact valid-node control failed unit="+unit);
                    float[] retained=effect.sourceParticleFrame().world();
                    attach.invoke(null,actor,binding,entryConstructor.newInstance(id,PATH,77,missing),false);
                    require(effect.isBoneAttached()&&NODE.equals(effect.getBoneName())&&!effect.isSourceModelParked()
                                    &&Arrays.equals(retained,effect.sourceParticleFrame().world()),
                            "passive lookup miss must not invent a detach event unit="+unit);
                    attach.invoke(null,actor,binding,entryConstructor.newInstance(id,PATH,77,missing),true);
                    require(!effect.isBoneAttached()&&effect.isSourceModelParked()&&!effect.isRenderEnabled()
                                    &&manager.getEffect(id)==effect&&effect.getFirstTruthUpdateSnapshot()==null,
                            "actor missing node must retain an uninitialized, parked non-submitted OBS resource unit="+unit+" node="+missing);
                    checked++;
                }finally{manager.destroyEffect(id);}
            }
        }
        var actor=serverActor(fixture,"11085",owner->{
            for(int index=0;index<3;index++)
                if(owner.getAttackFSM().getWeaponSlot(index).getSourceWeaponId()==28365)return owner.getAttackFSM().getWeaponSlot(index);
            return null;
        });
        require(actor!=null,"constructor literal weapon fixture differs");
        var constructor=stateClass.getDeclaredConstructor();constructor.setAccessible(true);Object state=constructor.newInstance();
        var ensure=stateClass.getDeclaredMethod("ensureConstructorEffect",dev.capsulearena.entity.ArenaProjectileEntity.class,
                dev.capsulearena.client.animation.AnimationBinding.class);ensure.setAccessible(true);
        var field=stateClass.getDeclaredField("constructorEffect");field.setAccessible(true);
        var constructorModel=new dev.capsulearena.client.model.BakedArenaModel(dev.capsulearena.format.ZoaModParser.parse(
                resourceBytes(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/0435.mod")),"0435.mod"));
        var constructorBinding=dev.capsulearena.client.animation.AnimationBinding.sourceModelLoadedPose(constructorModel);
        require(constructorBinding.getSourceNodeWorldTMExact("tale_01")==null,"literal 0435/tale_01 constructor miss fixture differs");
        ensure.invoke(state,actor,constructorBinding);Object entry=field.get(state);require(entry!=null,"constructor-owned free effect was not created");
        var idMethod=entryClass.getDeclaredMethod("effectId");idMethod.setAccessible(true);int id=(int)idMethod.invoke(entry);
        try{
            var effect=manager.getEffect(id);
            require(!effect.isBoneAttached()&&!effect.isSourceModelParked(),"optional constructor miss wrongly parked the independent free scene");
            require(effect.getFirstTruthUpdateSnapshot()!=null&&Math.abs(effect.getElapsedTime()-.001f)<1e-8,
                    "constructor Init must perform exactly one recursive .001 TruthUpdate, not an outer second step");
            effect.advanceRenderFrame(0);
            require(effect.isRenderEnabled(),"independent constructor free scene must remain queue-eligible");
            float[] before=effect.sourceParticleFrame().world();
            var release=stateClass.getDeclaredMethod("releaseConstructorEffect",dev.capsulearena.entity.ArenaProjectileEntity.class);release.setAccessible(true);
            release.invoke(state,actor);
            require(Arrays.equals(before,effect.sourceParticleFrame().world()),"production constructor release eagerly published world");
            effect.tick(0);float[] actual=effect.sourceParticleFrame().world();
            require(Math.abs(actual[0]+1)<1e-6&&Math.abs(actual[5]-1)<1e-6&&Math.abs(actual[10]+1)<1e-6
                            &&effect.getPosition().distanceTo(actor.position())<1e-5
                            &&Math.abs(effect.getScale()-1f/40)<1e-8,
                    "production constructor release without setScale changed the authored free basis/scale/terminal position");
            verifyActorOwnedTeardown(state,stateClass,idMethod,actor,binding,id);
        }finally{manager.destroyEffect(id);}
        var row=new JsonObject();row.addProperty("kind","controlled-actor-attachment-admission");row.addProperty("missingNodeCases",checked);
        row.addProperty("passiveRefreshMissControls",6);row.addProperty("constructorInitCases",1);row.addProperty("passed",true);EVENTS.add(row);
    }
    @SuppressWarnings("unchecked")
    private static void verifyActorOwnedTeardown(Object state,Class<?> stateClass,
            java.lang.reflect.Method idMethod,dev.capsulearena.entity.ArenaProjectileEntity actor,
            dev.capsulearena.client.animation.AnimationBinding binding,int constructorId)throws Exception{
        var create=stateClass.getDeclaredMethod("createAttachedEffects",dev.capsulearena.entity.ArenaProjectileEntity.class,
                dev.capsulearena.animation.obs.ObsAnimationData.class,List.class,
                dev.capsulearena.client.animation.AnimationBinding.class,boolean.class,Map.class);create.setAccessible(true);
        var actionField=stateClass.getDeclaredField("actionEffects");actionField.setAccessible(true);
        var ownedField=stateClass.getDeclaredField("ownedEffectResources");ownedField.setAccessible(true);
        var stopAction=stateClass.getDeclaredMethod("stopActionEffects");stopAction.setAccessible(true);
        var stopMatching=stateClass.getDeclaredMethod("stopMatchingActionEffects",int.class,String.class,String.class);stopMatching.setAccessible(true);
        var stopAll=stateClass.getDeclaredMethod("stopAllEffects");stopAll.setAccessible(true);
        var bytes=java.nio.ByteBuffer.allocate(dev.capsulearena.animation.obs.AnimEventDef.STRUCT_SIZE).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0,-1);bytes.putInt(4,2);bytes.putFloat(8,0);
        byte[] name=NODE.getBytes(java.nio.charset.StandardCharsets.UTF_16LE);for(int n=0;n<name.length;n++)bytes.put(0x2c+n,name[n]);
        var event=dev.capsulearena.animation.obs.AnimEventDef.parse(bytes,0);
        var action=new dev.capsulearena.animation.obs.ObsAnimationData("explicit-owner-lifetime-fixture","",1,Map.of(),List.of(PATH));
        var manager=ArenaEffectManager.getInstance();var constructorEffect=manager.getEffect(constructorId);
        for(boolean matching:List.of(false,true)){
            var created=(List<Object>)create.invoke(state,actor,action,List.of(event),binding,false,new HashMap<>());
            require(created.size()==1,"production actor resource creation fixture differs");
            int id=(int)idMethod.invoke(created.getFirst());var effect=manager.getEffect(id);
            ((List<Object>)actionField.get(state)).addAll(created);
            require(((Map<Integer,ArenaEffect>)ownedField.get(state)).get(id)==effect,"actor owner ledger must capture exact created object identity");
            try{
                if(matching)stopMatching.invoke(state,0,PATH,NODE);else stopAction.invoke(state);
                require(manager.getEffect(id)==effect&&effect.isStopped()&&((List<?>)actionField.get(state)).isEmpty(),
                        "action stop must retain source-owned identity and natural tail, not destroy its resource");
                stopAll.invoke(state);
                require(manager.getEffect(id)==null&&((Map<?,?>)ownedField.get(state)).isEmpty(),"model teardown lost an owned resource after action tracking removed it");
                require(manager.getEffect(constructorId)==constructorEffect,"OBS owner teardown must not destroy the separate constructor scene");
            }finally{if(manager.getEffect(id)==effect)manager.destroyEffect(id);}
        }
        // Explicit stale-handle fixture, not a global manager reset or native
        // replay: object identity must reject a reused numeric id at teardown.
        var def=manager.getOrLoadEffectDef(PATH);int unrelated=manager.createEffect(def,actor.getId(),actor.position());
        var current=manager.getEffect(unrelated);
        ((Map<Integer,ArenaEffect>)ownedField.get(state)).put(unrelated,new ArenaEffect(unrelated,actor.getId(),def,Vec3.ZERO));
        try{stopAll.invoke(state);require(manager.getEffect(unrelated)==current&&!current.isStopped(),"stale owner ledger destroyed or stopped another object's reused numeric id");}
        finally{if(manager.getEffect(unrelated)==current)manager.destroyEffect(unrelated);}
        var row=new JsonObject();row.addProperty("kind","controlled-actor-owner-teardown");row.addProperty("actionExitCases",2);row.addProperty("staleIdCases",1);row.addProperty("passed",true);EVENTS.add(row);
    }
    /** An actor is server-owned: configureMoving publishes server-only controls (a funnel's tail
     * control). Build the owner and actor unspawned on the integrated server thread; the client
     * renderer state here only reads their id, position and synchronized data. */
    private static dev.capsulearena.entity.ArenaProjectileEntity serverActor(UnitEntity fixture,String unit,
            java.util.function.Function<UnitEntity,dev.capsulearena.combat.WeaponSlot> slotOf){
        var server=Minecraft.getInstance().getSingleplayerServer();
        require(server!=null,"no integrated server for the actor fixture");
        var dimension=fixture.level().dimension();var position=fixture.position();
        return server.submit(()->{
            var level=server.getLevel(dimension);
            var owner=dev.capsulearena.ModEntities.UNIT_ENTITY.get().create(level);owner.setUnitId(unit);
            var slot=slotOf.apply(owner);
            if(slot==null)return null;
            var actor=dev.capsulearena.ModEntities.PROJECTILE.get().create(level);
            actor.configureMoving(owner,slot,position,new Vec3(0,0,1),-1,128);
            return actor;
        }).join();
    }
    /** The node probe places the model at the unit's tick position; the effect follows the frame's
     * interpolated render position. While the unit moves they differ by that interpolation step:
     * the effect must lie on the unit's last tick of motion back from the probed node. */
    private static float[] matrix(List<Integer> bits){
        var value=new float[bits.size()];for(int i=0;i<value.length;i++)value[i]=Float.intBitsToFloat(bits.get(i));return value;
    }
    /** Physical W double-tap (tap, release, hold) into a forward boost; held until reattached. */
    private static void driveForwardBoost(){
        var forward=Minecraft.getInstance().options.keyUp;
        boostInputTicks++;
        forward.setDown(boostInputTicks<=2||boostInputTicks>5);
        require(boostInputTicks<=REATTACH_LIMIT_TICKS,"forward boost never reattached the parked object through boost_forward_02");
    }
    private static int attachPrepared(UnitEntity g,dev.capsulearena.vfx.ArenaEffectDef def){
        return MechVfx.attachPreparedObsEffect(g,def,PATH,NODE,true,false,RESOURCE_LOCAL,preparedOwner,preparedCommon,preparedStore);
    }
    private static byte[] resourceBytes(String path)throws Exception{
        try(var input=dev.capsulearena.content.PrivateContentStreams.open(path)){
            require(input!=null,"missing controlled fixture resource "+path);return input.readAllBytes();
        }
    }
    /** Real fixture actions, before normal effect-manager TruthUpdate. */
    public static void beforeEffectFrame(){
        if(!active())return;
        submittedThisFrame=false;renderFrame++;
        try{
            var e=effect();var g=owner();require(e!=null&&g!=null,"owned resource disappeared");
            var live=MechVfx.exactSourceNodeMatrix(g,NODE);
            if(live!=null){RECENT_LIVE_NODES.addFirst(live);while(RECENT_LIVE_NODES.size()>RECENT_LIVE_NODE_FRAMES)RECENT_LIVE_NODES.removeLast();}
            if(phase==1&&!e.isBoneAttached()){Vec3 retained=e.getPosition();e.updateBoneTransform(new Vec3(500+renderFrame,600,700),170);require(e.getPosition().equals(retained),"detached context changed cached world");}
            if(phaseFrames<3)return;
            float[] before=e.sourceParticleFrame().world().clone();
            var row=new JsonObject();row.addProperty("phase",phase);row.addProperty("frame",renderFrame);
            row.addProperty("effectId",effectId);row.add("beforeWorld",new GsonBuilder().create().toJsonTree(before));
            if(phase==0){
                resetCount=resets(e);
                // 0xC57D96 -> 0xBEA680 unlinks the object from its parent's child list (+0xFC) and
                // clears +0xF8. Update (0xBEA570) and draw (0xBEA3E0) reach children only through
                // that list, so the detached object is parked: not advanced and not drawn.
                detachedPosition=e.getPosition();detachedElapsed=e.getElapsedTime();
                Integer count=MechVfx.detachPreparedObsEffect(g,preparedOwner,preparedCommon,preparedStore,NODE);
                require(count!=null&&count==1&&!e.isBoneAttached()&&ArenaEffectManager.getInstance().getEffect(effectId)==e,"detach lost identity or retained parent");
                phase=1;
            }else if(phase==1){
                // The model's own boost_forward_02 ATTACH_EFFECT_FORCED (frame 0, local 0 ->
                // booster_01) reattaches the same object through the logical transaction
                // (0xC57D07: one update, a restore only if a DetachOption-3 object is dead).
                if(!e.isBoneAttached())return;
                require(ArenaEffectManager.getInstance().getEffect(effectId)==e&&NODE.equals(e.getBoneName()),
                        "boost reattach replaced the DetachOption3 resource or used another node: "+e.getBoneName());
                phase=2;
            }else return;
            phaseFrames=0;
            row.add("afterWorld",new GsonBuilder().create().toJsonTree(e.sourceParticleFrame().world()));
            row.addProperty("newPhase",phase);EVENTS.add(row);
            require(Arrays.equals(before,e.sourceParticleFrame().world()),"parent/local transaction sampled world before TruthUpdate phase="+phase);
            preTruthChecks++;
        }catch(Throwable error){failure=error.toString();}
    }
    /** Read only after the actual production logical/render effect update. */
    public static void afterEffectFrame(){
        if(!active()||!failure.isBlank())return;
        try{
            var e=effect();require(e!=null,"effect missing after real update");
            if(phase>=1)traceBindings(e);
            if(phase==1&&!e.isBoneAttached()){
                require(e.getPosition().distanceTo(detachedPosition)<1e-5,"detached object moved while parked");
                require(e.getElapsedTime()==detachedElapsed,"detached object was updated while parked: "
                        +detachedElapsed+" -> "+e.getElapsedTime());
                postTruthChecks++;
            }else if(phase==2&&!e.isBoneAttached()){
                // boost_forward_02 ended and the model detached the object again before three drawn
                // frames (slow frames). Return to the parked phase and boost again (bounded).
                require(++reattachRestarts<=REATTACH_RESTART_LIMIT,"the model detached the reattached object before three drawn frames in every boost");
                Minecraft.getInstance().options.keyUp.setDown(false);
                phase=1;phaseFrames=0;boostInputTicks=0;
                detachedPosition=e.getPosition();detachedElapsed=e.getElapsedTime();
            }else if(phase==2){
                // TruthUpdate places the object on the live node under the render root it was last
                // positioned from; that root lags the unit's tick position by the frames between.
                var sample=e.lastParentSample();
                require(sample!=null&&sample.attached(),"reattached TruthUpdate has no live parent sample");
                float[] node=matrix(sample.node());
                require(RECENT_LIVE_NODES.stream().anyMatch(live->Arrays.equals(live,node)),
                        "reattached TruthUpdate missed the actual live node: history="+RECENT_LIVE_NODES.size()
                                +" nearest="+nearestDifference(node)+" bindings(effect,cache,sampled)="+BINDING_TRACE);
                float[] world=dev.capsulearena.client.render.SourceCinematicParentMatrix.meshNode(matrix(sample.root()),node);
                Vec3 expected=new Vec3(world[12],world[13],world[14]);
                require(e.getPosition().distanceTo(expected)<1e-4,"reattached TruthUpdate missed actual live node: effect="
                        +e.getPosition()+" node="+expected+" attached="+e.isBoneAttached()+" bone="+e.getBoneName());postTruthChecks++;
            }
        }catch(Throwable error){failure=error.toString();}
    }
    /** The effect's render-relevant state, for a timeout report. */
    private static String effectState(){
        var e=effectId<0?null:effect();if(e==null)return "effect=absent";
        var state=e.stateSnapshot();
        return "attached="+state.attached()+" parked="+state.parked()+" renderEnabled="+state.renderEnabled()
                +" childRenderAdmitted="+state.childRenderAdmitted()+" parentPush="+state.parentPushRequired()+"/"+state.parentPushAdmitted()
                +" logicalActive="+state.logicalActive()+" stopped="+state.stopped()+" elapsed="+state.elapsed()
                +" liveParticles="+e.activeParticleCount()+" submitted="+submitted+" phaseFrames="+phaseFrames;
    }
    private static void traceBindings(ArenaEffect e){
        var parent=e.stateSnapshot().parentIdentity();
        int effectBinding=parent==null?0:parent.hashCode(),cacheBinding=owner()==null?0:MechVfx.liveBindingIdentityHash(owner());
        var sample=e.lastParentSample();
        BINDING_TRACE.append(bindingLabel(effectBinding)).append(bindingLabel(cacheBinding)).append(sample!=lastTracedSample?'+':'.').append(' ');
        lastTracedSample=sample;
        if(BINDING_TRACE.length()>200)BINDING_TRACE.delete(0,BINDING_TRACE.length()-200);
    }
    private static char bindingLabel(int identity){
        if(identity==0)return '-';
        return BINDING_LABELS.computeIfAbsent(identity,ignored->(char)('A'+BINDING_LABELS.size()%26));
    }
    /** Largest component difference to the closest recorded live node, for the failure report. */
    private static float nearestDifference(float[] node){
        float best=Float.POSITIVE_INFINITY;
        for(float[] live:RECENT_LIVE_NODES){float worst=0;for(int i=0;i<16;i++)worst=Math.max(worst,Math.abs(live[i]-node[i]));best=Math.min(best,worst);}
        return best;
    }
    public static void observeSpriteSubmission(ArenaEffect effect,int count){
        if(active()&&effect.effectId==effectId&&count>0){submitted+=count;submittedThisFrame=true;}
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(!active()||FRAMES.size()>=60)return;
        var parked=effect();
        if(phase==1&&failure.isBlank()&&parked!=null&&!parked.isBoneAttached()){
            // Parked: count world frames without a draw; any submission is a parentless draw.
            if(submittedThisFrame)failure="detached object was drawn while parked";
            else phaseFrames++;
            return;
        }
        if(!submittedThisFrame&&failure.isBlank())return;
        try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            Files.createDirectories(output);Path path=output.resolve(String.format(Locale.ROOT,"frame-%03d.png",FRAMES.size()));image.writeToFile(path);artifact(path,"actual-effect-detach-framebuffer");
            var e=effect();var row=new JsonObject();var gson=new GsonBuilder().create();
            row.addProperty("phase",phase);row.addProperty("frame",renderFrame);row.addProperty("effectId",effectId);
            row.addProperty("parentPresent",e!=null&&e.isBoneAttached());row.addProperty("submitted",submittedThisFrame);
            if(e!=null){row.add("world",gson.toJsonTree(e.sourceParticleFrame().world()));row.add("position",gson.toJsonTree(e.getPosition()));}
            row.add("camera",gson.toJsonTree(camera.getPosition()));row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));
            row.addProperty("framebuffer",relative(path));FRAMES.add(row);if(submittedThisFrame)phaseFrames++;
        }catch(Throwable error){failure=error.toString();}
    }
    private static Integer finish(){
        if(done)return failure.isBlank()?0:1;done=true;
        if(failure.isBlank()&&(preTruthChecks!=2+reattachRestarts||postTruthChecks<6||submitted<=0))failure="incomplete pre/post TruthUpdate and GPU coverage";
        try{
            Files.createDirectories(output);var gson=new GsonBuilder().setPrettyPrinting().create();var row=new JsonObject();
            row.addProperty("scenario",SCENARIO);row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("capturedAtUtc",Instant.now().toString());
            row.addProperty("passed",failure.isBlank());row.addProperty("failure",failure);row.addProperty("effectId",effectId);row.addProperty("ownerId",ownerId);
            row.addProperty("preTruthChecks",preTruthChecks);row.addProperty("postTruthChecks",postTruthChecks);row.addProperty("submittedParticles",submitted);row.addProperty("attachRestarts",attachRestarts);row.addProperty("reattachRestarts",reattachRestarts);
            row.add("events",gson.toJsonTree(EVENTS));row.add("worldFrames",gson.toJsonTree(FRAMES));
            row.addProperty("scope","explicit local-TM fixture; actual resource API/effect frame/renderer/framebuffer; not original pixels or full attach timer transaction");
            Path path=output.resolve("trace.json");Files.writeString(path,gson.toJson(row)+"\n",StandardOpenOption.CREATE_NEW);artifact(path,"actual-effect-detach-trace");
        }catch(Throwable error){failure="cannot seal detach evidence: "+error;}
        // The model owns the prepared object: return it detached, as an action stop does.
        var g=owner();
        if(effectId>=0&&g!=null&&preparedStore!=null&&ArenaEffectManager.getInstance().getEffect(effectId)!=null
                &&ArenaEffectManager.getInstance().getEffect(effectId).isBoneAttached())
            MechVfx.detachPreparedObsEffect(g,preparedOwner,preparedCommon,preparedStore,NODE);
        if(!failure.isBlank())dev.capsulearena.CapsuleArena.LOGGER.error("[ArenaBareMetalEffectDetachTest] {}",failure);
        return failure.isBlank()?0:1;
    }
    private static void artifact(Path path,String kind)throws Exception{var row=new JsonObject();row.addProperty("kind",kind);row.addProperty("path",relative(path));row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(row);}
    private static String relative(Path path){return root().relativize(path).toString().replace('\\','/');}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
}
