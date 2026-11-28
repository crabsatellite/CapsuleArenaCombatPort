package dev.capsulearena.client.hud;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.combat.*;
import dev.capsulearena.network.HitWordPayload;
import org.lwjgl.opengl.*;
import java.util.*;

/** Native type-5 bitmap objects; no MC font, particles, fixed screen position or invented TTL. */
public final class ArenaHitWordRenderer {
    private static final float UNITS=dev.capsulearena.movement.ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    private static final List<Word> WORDS=new ArrayList<>();
    private static long births,draws;
    public record Draw(int gridId,Vec3 position,float scale,float alpha,int sourceUpdates,int ownerId,int targetId,int weaponPowerRaw,long wordSerial){}
    public record WordState(long wordSerial,int gridId,int ownerId,int targetId,int weaponPowerRaw,SourceHitWord.Pose pose){}
    private static List<Draw> lastDraws=List.of();
    public interface Observer{void beforeDraw(List<Integer> ids);void afterDraw();
        default void beforeDrawCurrent(List<Draw> current){beforeDraw(current.stream().map(Draw::gridId).toList());}
        default void beforeWordDraw(Draw draw){} default void afterWordDraw(){}}
    private static Observer observer;
    public static void setObserver(Observer value){observer=value;}
    private static final class Word {
        final SourceHitWordRegistry.Profile profile;final Vec3 origin;final SourceHitWord.Motion motion;
        final int ownerId,targetId,weaponPowerRaw;
        final long serial;
        final SourceHitWord.FrameHistory history;
        Word(SourceHitWordRegistry.Profile p,Vec3 point,float scale,int owner,int target,int power,long serial){profile=p;origin=point;ownerId=owner;targetId=target;weaponPowerRaw=power;this.serial=serial;motion=new SourceHitWord.Motion(p.animationType(),scale);history=new SourceHitWord.FrameHistory(motion);}
    }
    private ArenaHitWordRenderer(){}
    public static void receive(HitWordPayload p){
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null)return;
        if(!dev.capsulearena.client.ActorContactPresentation.admit(p.contactKey(),ActorContactPresentationLedger.Channel.WORD))return;
        var camera=mc.gameRenderer.getMainCamera();
        float fov=ArenaCameraController.fov(0);
        // Native99A belongs to the word producer, not whichever tracking viewer
        // happens to be scoped when another unit's shield breaks.
        float scale=SourceHitWord.scaleWithOverride(p.weaponPowerRaw(),camera.getPosition().distanceTo(p.position())*UNITS,fov,p.sourceScoped(),p.scaleOverride());
        WORDS.add(new Word(SourceHitWordRegistry.get(p.gridId()),p.position(),scale,p.ownerId(),p.targetId(),p.weaponPowerRaw(),++births));
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaRangedMultiClientTest.observeReceivedWord(p);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaActorPacketClientTrace.receivedWord(p);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaContactAudioClientTest.observeReceivedWord(p);
    }
    /** Three original updates per unpaused MC tick, independent of cinematic visibility. */
    public static void tick(){
        var mc=Minecraft.getInstance();if(mc.level==null){clear();return;}if(mc.isPaused())return;
        // Keep the last alive subframes until this tick has been rendered.
        // Removing immediately after update3 drops update1/2 of the final tick.
        WORDS.removeIf(w->w.history.terminal());
        for(var w:WORDS){
                float rx=0,ry=0;
                if(w.motion.sourceUpdates()==0&&w.profile.animationType()!=3){
                    // Explicit client visual-stream adapter: shared within this viewer;
                    // original reseed/cross-consumer ordering remains separately open.
                    UUID session=mc.player.getUUID();
                    int a=SourceCrtRandomStreams.next(session,SourceCrtRandomStreams.Consumer.HIT_WORD_OFFSET).roll().rawValue();
                    int b=SourceCrtRandomStreams.next(session,SourceCrtRandomStreams.Consumer.HIT_WORD_OFFSET).roll().rawValue();
                    rx=w.profile.animationType()==2?-40+80f*a/32767f:-10+20f*a/32767f;
                    ry=w.profile.animationType()==2?-10+50f*b/32767f:-10+20f*b/32767f;
                }
                w.history.advance(rx,ry);
                if(Boolean.getBoolean("capsulearena.tests.enabled")&&dev.capsulearena.test.ArenaContactAudioClientTest.REJECTED_SCENARIO.equals(
                        System.getProperty(dev.capsulearena.test.ArenaScenarioTests.SCENARIOS_PROP,"")))
                    dev.capsulearena.test.ArenaContactAudioClientTest.observeWordLifecycle(
                            new WordState(w.serial,w.profile.id(),w.ownerId,w.targetId,w.weaponPowerRaw,w.motion.pose()));
        }
    }
    public static void clear(){WORDS.clear();lastDraws=List.of();}
    public static int activeCount(){return WORDS.size();}
    public static long birthCount(){return births;}
    public static long drawCount(){return draws;}
    public static List<Draw> lastDraws(){return lastDraws;}
    /** Read-only states including the terminal source update retained for rendering. */
    public static List<WordState> stateSnapshot(){return WORDS.stream().map(w->new WordState(w.serial,w.profile.id(),w.ownerId,w.targetId,w.weaponPowerRaw,w.motion.pose())).toList();}
    public static void render(RenderLevelStageEvent event){
        renderPass(event.getCamera(),event.getPartialTick().getGameTimeDeltaPartialTick(false),null);
    }
    public static void renderCinematic(net.minecraft.client.Camera camera,float partial,Set<Integer> participants){
        renderPass(camera,partial,participants);
    }
    private static void renderPass(net.minecraft.client.Camera camera,float pt,Set<Integer> participants){
        var mc=Minecraft.getInstance();if(WORDS.isEmpty()){lastDraws=List.of();return;}
        var shader=ArenaShaders.sourceUiShader();if(shader==null)throw new IllegalStateException("native word shader missing");
        var visible=WORDS.stream().filter(w->participants==null||SourceHitWord.cinematicEligible(participants,w.ownerId,w.targetId)).toList();
        if(visible.isEmpty()){lastDraws=List.of();return;}
        if(observer!=null){
            var current=new ArrayList<Draw>();for(var w:visible){var s=w.history.sample(pt);if(!s.alive())continue;
                var offset=SourceHitWord.minecraftOffset(s.xRaw(),s.yRaw());
                current.add(new Draw(w.profile.id(),w.origin.add(offset.x(),offset.y(),offset.z()),s.scale(),s.alpha(),s.sourceUpdates(),w.ownerId,w.targetId,w.weaponPowerRaw,w.serial));}
            observer.beforeDrawCurrent(List.copyOf(current));
        }
        Vec3 right=new Vec3(new org.joml.Vector3f(1,0,0).rotate(camera.rotation()));
        Vec3 up=new Vec3(new org.joml.Vector3f(0,1,0).rotate(camera.rotation()));
        boolean blend=GL11.glIsEnabled(GL11.GL_BLEND),depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST),cull=GL11.glIsEnabled(GL11.GL_CULL_FACE),write=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int sr=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),dr=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),sa=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),da=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        var oldShader=RenderSystem.getShader();int oldTexture=RenderSystem.getShaderTexture(0);float[] oldColor=RenderSystem.getShaderColor().clone();
        float oldRef=Objects.requireNonNull(shader.getUniform("AlphaRef")).getFloatBuffer().get(0);List<Draw> observed=new ArrayList<>();
        int activeTexture=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE),program=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);int boundTexture=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try{
            RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.enableDepthTest();RenderSystem.depthMask(false);RenderSystem.disableCull();
            RenderSystem.setShader(()->dev.capsulearena.client.compat.ShaderPackCompat.world(ArenaShaders.sourceUiShader(),DefaultVertexFormat.POSITION_TEX_COLOR));
            RenderSystem.setShaderColor(1,1,1,1);shader.safeGetUniform("AlphaRef").set(0f);
            for(var w:visible){
                var sample=w.history.sample(pt);if(!sample.alive())continue;
                float scale=sample.scale(),alpha=sample.alpha();var offset=SourceHitWord.minecraftOffset(sample.xRaw(),sample.yRaw());
                Vec3 world=w.origin.add(offset.x(),offset.y(),offset.z());
                Vec3 center=world.subtract(camera.getPosition());var p=w.profile;
                Vec3 x=right.scale(p.widthRaw()*.5*scale/UNITS),y=up.scale(p.heightRaw()*.5*scale/UNITS);
                Vec3[] corners={center.subtract(x).add(y),center.subtract(x).subtract(y),center.add(x).subtract(y),center.add(x).add(y)};
                float u0=(float)p.x()/p.textureWidth(),u1=(float)(p.x()+p.widthPixels())/p.textureWidth();
                float v0=(float)p.y()/p.textureHeight(),v1=(float)(p.y()+p.heightPixels())/p.textureHeight();
                RenderSystem.setShaderTexture(0,ResourceLocation.parse(p.texture()));
                var buffer=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX_COLOR);
                int color=(Math.clamp(Math.round(alpha*255),0,255)<<24)|0xFFFFFF;
                for(int i=0;i<4;i++){var v=corners[i];buffer.addVertex((float)v.x,(float)v.y,(float)v.z).setUv(i<2?u0:u1,i==0||i==3?v0:v1).setColor(color);}
                var draw=new Draw(p.id(),world,scale,alpha,sample.sourceUpdates(),w.ownerId,w.targetId,w.weaponPowerRaw,w.serial);
                if(observer!=null)observer.beforeWordDraw(draw);
                BufferUploader.drawWithShader(buffer.buildOrThrow());observed.add(draw);draws++;
                if(observer!=null)observer.afterWordDraw();
            }
            lastDraws=List.copyOf(observed);
            if(observer!=null)observer.afterDraw();
        }finally{
            shader.safeGetUniform("AlphaRef").set(oldRef);RenderSystem.setShader(()->oldShader);RenderSystem.setShaderTexture(0,oldTexture);RenderSystem.setShaderColor(oldColor[0],oldColor[1],oldColor[2],oldColor[3]);
            RenderSystem.blendFuncSeparate(sr,dr,sa,da);if(blend)RenderSystem.enableBlend();else RenderSystem.disableBlend();if(depth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();RenderSystem.depthMask(write);if(cull)RenderSystem.enableCull();else RenderSystem.disableCull();
            RenderSystem.bindTexture(boundTexture);RenderSystem.activeTexture(activeTexture);GL20.glUseProgram(program);
        }
    }
}
