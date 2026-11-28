package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.ModEntities;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectManager;
import dev.capsulearena.vfx.ArenaEffectRenderer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Real integrated-server stealth -> model renderer -> attached ZFX -> framebuffer. */
public final class ArenaBareMetalEffectOpacityTest {
    public static final String SCENARIO="runtime_render_effect_opacity";
    private static volatile int targetId=-1;
    private static volatile String serverFailure="";
    private static int ticks,effectId=-1,visibleStrong,hiddenFrames,restoredStrong,alliedStrong,skillAlliedStrong,skillEnemyStrong;
    private static long worldFrame;
    private static String attachmentBone="";
    private static boolean requested,active,finished;
    private static String phase="visible",failure="";
    private static float beforeElapsed,hiddenElapsed=Float.NaN;
    private static NativeImage before;
    private static Path directory;
    private static UUID fixturePlayer;
    private static String ownedTeam="",previousTeam="";
    private static boolean cleanupRequested;
    private static volatile boolean cleanupComplete;
    private static int cleanupStartedTick;
    private static final List<Frame> frames=new ArrayList<>();
    private ArenaBareMetalEffectOpacityTest(){}
    public static void resetForBatch(){
        if(before!=null){before.close();before=null;}
        targetId=-1;serverFailure="";ticks=0;effectId=-1;visibleStrong=0;hiddenFrames=0;restoredStrong=0;
        worldFrame=0;attachmentBone="";requested=false;active=false;finished=false;phase="visible";failure="";
        beforeElapsed=0;hiddenElapsed=Float.NaN;directory=null;frames.clear();
        alliedStrong=skillAlliedStrong=skillEnemyStrong=0;fixturePlayer=null;ownedTeam=previousTeam="";
        cleanupRequested=cleanupComplete=false;cleanupStartedTick=0;
    }
    private static Path project(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,"."));}
    private static UnitEntity target(){var level=Minecraft.getInstance().level;return level!=null&&level.getEntity(targetId) instanceof UnitEntity g?g:null;}
    private static ArenaEffect effect(){return ArenaEffectManager.getInstance().getEffect(effectId);}
    public static Integer tick(){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.getSingleplayerServer()==null)return null;
        ticks++;
        if(!requested&&ticks>=20){
            requested=true;UUID playerId=mc.player.getUUID();fixturePlayer=playerId;var server=mc.getSingleplayerServer();
            server.execute(()->{
                var player=server.getPlayerList().getPlayer(playerId);if(player==null){serverFailure="test player unavailable";return;}
                player.stopRiding();var level=player.serverLevel();
                double viewerX=player.getX()+32,viewerZ=player.getZ()+32;
                int viewerY=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,(int)Math.floor(viewerX),(int)Math.floor(viewerZ));
                // Leave the previous fixture's mounted model behind; no Windows
                // input or deletion of other scene objects is needed.
                player.connection.teleport(viewerX,viewerY,viewerZ,0,0);
                var g=ModEntities.UNIT_ENTITY.get().create(level);
                if(g==null){serverFailure="registered unit factory failed";return;}
                double x=viewerX,z=viewerZ+8;int y=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,(int)Math.floor(x),(int)Math.floor(z));
                g.setUnitId("17026");g.setNoAi(true);g.setInvulnerable(true);g.addTag("arena_bare_metal_fixture");g.setPos(x,y,z);g.setOnGround(true);g.xo=x;g.yo=y;g.zo=z;
                level.addFreshEntity(g);targetId=g.getId();
            });
        }
        var target=target();
        if(!cleanupRequested&&target!=null&&mc.player.getVehicle()==null){
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            Vec3 d=target.position().add(0,target.getBbHeight()*.5,0).subtract(mc.player.getEyePosition());
            mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));
            mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));
            if(effectId<0){
                // The renderer's first unit transition deliberately clears all
                // entity-scoped VFX. Wait for that real render boundary before
                // installing the tracked fixture, otherwise client-tick order can
                // create and delete it in the same frame.
                if(!Float.isFinite(UnitMeshRenderer.lastRenderedStealthAlpha(targetId))
                        || !Float.isFinite(UnitMeshRenderer.lastRenderedDistanceOpacityEc(targetId)))return null;
                if(Math.abs(UnitMeshRenderer.lastRenderedDistanceOpacityEc(targetId)-1.0f)>1.0e-6f){
                    failure="near battle fixture must consume CModel+0xEC unity before stealth toggles";
                    return finish();
                }
                var definition=target.getUnitDefinition();
                if(definition==null)return null;
                var model=dev.capsulearena.client.model.ArenaModelManager.getModel(definition.getModelLocation());
                if(model==null||model.getAllBones().isEmpty())return null;
                attachmentBone=model.getAllBones().getFirst().name;
                if(attachmentBone.isBlank()||definition.isSourceGlobalWeaponLightNode(attachmentBone)){failure="fixture needs a real non-weapon-light root node";return finish();}
                var manager=ArenaEffectManager.getInstance();var def=manager.getOrLoadEffectDef("Fxrs\\0020.zfx");
                if(def==null){failure="source 0020 unavailable";return finish();}
                // Blank node is an existing wildcard selector and may reuse the
                // model's dormant BS effect. Use the actual named root instead.
                effectId=MechVfx.attachObsEffect(target,def,"Fxrs\\0020.zfx",attachmentBone,false,true);
                try{directory=project().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/effect-opacity-")+UUID.randomUUID());Files.createDirectories(directory);}
                catch(Exception e){failure="capture directory: "+e.getMessage();return finish();}
                active=true;
            }
        }
        if(!serverFailure.isBlank())failure=serverFailure;
        if(!failure.isBlank()||restoredStrong>=8||ticks>600)return finish();
        return null;
    }
    /** After actual entity rendering, before the production effect queue advances. */
    public static void beforeFrame(){
        if(!active)return;var effect=effect();var target=target();
        worldFrame++;
        if(effect==null||target==null){failure="source entity/effect identity disappeared";return;}
        // Explicit deterministic fixture position; ownership still comes from MechVfx.
        effect.setPosition(target.position().add(0,target.getBbHeight()*.5,0));
        beforeElapsed=effect.getElapsedTime();
    }
    public static void beforeRender(){if(active&&before==null)before=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());}
    public static void render(Camera camera,float partialTick){if(active&&effect()!=null)ArenaEffectRenderer.render(List.of(effect()),camera,partialTick);}
    public static void afterRender(){
        if(!active||before==null)return;NativeImage captured=before;before=null;
        var effect=effect();var target=target();if(effect==null||target==null){captured.close();failure="tracked source disappeared";return;}
        try(captured;NativeImage after=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            if(frames.size()>=360){failure="opacity capture window exhausted";return;}
            int w=after.getWidth(),h=after.getHeight(),changed=0,minX=w,minY=h,maxX=-1,maxY=-1;
            if(w!=captured.getWidth()||h!=captured.getHeight()){failure="framebuffer resize";return;}
            int n=frames.size();String stem=String.format("frame-%03d",n);
            Path bp=directory.resolve(stem+"-before.png"),ap=directory.resolve(stem+"-after.png"),dp=directory.resolve(stem+"-diff.png");
            try(NativeImage diff=new NativeImage(w,h,true)){
                for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                    boolean different=captured.getPixelRGBA(x,y)!=after.getPixelRGBA(x,y);diff.setPixelRGBA(x,y,different?0xffffffff:0xff000000);
                    if(different){changed++;minX=Math.min(minX,x);minY=Math.min(minY,y);maxX=Math.max(maxX,x);maxY=Math.max(maxY,y);}
                }
                captured.writeToFile(bp);after.writeToFile(ap);diff.writeToFile(dp);
            }
            float modelAlpha=UnitMeshRenderer.lastRenderedStealthAlpha(targetId),sourceAlpha=effect.getSourceOpacity();
            float targetAlpha=UnitMeshRenderer.lastRenderedStealthTargetAlpha(targetId);
            float elapsed=effect.getElapsedTime();boolean stealth=target.getSourceStealthState().active(),queued=effect.wasSourceRenderQueueEntered();
            String producer=target.getSourceStealthState().producer().name();
            boolean friendly=target.isAlliedTo(Minecraft.getInstance().player);
            if(!Float.isFinite(modelAlpha)||Math.abs(modelAlpha-sourceAlpha)>1e-5f)failure="actual model opacity did not reach attached source effect";
            if(phase.equals("hiding")&&stealth&&modelAlpha==0&&sourceAlpha==0&&!queued){phase="hidden";hiddenElapsed=beforeElapsed;}
            if(phase.equals("showing")&&!stealth&&modelAlpha>=.99999f)phase="restored";
            if(phase.equals("allying")&&friendly&&producer.equals("CUSTOM_FEATURE_18")&&modelAlpha==.2f)phase="allied";
            if(phase.equals("switching")&&friendly&&producer.equals("FEATURE_35_UNIT_SKILL")&&modelAlpha==.2f)phase="skill-allied";
            if(phase.equals("unallying")&&!friendly&&producer.equals("FEATURE_35_UNIT_SKILL")&&modelAlpha==.1f)phase="skill-enemy";
            if(phase.equals("hidden")){
                hiddenFrames++;
                if(changed!=0||queued||elapsed!=beforeElapsed||elapsed!=hiddenElapsed)failure="invisible source effect drew or advanced while queue should be paused";
            }
            if(phase.equals("visible")&&modelAlpha==1&&changed>=8)visibleStrong++;
            if(phase.equals("restored")&&changed>=8&&elapsed>hiddenElapsed)restoredStrong++;
            if(phase.equals("allied")&&changed>=8&&queued&&elapsed>beforeElapsed)alliedStrong++;
            if(phase.equals("skill-allied")&&changed>=8&&queued&&elapsed>beforeElapsed)skillAlliedStrong++;
            if(phase.equals("skill-enemy")&&changed>=8&&queued&&elapsed>beforeElapsed)skillEnemyStrong++;
            frames.add(new Frame(n,phase,worldFrame,modelAlpha,sourceAlpha,stealth,queued,
                    beforeElapsed,elapsed,effect.activeParticleCount(),w,h,changed,changed==0?0:minX,changed==0?0:minY,changed==0?0:maxX-minX+1,changed==0?0:maxY-minY+1,
                    relative(bp),relative(ap),relative(dp),hash(bp),hash(ap),hash(dp),producer,friendly,targetAlpha,target.tickCount));
            if(phase.equals("visible")&&visibleStrong>=8){phase="hiding";setStealth(true);}
            if(phase.equals("hidden")&&hiddenFrames>=8){phase="allying";setAlliance(true);}
            if(phase.equals("allied")&&alliedStrong>=8){phase="switching";setUnitSkill(true);}
            if(phase.equals("skill-allied")&&skillAlliedStrong>=8){phase="unallying";setAlliance(false);}
            if(phase.equals("skill-enemy")&&skillEnemyStrong>=8){phase="showing";setUnitSkill(false);}
        }catch(Exception e){failure="opacity framebuffer capture: "+e.getMessage();}
    }
    private static void setStealth(boolean enabled){
        var server=Minecraft.getInstance().getSingleplayerServer();if(server==null){failure="integrated server missing";return;}
        server.execute(()->{if(server.overworld().getEntity(targetId) instanceof UnitEntity g){if(!g.setSourceCustomMovementLoadout(enabled?List.of(30066):List.of()))serverFailure="source loadout 30066 rejected";}else serverFailure="server opacity target missing";});
    }
    private static void setUnitSkill(boolean enabled){
        var server=Minecraft.getInstance().getSingleplayerServer();
        if(server==null){failure="integrated server missing";return;}
        server.execute(()->{if(server.overworld().getEntity(targetId) instanceof UnitEntity g){
            if(!g.setSourceCustomMovementLoadout(List.of()))serverFailure="clear custom stealth rejected";
            g.setHealth(g.getMaxHealth()*(enabled?.45f:1));
            // Fixture activation is explicit. Low HP/reference alone is not
            // Feature35; disabling must release the actual CSkill latch.
            g.setSourceSpForTest(enabled?20000:0);
        }else serverFailure="server opacity target missing";});
    }
    private static void restoreTeam(net.minecraft.server.MinecraftServer server){
        var scoreboard=server.getScoreboard();var player=server.getPlayerList().getPlayer(fixturePlayer);
        if(!ownedTeam.isBlank()){
            var team=scoreboard.getPlayerTeam(ownedTeam);if(team!=null)scoreboard.removePlayerTeam(team);
            ownedTeam="";
            if(player!=null&&!previousTeam.isBlank()){
                var original=scoreboard.getPlayerTeam(previousTeam);
                if(original==null)throw new IllegalStateException("pre-existing fixture player team disappeared");
                scoreboard.addPlayerToTeam(player.getScoreboardName(),original);
            }
        }
    }
    private static void setAlliance(boolean enabled){
        var server=Minecraft.getInstance().getSingleplayerServer();if(server==null){failure="integrated server missing";return;}
        server.execute(()->{try{
            var player=server.getPlayerList().getPlayer(fixturePlayer);
            if(player==null||!(server.overworld().getEntity(targetId) instanceof UnitEntity g))throw new IllegalStateException("alliance fixture unavailable");
            if(enabled){
                previousTeam=player.getTeam()==null?"":player.getTeam().getName();
                ownedTeam="sgo_"+UUID.randomUUID().toString().substring(0,8);
                var team=server.getScoreboard().addPlayerTeam(ownedTeam);
                server.getScoreboard().addPlayerToTeam(player.getScoreboardName(),team);
                server.getScoreboard().addPlayerToTeam(g.getScoreboardName(),team);
            }else restoreTeam(server);
        }catch(Exception e){serverFailure="owned alliance: "+e.getMessage();}});
    }
    private static String relative(Path path){return project().toAbsolutePath().normalize().relativize(path.toAbsolutePath().normalize()).toString().replace('\\','/');}
    private static String hash(Path path)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));}
    private static Integer finish(){
        if(finished)return failure.isBlank()?0:1;active=false;
        if(!cleanupRequested){
            cleanupRequested=true;cleanupStartedTick=ticks;
            if(before!=null){before.close();before=null;}
            if(effectId>=0)ArenaEffectManager.getInstance().destroyEffect(effectId);
            var server=Minecraft.getInstance().getSingleplayerServer();
            if(server==null)throw new IllegalStateException("opacity cleanup lost integrated server");
            server.execute(()->{try{
                restoreTeam(server);var entity=server.overworld().getEntity(targetId);if(entity!=null)entity.discard();
                cleanupComplete=true;
            }catch(Exception e){serverFailure="opacity cleanup failed: "+e.getMessage();}});
            return null;
        }
        if(!cleanupComplete){
            if(ticks-cleanupStartedTick>80||!serverFailure.isBlank())throw new IllegalStateException("opacity cleanup did not restore owned team/entity: "+serverFailure);
            return null;
        }
        finished=true;
        if(failure.isBlank()&&(visibleStrong<8||hiddenFrames<8||restoredStrong<8||alliedStrong<8||skillAlliedStrong<8||skillEnemyStrong<8))failure="incomplete visible/hidden/allied/skill/restored framebuffer coverage";
        var result=new Result(2,SCENARIO,Instant.now().toString(),failure.isBlank(),failure,"0020",attachmentBone,targetId,effectId,visibleStrong,hiddenFrames,restoredStrong,List.copyOf(frames),alliedStrong,skillAlliedStrong,skillEnemyStrong,cleanupComplete,System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
        try{Files.writeString(project().resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"effect-opacity-client.json")),new GsonBuilder().setPrettyPrinting().create().toJson(result)+"\n");}
        catch(Exception e){failure="cannot persist opacity capture: "+e.getMessage();}
        CapsuleArena.LOGGER.info("[Arena effect opacity client] visible={} hidden={} restored={} frames={} passed={} failure={}",visibleStrong,hiddenFrames,restoredStrong,frames.size(),failure.isBlank(),failure);
        return failure.isBlank()?0:1;
    }
    public record Frame(int captureIndex,String phase,long worldRenderFrame,float modelOpacity,float effectOpacity,boolean sourceStealth,boolean queueEntered,float beforeElapsed,float afterElapsed,int particles,
                        int framebufferWidth,int framebufferHeight,int changedPixels,int changedBoundsX,int changedBoundsY,int changedBoundsWidth,int changedBoundsHeight,
                        String beforePath,String afterPath,String diffPath,String beforeSha256,String afterSha256,String diffSha256,
                        String producer,boolean friendly,float targetOpacity,int entityTick){}
    public record Result(int schemaVersion,String scenario,String capturedAtUtc,boolean passed,String failure,String sourceEffect,String attachmentBone,int targetId,int effectId,int visibleStrongFrames,int hiddenFrames,int restoredStrongFrames,List<Frame> frames,
                         int alliedStrongFrames,int skillAlliedStrongFrames,int skillEnemyStrongFrames,boolean ownedTeamEntityCleanupComplete,String sessionId){}
}
