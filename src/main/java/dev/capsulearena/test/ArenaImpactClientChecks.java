package dev.capsulearena.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.vfx.ArenaEffect;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/** Natural-hit effect-only framebuffer deltas in the production particle pass.
 * No imposed particles, vanilla substitutes, hide flags or extra render call. */
public final class ArenaImpactClientChecks {
    private static boolean enabled, closed;
    private static Path output;
    private static NativeImage before;
    private static JsonObject pending;
    private static final JsonArray frames=new JsonArray();
    private static final Set<Integer> effects=new HashSet<>();
    private static final Set<Long> positiveTicks=new HashSet<>();
    private static final Set<Integer> positiveEffects=new HashSet<>();
    private static final List<JsonObject> artifacts=new ArrayList<>();
    private static int errors;
    private static long sampledWorldFrame=-1;
    private static int selectedEffect=-1,selectedEmitter=-1;
    private static int selectionCursor;
    private static int requiredEffects;
    private static boolean constructor;
    private static final java.util.Map<Integer,ArenaEffect> constructorControllers=new java.util.LinkedHashMap<>();
    private ArenaImpactClientChecks() {}

    public static void reset(String suffix) {
        if(before!=null)before.close();before=null;pending=null;
        constructor=suffix.startsWith("constructor_fx_");
        enabled=suffix.startsWith("impact_")||constructor;closed=false;output=null;errors=0;
        sampledWorldFrame=-1;
        selectedEffect=selectedEmitter=-1;selectionCursor=0;
        requiredEffects=suffix.equals("constructor_fx_explicit")?0:suffix.equals("impact_rapid")?3:1;
        constructorControllers.clear();
        frames.asList().clear();effects.clear();positiveEffects.clear();positiveTicks.clear();artifacts.clear();
    }
    public static void setOutput(Path path) {output=path;}

    public static void prepareFrame(dev.capsulearena.vfx.ArenaParticleDrawPlan plan) {
        selectedEffect=selectedEmitter=-1;
        if(!enabled||closed||output==null||frames.size()>=32)return;
        var mc=Minecraft.getInstance();
        if(mc.player==null||!(mc.player.getVehicle() instanceof UnitEntity owner))return;
        var liveIds=new HashSet<Integer>(effects);
        mc.level.getEntitiesOfClass(ArenaProjectileEntity.class,owner.getBoundingBox().inflate(80),p->p.getOwner()==owner)
                .forEach(p->{
                    int id=constructor?dev.capsulearena.client.renderer.ArenaProjectileRenderer.sourceConstructorEffectId(p.getId())
                            :(p.getImpactTargetId()>=0||p.isSourceMultiFactory())?p.getClientImpactEffectId():-1;
                    if(id>=0)liveIds.add(id);
                });
        var choices=new java.util.LinkedHashMap<Integer,dev.capsulearena.vfx.ArenaParticleDrawPlan.Batch>();
        for(var batch:plan.batches())if(liveIds.contains(batch.effect().effectId))
            choices.putIfAbsent(batch.effect().effectId,batch);
        if(choices.isEmpty())return;
        var list=new ArrayList<>(choices.values());
        var batch=list.get(selectionCursor++%list.size());
        selectedEffect=batch.effect().effectId;selectedEmitter=batch.emitterIndex();
    }

    public static void beforeBatch(ArenaEffect effect,int emitterIndex) {
        if(!enabled||closed||before!=null||frames.size()>=32||output==null)return;
        if(effect.effectId!=selectedEffect||emitterIndex!=selectedEmitter)return;
        var mc=Minecraft.getInstance();
        if(mc.player==null||!(mc.player.getVehicle() instanceof UnitEntity owner))return;
        var projectile=mc.level.getEntitiesOfClass(ArenaProjectileEntity.class,owner.getBoundingBox().inflate(80),
                p->p.getOwner()==owner&&(constructor
                        ?dev.capsulearena.client.renderer.ArenaProjectileRenderer.sourceConstructorEffectId(p.getId())==effect.effectId
                        :(p.getImpactTargetId()>=0||p.isSourceMultiFactory())&&p.getClientImpactEffectId()==effect.effectId))
                .stream().findFirst().orElse(null);
        if(projectile==null&&!effects.contains(effect.effectId))return;
        long frame=dev.capsulearena.client.camera.ArenaCameraController.appliedFrames();
        // Multiple emitters/contacts in one frame must not each encode two
        // 1080p images and starve the render clock being observed. Sample one
        // actual batch per frame; retain the same three-distinct-tick gate.
        if(frame==sampledWorldFrame)return;
        sampledWorldFrame=frame;
        effects.add(effect.effectId);
        if(constructor)constructorControllers.putIfAbsent(effect.effectId,effect);
        try {
            before=Screenshot.takeScreenshot(mc.getMainRenderTarget());
            pending=new JsonObject();pending.addProperty("effectId",effect.effectId);
            pending.addProperty("emitterIndex",emitterIndex);pending.addProperty("effectPath",effect.def.sourcePath);
            pending.addProperty("tick",mc.level.getGameTime());pending.addProperty("effectSeconds",effect.getElapsedTime());
            pending.add("position",vector(effect.getPosition()));pending.add("sourceScale",vector(effect.getSourceAttachmentScale()));
            if(constructor) {
                pending.addProperty("constructorController",true);
                pending.addProperty("boneAttached",effect.isBoneAttached());
                pending.addProperty("stopped",effect.isStopped());
                pending.addProperty("actualParentScale",effect.getScale());
                var emitter=effect.getEmitters().get(emitterIndex);
                pending.addProperty("effectMode39",effect.def.trailerFlag39);
                pending.addProperty("sourceOpacity",effect.getSourceOpacity());
                pending.addProperty("coordinateSystem",emitter.def.coordinateSystem.value);
                pending.addProperty("facingDirection",emitter.def.facingDirection.value);
                pending.addProperty("drawStyle",emitter.def.drawStyle.name());
                pending.addProperty("liveParticles",emitter.getActiveCount());
            }
            if(projectile!=null) {
                pending.addProperty("projectileId",projectile.getId());pending.addProperty("targetId",projectile.getImpactTargetId());
                pending.addProperty("weapon",projectile.getSourceWeaponId());pending.addProperty("traceSequence",projectile.getSourceTraceSequence());
                pending.add("traceStart",vector(projectile.getSourceTraceStart()));pending.add("contact",vector(projectile.getSourceTraceEnd()));
            }
        } catch(Exception e){errors++;if(before!=null)before.close();before=null;pending=null;}
    }
    public static boolean needsQuadObservation() {
        return constructor && pending != null && !pending.has("actualQuad");
    }

