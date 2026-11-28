package dev.capsulearena.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.Connection;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.client.audio.SourceReactionOnsetAudio;
import dev.capsulearena.combat.SourceReactionJournalRegistry;
import dev.capsulearena.combat.SourceReactionJournalCursor;
import dev.capsulearena.combat.SourceReactionRenderCapture;
import dev.capsulearena.combat.SourceReactionWorldRoute;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.*;

/** Ordered ingress and capture-only renderer connection. Full mixed-OBS
 * resource/timer/commit context is not yet available: deliberately no dispatch
 * or cursor drain, and no exclusion of legacy OBS. */
public final class SourceReactionClientRuntime {
    private SourceReactionClientRuntime(){}
    private static WorldService service;
    private static final class WorldService {
        final Connection connection;
        final ClientLevel level;
        final long route;
        final dev.capsulearena.client.animation.SourceWorldLogicalClock logicalClock;
        final SourceReactionJournalRegistry registry=new SourceReactionJournalRegistry();
        final SourceReactionOnsetAudio onsetAudio=new SourceReactionOnsetAudio();
        final java.util.Map<java.util.UUID,RenderObservation> captures=new java.util.HashMap<>();
        final java.util.Map<java.util.UUID,ResourceObservation> resourceObservations=new java.util.HashMap<>();
        final java.util.Map<java.util.UUID,ActualSelection> actualSelections=new java.util.HashMap<>();
        WorldService(Connection connection,ClientLevel level,long route){this.connection=connection;this.level=level;this.route=route;
            logicalClock=new dev.capsulearena.client.animation.SourceWorldLogicalClock(level);}
    }
    /** Applied vanilla route qualification can fail on the same connection
     * before a later client tick. Every live reader/producer checks it now. */
    private static WorldService appliedService(){
        var current=service;var mc=Minecraft.getInstance();
        return current!=null&&current.level==mc.level&&mc.getConnection()!=null
                &&mc.getConnection().getConnection()==current.connection
                &&SourceReactionRoutes.route(current.connection).appliedRoute()==current.route?current:null;
    }
    public static void beginTransition(Connection connection){
        requireMain();close();SourceReactionRoutes.route(connection).beginAppliedTransition();
    }
    public static void finishTransition(Connection connection){
        requireMain();var mc=Minecraft.getInstance();var route=SourceReactionRoutes.route(connection);
        route.finishAppliedTransition(mc.level!=null&&mc.getConnection()!=null&&mc.getConnection().getConnection()==connection);
        long applied=route.appliedRoute();if(applied>0)service=new WorldService(connection,mc.level,applied);
    }
    public static void receive(Connection connection,ReactionModelPayload payload){
        requireMain();var route=SourceReactionRoutes.route(connection);
        // Check proof before any lookup of client world or actor.
        if(route.admit(payload.envelope().header().worldRoute(),payload.ingress())!=SourceReactionWorldRoute.Admission.ACCEPT)return;
        var mc=Minecraft.getInstance();var current=service;
        if(current==null||current.connection!=connection||current.level!=mc.level||current.route!=route.appliedRoute()
                ||mc.getConnection()==null||mc.getConnection().getConnection()!=connection)return;
        var header=payload.envelope().header();var actor=current.level.getEntity(header.actorId());
        var presence=actor==null?SourceReactionJournalRegistry.Presence.ABSENT
                :actor instanceof UnitEntity&&actor.getUUID().equals(header.actorUuid())?SourceReactionJournalRegistry.Presence.MATCH:SourceReactionJournalRegistry.Presence.ID_REUSED;
        current.registry.accept(payload.envelope(),presence);
        var observed=current.captures.get(header.actorUuid());
        var cursor=current.registry.cursor(header.actorUuid());
        if (actor instanceof UnitEntity victim && mc.player != null && mc.player.getVehicle() == victim
                && cursor != null && cursor.snapshot().lastResult() == SourceReactionJournalCursor.Result.ACCEPTED
                && payload.envelope() instanceof dev.capsulearena.combat.SourceReactionWireEnvelope.Live live) {
            long floor = cursor.snapshot().suppressedThroughGeneration();
            for (var window : live.batch().windows())
                if (window.generation() > floor) current.onsetAudio.accept(victim, window);
        }
        if(observed!=null&&(cursor==null||!observed.head().equals(cursor.firstPending())))current.captures.remove(header.actorUuid());
    }
    public static void tick(){
        requireMain();
        if(service!=null&&appliedService()==null)close();
        if (service != null) {
            var player = Minecraft.getInstance().player;
            service.onsetAudio.tick(player != null && player.getVehicle() instanceof UnitEntity victim ? victim : null);
        }
        if(service!=null)service.captures.values().removeIf(r->r.captured()!=null&&!currentAssets(r.captured()));
        if(service!=null)service.resourceObservations.values().removeIf(r->r.modelGeneration()!=dev.capsulearena.client.model.ArenaModelManager.cacheGeneration()
                ||r.animationGeneration()!=dev.capsulearena.client.animation.ArenaAnimationManager.cacheGeneration()
                ||r.definitionGeneration()!=dev.capsulearena.data.UnitRegistry.contentGeneration());
    }
    public static boolean claimLocalOnsetAudio(UnitEntity actor, SourceObsSoundInstance.SourceEvent event) {
        var current = appliedService();
        var player = Minecraft.getInstance().player;
        return current == null || player == null || player.getVehicle() != actor || current.onsetAudio.claim(actor, event);
    }
    /** Common pre-world-render owner. No per-entity call may produce another
     * timer value, and an observation does not yet apply it to any effect. */
    public static void beginWorldLogicalFrame(long hostFrame,float gameDeltaTicks,boolean paused){
        requireMain();var current=appliedService();var mc=Minecraft.getInstance();
        if(current==null)return;
        current.logicalClock.begin(mc.level,hostFrame,gameDeltaTicks,paused);
        // No later non-admitted/paused frame may expose an earlier admitted
        // observation as the current frame's logical context.
        current.resourceObservations.clear();
        current.actualSelections.clear();
    }
    public static dev.capsulearena.client.animation.SourceWorldLogicalClock.Frame currentLogicalFrame(UnitEntity actor){
        return currentLogicalFrame((net.minecraft.world.entity.Entity)actor);
    }
    /** Same world-owned timer receipt for an independently owned source actor,
     * not a reaction dispatch,baseline installer or another clock producer. */
    public static dev.capsulearena.client.animation.SourceWorldLogicalClock.Frame currentLogicalFrame(net.minecraft.world.entity.Entity actor){
        requireMain();var current=appliedService();var mc=Minecraft.getInstance();
        if(current==null||actor==null||actor.level()!=current.level||current.level!=mc.level
                ||mc.level.getEntity(actor.getId())!=actor||mc.getConnection()==null
                ||mc.getConnection().getConnection()!=current.connection)return null;
        var frame=current.logicalClock.current();
        return frame!=null&&frame.hostFrame()==dev.capsulearena.client.renderer.UnitMeshRenderer.worldModelFrameSerial()?frame:null;
    }
    /** Read-only diagnostics of the real ingress service, never a second
     * baseline installer, clock producer or complete-OBS consumer. */
    public static long boundRoute(){requireMain();var current=appliedService();return current==null?0:current.route;}
    public static int trackedActorCount(){requireMain();var current=appliedService();return current==null?0:current.registry.size();}
    public static dev.capsulearena.combat.SourceReactionJournalCursor.Snapshot inspect(java.util.UUID actor){
        requireMain();var current=appliedService();if(current==null)return null;var cursor=current.registry.cursor(actor);return cursor==null?null:cursor.snapshot();
    }
    /** Actual parsed owners are identity references, NOT frozen mutable live
     * resource banks. Only pose/rows are immutable snapshots. This is not a
     * complete consumer receipt and cannot justify a sound/effect mutation. */
    public record RenderInputs(Object model,Object clip,Object store,Object action,Object catalog,Object binding,
            dev.capsulearena.data.SourceAssetIdentity modelBytes,dev.capsulearena.data.SourceAssetIdentity animationBytes,
            long modelGeneration,long animationGeneration,long definitionGeneration,long retainedDefinitionGeneration,
            long liveOwnerGeneration,long modelInstance,long playbackEpoch,long hostFrame,
            SourceReactionRenderCapture.Pose pose,java.util.List<SourceReactionRenderCapture.Row> rows){
        public RenderInputs {rows=java.util.List.copyOf(rows);}
    }
    public record RenderObservation(SourceReactionJournalCursor.Head head,SourceReactionRenderCapture.Sample sample,
            String disposition,long attempts,RenderInputs captured,LegacyObservation legacy){}
    public enum LegacyMatch { MATCHED_ACTUAL_SELECTION,OTHER_PLAYBACK,OTHER_BANK,OTHER_SOUND_OWNER,OTHER_WINDOW,OTHER_ROWS,REJECTED }
    public record LegacyObservation(LegacyMatch match,long hostFrame,long playbackEpoch,
            java.util.List<SourceReactionRenderCapture.Row> actualRows,String reason){
        public LegacyObservation {actualRows=java.util.List.copyOf(actualRows);}
    }
    public record RowResource(int actionOrdinal,int type,int resourceSlot,String disposition,
            dev.capsulearena.client.MechVfx.PreparedEffectView effect,dev.capsulearena.client.audio.SourceSoundResources.ModelSoundLookup sound,
            dev.capsulearena.client.renderer.UnitMeshRenderer.SourceModelControlReceipt model){}
    /** Pure current-dispatch inspection, never historical MODEL preparation.
     * In particular a valid handle does not make type6 ready without its exact
     * logical timer/event-time parent/ordered working-state transaction. */
    public record ResourceObservation(int actorId,long hostFrame,long playbackEpoch,String form,Object store,Object action,
            long modelGeneration,long animationGeneration,long definitionGeneration,
            java.util.List<RowResource> rows,dev.capsulearena.client.animation.SourceWorldLogicalClock.Frame logicalFrame,boolean completeConsumerReady){
        public ResourceObservation{rows=java.util.List.copyOf(rows);}
    }
    /** Current world-frame's latest pre-dispatch view, NOT post-legacy state.
     * Getter revalidates receiver/asset lifetime even before the next tick. */
    public static ResourceObservation inspectCurrentResources(UnitEntity actor){
        requireMain();var mc=Minecraft.getInstance();var current=appliedService();
        if(current==null||actor.level()!=mc.level||current.level!=mc.level
                ||mc.level.getEntity(actor.getId())!=actor||mc.getConnection()==null
                ||mc.getConnection().getConnection()!=current.connection)return null;
        var result=current.resourceObservations.get(actor.getUUID());
        if(result!=null&&(result.modelGeneration()!=dev.capsulearena.client.model.ArenaModelManager.cacheGeneration()
                ||result.animationGeneration()!=dev.capsulearena.client.animation.ArenaAnimationManager.cacheGeneration()
                ||result.definitionGeneration()!=dev.capsulearena.data.UnitRegistry.contentGeneration())){
            current.resourceObservations.remove(actor.getUUID());return null;
        }
        return result!=null&&result.actorId()==actor.getId()
                &&result.hostFrame()==dev.capsulearena.client.renderer.UnitMeshRenderer.worldModelFrameSerial()
                &&result.logicalFrame()==current.logicalClock.current()?result:null;
    }
    public static void inspectActualReactionResources(UnitEntity actor,String form,dev.capsulearena.client.model.BakedArenaModel asset,
            dev.capsulearena.animation.obs.ObsDataStore store,dev.capsulearena.animation.obs.ObsAnimationData action,
            long playbackEpoch,long hostFrame,java.util.List<SourceReactionRenderCapture.Row> rows){
        requireMain();var current=appliedService();var mc=Minecraft.getInstance();
        if(current==null||current.level!=actor.level()||current.level!=mc.level||mc.level.getEntity(actor.getId())!=actor
                ||mc.getConnection()==null||mc.getConnection().getConnection()!=current.connection)return;
        var result=new java.util.ArrayList<RowResource>();
        var logical=currentLogicalFrame(actor);
        for(var row:rows){
            int type=row.type(),slot=row.resourceIndex();String disposition;
            dev.capsulearena.client.MechVfx.PreparedEffectView effect=null;
            dev.capsulearena.client.audio.SourceSoundResources.ModelSoundLookup sound=null;
            dev.capsulearena.client.renderer.UnitMeshRenderer.SourceModelControlReceipt model=null;
            if(type==6||type==7||type==11)slot=(int)Float.intBitsToFloat(row.parameterBits().getFirst());
            if(type==6||type==7||(type==8||type==9||type==10)&&row.resourceIndex()>=0){
                effect=dev.capsulearena.client.MechVfx.inspectPreparedObsEffect(actor.getId(),form,asset,store,action,slot);
                disposition=effect.status()==dev.capsulearena.client.MechVfx.EffectLookupStatus.EXACT_HANDLE
                        ?type==6?logical!=null&&logical.logicalBits()!=null?"HOST_LOGICAL_RECEIPT_PRESENT_WAIT_EVENT_PARENT_AND_TRANSACTION"
                            :"WAIT_LOGICAL_TIMER_EVENT_PARENT_AND_TRANSACTION":"EXACT_HANDLE_NOT_TRANSACTION_PREPARED"
                        :"EFFECT_"+effect.status();
            }else if(type==11){
                sound=dev.capsulearena.client.audio.SourceObsSoundInstance.inspectPreparedModelSound(actor.getId(),
                        dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(form),store,action,slot);
                disposition=sound.status()==dev.capsulearena.client.audio.SourceSoundResources.LookupStatus.READY
                        ?"EXACT_SOUND_ID_NOT_PHYSICAL_SLOT_RESERVED":"SOUND_"+sound.status();
            }else if((type==17||type==20||type==21)&&row.resourceIndex()==-1){
                model=dev.capsulearena.client.renderer.UnitMeshRenderer.inspectSourceModelControls(actor,form,store,type==17?null:row.bone());
                disposition="MODEL_"+model.status()+"_NOT_ORDERED_WORKING_COPY";
            }else if(type==12&&row.resourceIndex()==-1&&Float.intBitsToFloat(row.parameterBits().getFirst())==4)
                disposition="SOURCE_CONTROL_ALREADY_PRODUCED_NOT_CLIENT_SLEEP";
            else if(type==14)disposition="NATIVE_NOOP";
            else disposition="UNPREPARED_ROW";
            result.add(new RowResource(row.actionOrdinal(),type,slot,disposition,effect,sound,model));
        }
        current.resourceObservations.put(actor.getUUID(),new ResourceObservation(actor.getId(),hostFrame,playbackEpoch,form,store,action,
                dev.capsulearena.client.model.ArenaModelManager.cacheGeneration(),dev.capsulearena.client.animation.ArenaAnimationManager.cacheGeneration(),
                dev.capsulearena.data.UnitRegistry.contentGeneration(),result,logical,false));
    }
    /** Bounded trace projection: no live asset graph and no repeated matrix
     * dump. This is sample/selection evidence, not a complete resource receipt. */
    public record CaptureDiagnostic(SourceReactionJournalCursor.Head head,SourceReactionRenderCapture.Sample sample,
            String disposition,long attempts,boolean poseCaptured,long hostFrame,long modelInstance,
            dev.capsulearena.data.SourceAssetIdentity modelBytes,dev.capsulearena.data.SourceAssetIdentity animationBytes,
            int nodeCount,int rowCount,LegacyObservation legacy){}
    public static CaptureDiagnostic captureDiagnostic(UnitEntity actor){
        var r=inspectCapture(actor);if(r==null)return null;var c=r.captured();
        return new CaptureDiagnostic(r.head(),r.sample(),r.disposition(),r.attempts(),c!=null,c==null?-1:c.hostFrame(),
                c==null?-1:c.modelInstance(),c==null?null:c.modelBytes(),c==null?null:c.animationBytes(),
                c==null?0:c.pose().nodes().size(),c==null?0:c.rows().size(),r.legacy());
    }
    /** Called synchronously by the existing dispatcher's actual query callback,
     * before row execution. Verification does not mean rows committed: this
     * still has no prepared resource/timer transaction or legacy fence. */
    public static void observeLegacySelection(UnitEntity actor,dev.capsulearena.animation.obs.ObsAnimationBinding binding,
            dev.capsulearena.animation.obs.ObsDataStore store,String soundOwner,float previous,float frame,float terminal,
            long playbackEpoch,long hostFrame,java.util.List<SourceReactionRenderCapture.Row> rows){
        requireMain();var current=appliedService();var head=pendingHead(actor);
        if(current==null||head==null||hostFrame!=dev.capsulearena.client.renderer.UnitMeshRenderer.worldModelFrameSerial())return;
        current.actualSelections.putIfAbsent(actor.getUUID(),new ActualSelection(head,binding.getObsData(),store,soundOwner,
                Float.floatToRawIntBits(previous),Float.floatToRawIntBits(frame),Float.floatToRawIntBits(terminal),
                playbackEpoch,hostFrame,java.util.List.copyOf(rows),dev.capsulearena.client.model.ArenaModelManager.cacheGeneration(),
                dev.capsulearena.client.animation.ArenaAnimationManager.cacheGeneration(),dev.capsulearena.data.UnitRegistry.contentGeneration()));
        joinActualSelection(actor);
    }
    private record ActualSelection(SourceReactionJournalCursor.Head head,Object action,Object store,String soundOwner,
            int previousBits,int frameBits,int terminalBits,long playbackEpoch,long hostFrame,
            java.util.List<SourceReactionRenderCapture.Row> rows,long models,long animations,long definitions){}
    /** Order-independent diagnostic join. Uses the rows actually selected
     * before effects ran and the pose actually materialized afterward; it never
     * queries/replays a window or admits the historical mixed consumer. */
    private static void joinActualSelection(UnitEntity actor){
        var current=appliedService();if(current==null)return;
        var selection=current.actualSelections.get(actor.getUUID());
        var report=inspectCapture(actor);if(selection==null||report==null||report.captured()==null||!selection.head().equals(report.head()))return;
        var input=report.captured();long hostFrame=selection.hostFrame(),playbackEpoch=selection.playbackEpoch();
        // A later draw cannot authenticate the earlier captured pose. Keep the
        // first same-frame observation (including a mismatch) for readback.
        if(input.hostFrame()!=hostFrame||report.legacy()!=null)return;
        LegacyMatch result;String reason="";var frozen=java.util.List.<SourceReactionRenderCapture.Row>of();
        try{
            if(input.playbackEpoch()!=playbackEpoch)result=LegacyMatch.OTHER_PLAYBACK;
            else if(input.store()!=selection.store()||input.action()!=selection.action()
                    ||input.modelGeneration()!=selection.models()||input.animationGeneration()!=selection.animations()
                    ||input.definitionGeneration()!=selection.definitions())result=LegacyMatch.OTHER_BANK;
            else if(!dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(report.head().window().unitAtAdmission()).equals(selection.soundOwner()))result=LegacyMatch.OTHER_SOUND_OWNER;
            else if(selection.previousBits()!=report.head().window().previousFrameBits()
                    ||selection.frameBits()!=report.head().window().frameBits()
                    ||selection.terminalBits()!=report.head().window().terminalBits())result=LegacyMatch.OTHER_WINDOW;
            else{frozen=selection.rows();
                result=frozen.equals(input.rows())?LegacyMatch.MATCHED_ACTUAL_SELECTION:LegacyMatch.OTHER_ROWS;}
        }catch(RuntimeException rejected){result=LegacyMatch.REJECTED;reason=rejected.toString();}
        if(current!=null&&current.captures.get(actor.getUUID())==report&&report.head().equals(pendingHead(actor)))
            current.captures.put(actor.getUUID(),new RenderObservation(report.head(),report.sample(),report.disposition(),report.attempts(),input,
                    new LegacyObservation(result,hostFrame,playbackEpoch,frozen,reason)));
    }
    public static SourceReactionJournalCursor.Head pendingHead(UnitEntity actor){
        requireMain();var current=appliedService();var mc=Minecraft.getInstance();
        if(current==null||current.level!=mc.level||actor.level()!=current.level
                ||current.level.getEntity(actor.getId())!=actor||mc.getConnection()==null
                ||mc.getConnection().getConnection()!=current.connection)return null;
        var cursor=current.registry.cursor(actor.getUUID());if(cursor==null)return null;
        var head=cursor.firstPending();
        return head!=null&&head.header().worldRoute()==current.route&&head.header().actorId()==actor.getId()
                &&head.header().actorUuid().equals(actor.getUUID())?head:null;
    }
    public static RenderObservation inspectCapture(UnitEntity actor){
        var head=pendingHead(actor);if(head==null)return null;var report=service.captures.get(actor.getUUID());
        return report!=null&&report.head().equals(head)&&(report.captured()==null||currentAssets(report.captured()))?report:null;
    }
    private static boolean currentAssets(RenderInputs input){return input.modelGeneration()==dev.capsulearena.client.model.ArenaModelManager.cacheGeneration()
            &&input.animationGeneration()==dev.capsulearena.client.animation.ArenaAnimationManager.cacheGeneration()
            &&input.definitionGeneration()==dev.capsulearena.data.UnitRegistry.contentGeneration();}
    /** Retiring a model releases only its capture aliases, never its ordered
     * ingress cursor, route, reaction status, or audio/effect banks. */
    public static void invalidateRenderedModel(int actorId){
        requireMain();if(service!=null){
            service.captures.values().removeIf(r->r.head().header().actorId()==actorId);
            service.resourceObservations.values().removeIf(r->r.actorId()==actorId);
            service.actualSelections.values().removeIf(r->r.head().header().actorId()==actorId);
        }
    }
    /** The supplier runs synchronously only for an exact actual sample. It
     * must copy the pose already sampled by the renderer, never sample an older
     * head. No audio/effect/visibility/playback mutation is allowed here. */
    public static void offerRenderedContext(UnitEntity actor,SourceReactionJournalCursor.Head expected,
            SourceReactionRenderCapture.Sample sample,java.util.function.Supplier<RenderInputs> capture){
        var head=pendingHead(actor);if(head==null||!head.equals(expected))return;
        var current=service;var old=current.captures.get(actor.getUUID());
        if(old!=null&&old.head().equals(head)&&old.captured()!=null&&currentAssets(old.captured())){joinActualSelection(actor);return;}
        long attempts=old==null||!old.head().equals(head)?1:old.attempts()+1;
        var match=SourceReactionRenderCapture.match(head,sample);RenderInputs inputs=null;String disposition=match.name();
        if(match==SourceReactionRenderCapture.Match.EXACT_SAMPLE){
            // Keep the first exact sample. A later coincident frame must not
            // silently replace its per-model history or authored row snapshot.
            try {inputs=java.util.Objects.requireNonNull(capture.get());disposition="CAPTURED_MODEL_INTERVAL_NOT_LEGACY_VERIFIED";}
            catch(RuntimeException rejected){disposition="CAPTURE_REJECTED:"+rejected.getClass().getSimpleName()+":"+rejected.getMessage();}
        }
        if(service==current&&head.equals(pendingHead(actor))){current.captures.put(actor.getUUID(),
                new RenderObservation(head,sample,disposition,attempts,inputs,null));joinActualSelection(actor);}
    }
    public static void entityJoined(UnitEntity actor){requireMain();if(service!=null&&service.level==actor.level()){
        service.registry.entityJoined(actor.getId(),actor.getUUID());
        service.captures.keySet().removeIf(uuid->service.registry.cursor(uuid)==null);
        service.resourceObservations.keySet().removeIf(uuid->service.registry.cursor(uuid)==null);
    }}
    public static void entityLeft(UnitEntity actor){requireMain();if(service!=null&&service.level==actor.level()){
        service.registry.entityLeft(actor.getId(),actor.getUUID());service.captures.remove(actor.getUUID());service.resourceObservations.remove(actor.getUUID());service.actualSelections.remove(actor.getUUID());}}
    public static void close(){requireMain();if(service!=null)service.registry.close();service=null;}
    private static void requireMain(){if(!Minecraft.getInstance().isSameThread())throw new IllegalStateException("reaction world service is client-main owned");}
}
