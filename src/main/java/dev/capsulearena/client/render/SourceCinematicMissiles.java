package dev.capsulearena.client.render;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.ModEntities;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.combat.*;

/**6BD420 type22 scene objects. Driven by the same replicated source-update
 * adapter as their cinematic owner, not a second wall-clock animation. */
public final class SourceCinematicMissiles {
    private SourceCinematicMissiles(){}
    public record Birth(UUID owner,long epoch,int action,int frame,int ordinal,int member){}
    public record Launch(ArenaProjectileEntity object,SourceCinematicMissileMotion.State initialState){}
    public interface Terminal {void expired(ArenaProjectileEntity object,SourceCinematicMissileMotion.State state,int expiryUpdate);}
    private static final class ObjectState {
        Birth birth;UnitEntity owner;ArenaProjectileEntity object;SourceCinematicMissileMotion.State motion;
        int lastUpdate,releaseUpdate;Terminal terminal;
        long lastGameTick;
        Vec3 origin;
    }
    private static final Map<Birth,ObjectState> OBJECTS=new LinkedHashMap<>();
    private static final SourceSceneFrameSubmission FRAME=new SourceSceneFrameSubmission();
    private static int nextSceneId=-1_000_000;
    private static Object level;
    public static Launch create(UnitEntity owner,WeaponSlot slot,Vec3 start,Vec3 end,Birth birth,int sourceUpdate,
            int rangeAdd,int ca0,int ca4,Terminal terminal){
        var mc=Minecraft.getInstance();if(mc.level==null||owner.level()!=mc.level||OBJECTS.containsKey(birth))throw new IllegalStateException("type22 scene identity drift");
        if(level!=mc.level){clear();level=mc.level;}
        var delta=end.subtract(start);double length=delta.length();var f=length==0?Vec3.ZERO:delta.scale(1/length);
        var right=new Vec3(0,1,0).cross(f);var up=f.cross(right);
        var object=ModEntities.PROJECTILE.get().create(mc.level);if(object==null)throw new IllegalStateException("type22 scene factory failed");
        int id=nextSceneId--;object.setId(id);object.configureSourceCinematicVisual(owner,slot,start,f,up);
        // Local scene creation has no network spawn packet to initialize the
        // interpolation origin. Its first draw is the muzzle, not world zero.
        object.setOldPosAndRot();mc.level.addEntity(object);
        var raw=slot.getSourceProfile();var state=new ObjectState();state.birth=birth;state.owner=owner;state.object=object;state.lastUpdate=state.releaseUpdate=sourceUpdate;state.terminal=Objects.requireNonNull(terminal);
        state.origin=start;
        // Preserve native float scene arithmetic relative to the release
        // anchor. MC's unbounded-world double translation is an explicit
        // adapter, avoiding large-coordinate float quantization of a muzzle.
        state.motion=SourceCinematicMissileMotion.launch(new SourceCinematicMissileMotion.Vector(0,0,0),sourceDirection(f),(short)raw.speedRateRaw(),(float)(length*40),rangeAdd,raw.attackStyleRaw(),raw.rangeTypeRaw(),ca0,ca4);
        state.lastGameTick=mc.level.getGameTime();
        OBJECTS.put(birth,state);return new Launch(object,state.motion);
    }
    /** Call before collecting stage entities, so a newly expired source object
     * is removed exactly once and its terminal free effect renders this frame. */
    public static void advance(){
        FRAME.beginFrame();
        var mc=Minecraft.getInstance();if(level!=mc.level){clear();level=mc.level;}
        if(mc.level==null||mc.isPaused())return;
        for(var it=OBJECTS.entrySet().iterator();it.hasNext();){
            var state=it.next().getValue();var clock=state.owner.getSourceCinematicClock();
            long gameTick=mc.level.getGameTime();
            // Native global objects outlive their caster's Lua callback. If
            // its epoch has ended, retain the existing explicit MC 3-update
            // clock adapter; never delete a still-flying terminal producer.
            int limit=!state.owner.isRemoved()&&clock!=null&&clock.epoch()==state.birth.epoch()?clock.sourceUpdate():
                    state.lastUpdate+Math.toIntExact(Math.max(0,gameTick-state.lastGameTick)*3);
            state.lastGameTick=gameTick;
            if(limit<state.lastUpdate)throw new IllegalStateException("type22 source clock reversed");
            while(state.lastUpdate<limit){
                state.lastUpdate++;var update=SourceCinematicMissileMotion.advance(state.motion);state.motion=update.state();
                state.object.advanceSourceCinematicVisual(state.origin.add(mc(state.motion.position())));
                if(update.selfMessage2()){
                    state.terminal.expired(state.object,state.motion,state.lastUpdate);
                    dev.capsulearena.client.renderer.ArenaProjectileRenderer.releaseConstructorEffect(state.object);
                    state.object.discard();it.remove();break;
                }
            }
        }
    }
    public static void recordRendered(ArenaProjectileEntity object){
        if(object.isSourceCinematicVisualOnly())FRAME.recordRendererInvocation(object.getId());
    }
    /** A 6BD420 factory runs during the owner's OBS pass, AFTER the current
     * entity list was collected. Submit unrendered owned objects this frame,
     * before effects advance, without extending their distance countdown.
     * Normal world uses the actual frustum; a cinematic pass retains its
     * existing authoritative-participant policy (which does not CPU-cull its
     * participant entities). Neither path forces counters or visible pixels. */
    public static Set<Integer> renderUnsubmitted(net.minecraft.client.Camera camera,float partial,
            net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,
            net.minecraft.client.renderer.culling.Frustum frustum,Set<Integer> participants){
        var mc=Minecraft.getInstance();if(mc.level==null||OBJECTS.isEmpty())return Set.of();
        var dispatcher=mc.getEntityRenderDispatcher();var eye=camera.getPosition();
        var drawn=new LinkedHashSet<Integer>();
        for(var state:OBJECTS.values()){
            var object=state.object;
            if(object.isRemoved()||!FRAME.needsSubmission(object.getId())
                    ||participants!=null&&!participants.contains(state.owner.getId()))continue;
            if(frustum!=null&&!dispatcher.shouldRender(object,frustum,eye.x,eye.y,eye.z))continue;
            dispatcher.render(object,
                    net.minecraft.util.Mth.lerp(partial,object.xOld,object.getX())-eye.x,
                    net.minecraft.util.Mth.lerp(partial,object.yOld,object.getY())-eye.y,
                    net.minecraft.util.Mth.lerp(partial,object.zOld,object.getZ())-eye.z,
                    net.minecraft.util.Mth.rotLerp(partial,object.yRotO,object.getYRot()),partial,
                    new com.mojang.blaze3d.vertex.PoseStack(),buffers,
                    dispatcher.getPackedLightCoords(object,partial));
            drawn.add(object.getId());
        }
        return Set.copyOf(drawn);
    }
    public static int ownedCount(UUID owner){return (int)OBJECTS.values().stream().filter(s->s.birth.owner().equals(owner)).count();}
    public static void clear(){for(var state:OBJECTS.values()){dev.capsulearena.client.renderer.ArenaProjectileRenderer.releaseConstructorEffect(state.object);state.object.discard();}OBJECTS.clear();FRAME.clear();level=null;}
    private static SourceCinematicMissileMotion.Vector sourceDirection(Vec3 p){return new SourceCinematicMissileMotion.Vector((float)-p.x,(float)p.y,(float)p.z);}
    private static Vec3 mc(SourceCinematicMissileMotion.Vector p){return new Vec3(-p.x()/40.0,p.y()/40.0,p.z()/40.0);}
}
