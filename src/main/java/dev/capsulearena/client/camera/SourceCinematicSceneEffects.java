package dev.capsulearena.client.camera;

import java.util.*;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.combat.SourceProjectileOrientation;
import dev.capsulearena.vfx.ArenaEffectManager;
import dev.capsulearena.vfx.ArenaEffect;

/** Actual global CEffectObject adapter; no model-OBS attachment or guessed node.
 * Camera role admission and invocation time belong to the unchanged Lua VM.
 * Native CModel target-parent semantics are consumed by the shared parenting
 * adapter, never replaced by teleport. */
public final class SourceCinematicSceneEffects implements SourceSpecialCameraScriptSession.SceneRuntime {
    private final java.lang.ref.WeakReference<UnitEntity> actor;
    private final int actorId;
    private final Map<Integer,Entry> effects=new LinkedHashMap<>();
    private final List<SourceSpecialCameraScriptSession.SceneInvocation> journal=new ArrayList<>();
    public record InvocationFrame(long sourceUpdate,int pc,String api,int handle,
        SourceSpecialCameraScriptVm.VectorValue position,SourceSpecialCameraScriptVm.VectorValue right,
        SourceSpecialCameraScriptVm.VectorValue up,SourceSpecialCameraScriptVm.VectorValue direction,float yaw) {}
    private final List<InvocationFrame> invocationFrames=new ArrayList<>();
    private final List<SourceSpecialCameraScriptSession.SceneQuery> queries=new ArrayList<>();
    private final Set<String> unported=new LinkedHashSet<>();
    private static final class Entry {
        ArenaEffect object;
        SourceSpecialCameraScriptVm.VectorValue sourcePosition,sourceForward;
        long drawCalls,submittedParticles;
        int id=-1;String path="";boolean added,ended;long initUpdate=-1,endUpdate=-1;
    }
    public SourceCinematicSceneEffects(UnitEntity actor){this.actor=new java.lang.ref.WeakReference<>(Objects.requireNonNull(actor));actorId=actor.getId();}
    private UnitEntity actor(){var value=actor.get();if(value==null||value.isRemoved())throw new IllegalStateException("cinematic scene actor removed");return value;}
    public int actorId(){return actorId;}
    @Override public SourceSpecialCameraScriptVm.VectorValue position(){
        var actor=actor();
        float units=dev.capsulearena.combat.ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
        return new SourceSpecialCameraScriptVm.VectorValue((float)-actor.getX()*units,(float)actor.getY()*units,(float)actor.getZ()*units);
    }
    @Override public SourceSpecialCameraScriptVm.VectorValue right(){
        var r=SourceSpecialCameraViewKernel.Frame.fromYaw((float)Math.toRadians(actor().getYRot())).right();
        return new SourceSpecialCameraScriptVm.VectorValue(r.x(),r.y(),r.z());
    }
    @Override public SourceSpecialCameraScriptVm.VectorValue up(){return new SourceSpecialCameraScriptVm.VectorValue(0,1,0);}
    @Override public SourceSpecialCameraScriptVm.VectorValue direction(){
        // Same explicitly scoped yaw-only CUnit scene adapter as right/up.
        // Full original affine CUnit publication remains a separate parity gate.
        var f=SourceSpecialCameraViewKernel.Frame.fromYaw((float)Math.toRadians(actor().getYRot())).forward();
        return new SourceSpecialCameraScriptVm.VectorValue(f.x(),f.y(),f.z());
    }
    @Override public void queried(SourceSpecialCameraScriptSession.SceneQuery query){queries.add(query);}
    @Override public void invoke(SourceSpecialCameraScriptSession.SceneInvocation event){
        journal.add(event);
        invocationFrames.add(new InvocationFrame(event.sourceUpdate(),event.pc(),event.api(),event.effectHandle(),position(),right(),up(),direction(),actor().getYRot()));
        var manager=ArenaEffectManager.getInstance();
        switch(event.api()) {
            case "CreateEffectObject" -> {
                if(effects.putIfAbsent(event.effectHandle(),new Entry())!=null)throw new IllegalStateException("scene effect factory reused identity");
            }
            case "Init" -> {
                var entry=require(event.effectHandle());var args=event.arguments();
                if(args.size()!=5||!(args.getFirst() instanceof String path))throw new IllegalStateException("source CEffectObject Init signature drift");
                if(entry.id>=0){unported.add("repeated-Init-native-replacement-ownership");return;}
                var pos=vector(args,1);var forward=vector(args,2);var up=vector(args,3);var scale=vector(args,4);
                var def=manager.getOrLoadEffectDef(path);
                if(def==null)throw new IllegalStateException("literal cinematic effect missing "+path);
                entry.id=manager.createEffect(def,actorId,toMinecraftPosition(pos));entry.path=path;entry.initUpdate=event.sourceUpdate();
                var effect=manager.getEffect(entry.id);
                entry.object=effect;
                entry.sourcePosition=new SourceSpecialCameraScriptVm.VectorValue(pos.x(),pos.y(),pos.z());
                entry.sourceForward=new SourceSpecialCameraScriptVm.VectorValue(forward.x(),forward.y(),forward.z());
                effect.setSourceSceneObjectOwnsExpiry(true);
                effect.setSourceAttachmentTransform(Vec3.ZERO,Vec3.ZERO,new Vec3(scale.x(),scale.y(),scale.z()));
                var basis=effectBasis(forward,up);effect.setWorldBasis(basis[0],basis[1],basis[2]);
                // Init is separate from AddGlobalObject. It does not enter a
                // model's OBS ring, inherit unit blink opacity or follow a bone.
                effect.setRenderEnabled(false);effect.initializeSourceControllerIfNeeded();
            }
            case "SetScale" -> {
                var entry=require(event.effectHandle());float scalar=scalar(event.arguments());
                // 649960 writes the SAME float to underlying+94/+98/+9C.
                // In particular literal 0 is valid; do not clamp to 1 or delete.
                // Existing CEffect world-latch rules remain in charge of when
                // this local change reaches already-born particle geometry.
                if(entry.object!=null)entry.object.setSourceAttachmentTransform(Vec3.ZERO,Vec3.ZERO,new Vec3(scalar,scalar,scalar));
            }
            case "Forward" -> {
                var entry=require(event.effectHandle());float distance=scalar(event.arguments());
                if(entry.object!=null){
                    entry.sourcePosition=dev.capsulearena.combat.SourceCinematicEffectTransform.forward(entry.sourcePosition,entry.sourceForward,distance);
                    entry.object.setPosition(toMinecraftPosition(entry.sourcePosition));
                }
            }
            case "AddGlobalObject" -> {
                var entry=require(event.effectHandle());entry.added=true;
                var effect=manager.getEffect(entry.id);if(effect!=null)effect.setRenderEnabled(true);
                if(event.arguments().size()>1)unported.add("nondefault-AddGlobalObject-scene-selector");
            }
            case "ForcedEnd" -> {
                var entry=require(event.effectHandle());var effect=entry.object;
                if(effect!=null)effect.forcedEndSourceController();
                entry.ended=true;entry.endUpdate=event.sourceUpdate();
            }
            case "DeleteEffectObject" -> {
                var entry=require(event.effectHandle());if(entry.id>=0)manager.destroyEffect(entry.id);entry.object=null;
            }
            case "AttachSpecialNode", "DatachSpecialNode" -> {
                // All viewpoints consume these separately from the replicated
                // SourceCinematicTimeline, even when there is no local camera.
            }
            default -> unported.add(event.api());
        }
    }
    private Entry require(int handle){var e=effects.get(handle);if(e==null)throw new IllegalStateException("unowned Lua effect handle "+handle);return e;}
    private static SourceSpecialCameraScriptVm.VectorValue vector(List<Object> args,int index){
        if(!(args.get(index) instanceof SourceSpecialCameraScriptVm.VectorValue v)
                ||!Float.isFinite(v.x())||!Float.isFinite(v.y())||!Float.isFinite(v.z()))throw new IllegalStateException("nonfinite/native scene vector missing");
        return v;
    }
    private static float scalar(List<Object> args){
        if(args.size()!=1||!(args.getFirst() instanceof Number value)||!Float.isFinite(value.floatValue()))throw new IllegalStateException("source CEffectObject scalar signature drift");
        return value.floatValue();
    }
    public static Vec3 toMinecraftPosition(SourceSpecialCameraScriptVm.VectorValue value){
        var p=dev.capsulearena.combat.SourceCinematicEffectTransform.position(value);return new Vec3(p.x(),p.y(),p.z());
    }
    /** BF51D0 normalizes only right=cross(up,forward). Free effects consume
     * scene rows, NOT a model's extra mesh reflection/extraY(pi). */
    public static Vec3[] effectBasis(SourceSpecialCameraScriptVm.VectorValue forward,SourceSpecialCameraScriptVm.VectorValue up){
        var basis=dev.capsulearena.combat.SourceCinematicEffectTransform.basis(forward,up);
        return java.util.Arrays.stream(basis).map(v->new Vec3(v.x(),v.y(),v.z())).toArray(Vec3[]::new);
    }
    public void finish(){
        // A canceled/removed view has no later Lua callback. Retire only its
        // owned effects via hard end; native emitter tails still expire normally.
        for(var e:effects.values())if(!e.ended){if(e.object!=null)e.object.forcedEndSourceController();e.ended=true;}
    }
    public record Snapshot(int handle,int id,String path,boolean added,boolean ended,long initUpdate,long endUpdate,
        boolean alive,boolean boneAttached,boolean resourceOwned,long forcedEnds,int particles,float scale,Vec3 ratios,Vec3 position,long drawCalls,long submittedParticles) {}
    public List<Snapshot> snapshots(){
        var out=new ArrayList<Snapshot>();var manager=ArenaEffectManager.getInstance();
        effects.forEach((h,e)->{var fx=e.object;out.add(new Snapshot(h,e.id,e.path,e.added,e.ended,e.initUpdate,e.endUpdate,manager.getEffect(e.id)!=null,
                fx!=null&&fx.isBoneAttached(),fx!=null&&fx.isSourceModelResourceOwned(),fx==null?0:fx.getSourceForcedEndCount(),fx==null?0:fx.activeParticleCount(),
                fx==null?0:fx.getScale(),fx==null?Vec3.ZERO:fx.getSourceAttachmentScale(),fx==null?Vec3.ZERO:fx.getPosition(),e.drawCalls,e.submittedParticles));});
        return List.copyOf(out);
    }
    public List<SourceSpecialCameraScriptSession.SceneInvocation> journal(){return List.copyOf(journal);}
    public List<InvocationFrame> invocationFrames(){return List.copyOf(invocationFrames);}
    public List<SourceSpecialCameraScriptSession.SceneQuery> queries(){return List.copyOf(queries);}
    public Set<String> unportedMethods(){return Set.copyOf(unported);}
    public void recordSubmission(int id,int particles){if(particles<=0)return;for(var e:effects.values())if(e.id==id){e.drawCalls++;e.submittedParticles+=particles;}}
}