    /** Read exactly the first quad submitted by the production renderer. */
    public static void observeConstructorQuad(ArenaEffect effect,dev.capsulearena.vfx.ArenaLiveParticle particle,
            dev.capsulearena.vfx.SourceSpriteRenderAdapter.Vertex[] quad) {
        if(!constructor||pending==null||effect.effectId!=selectedEffect||pending.has("actualQuad"))return;
        var vertices=new JsonArray();
        for(var v:quad){var row=new JsonObject();row.add("worldPosition",vector(v.position()));
            row.addProperty("argb",Integer.toUnsignedString(v.argb()));vertices.add(row);}
        pending.add("actualQuad",vertices);
        pending.addProperty("age",particle.age);pending.addProperty("lifetime",particle.lifetime);
        pending.addProperty("particleAlpha",particle.colorA);
        pending.add("particlePositionAlias",vector(new net.minecraft.world.phys.Vec3(particle.posX,particle.posY,particle.posZ)));
    }
    public static void afterBatch() {
        if(before==null)return;
        var previous=before;before=null;var row=pending;pending=null;
        try(previous;var after=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            if(previous.getWidth()!=after.getWidth()||previous.getHeight()!=after.getHeight())throw new IllegalStateException("framebuffer resized within draw");
            int changed=0,minX=after.getWidth(),minY=after.getHeight(),maxX=-1,maxY=-1;
            for(int y=0;y<after.getHeight();y++)for(int x=0;x<after.getWidth();x++)if(previous.getPixelRGBA(x,y)!=after.getPixelRGBA(x,y)) {
                changed++;minX=Math.min(minX,x);minY=Math.min(minY,y);maxX=Math.max(maxX,x);maxY=Math.max(maxY,y);
            }
            row.addProperty("changedPixels",changed);
            row.addProperty("minX",changed==0?0:minX);row.addProperty("minY",changed==0?0:minY);
            row.addProperty("maxX",changed==0?0:maxX);row.addProperty("maxY",changed==0?0:maxY);
            String stem=String.format("impact-%03d",frames.size());
            for(String phase:List.of("before","after")) {
                Path path=output.resolve(stem+"-"+phase+".png");
                (phase.equals("before")?previous:after).writeToFile(path);
                String relative=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize()
                        .relativize(path).toString().replace('\\','/');
                String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
                row.addProperty(phase,relative);row.addProperty(phase+"Sha256",hash);
                var artifact=new JsonObject();artifact.addProperty("path",relative);artifact.addProperty("sha256",hash);artifacts.add(artifact);
            }
            if(changed>0){positiveTicks.add(row.get("tick").getAsLong());positiveEffects.add(row.get("effectId").getAsInt());}frames.add(row);
        }catch(Exception e){errors++;}
    }
    public static boolean observedPixels(){return requiredEffects==0?effects.isEmpty():positiveTicks.size()>=3&&positiveEffects.size()>=requiredEffects;}
    public static boolean constructorLifecyclePassed() {
        if(!constructor)return true;
        if(requiredEffects==0)return constructorControllers.isEmpty();
        return constructorControllers.size()==1&&constructorControllers.values().stream().allMatch(e->
                    e.isStopped()&&!e.isBoneAttached()&&e.getSourceForcedRestoreCount()==0&&e.getSourceExplicitResetCount()==0)
                // Current literal0435 lacks tale_01: allocation still exists,
                // BEFAB0 bind is a no-op, and only the terminal free scene draws.
                &&frames.asList().stream().noneMatch(v->v.getAsJsonObject().get("boneAttached").getAsBoolean());
    }
    public static JsonObject finish() {
        closed=true;if(before!=null)before.close();before=null;
        var result=new JsonObject();result.addProperty("required",enabled);
        result.addProperty("passed",!enabled||errors==0&&observedPixels()&&constructorLifecyclePassed());
        result.addProperty("constructorLifecyclePassed",constructorLifecyclePassed());
        result.addProperty("errors",errors);result.addProperty("positiveDistinctTicks",positiveTicks.size());
        result.addProperty("naturalContactEffects",effects.size());result.add("frames",frames.deepCopy());
        result.addProperty("positiveDistinctEffects",positiveEffects.size());result.addProperty("requiredDistinctEffects",requiredEffects);
        result.addProperty("scope",constructor?"natural CMissile constructor 0121/bind/stop/detach and production-emitter framebuffer; not original pixels"
                :"natural-C2S/S2C-contact-ZFX-production-emitter-framebuffer-contribution; not-original-pixel-parity");
        return result;
    }
    public static List<JsonObject> artifacts(){return List.copyOf(artifacts);}
    private static JsonArray vector(net.minecraft.world.phys.Vec3 value){var v=new JsonArray();v.add(value.x);v.add(value.y);v.add(value.z);return v;}
}
