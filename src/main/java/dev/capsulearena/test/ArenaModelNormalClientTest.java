package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.render.ArenaVertexEmitter;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Natural model draw, native NEW_ENTITY vertex packing and same-frame
 * normal-only legacy/current GPU pair. Not original scene lighting parity. */
public final class ArenaModelNormalClientTest {
    public static final String SCENARIO="runtime_render_model_normal_transform";
    public static final String HURT_SCENARIO="runtime_render_hurt_material_overlay";
    public static boolean handles(String value){return SCENARIO.equals(value)||HURT_SCENARIO.equals(value);}
    private static final List<JsonObject> ARTIFACTS=new ArrayList<>();
    private static final JsonArray PAIRS=new JsonArray();
    private static int stage,ticks,generation,ownerId=-1,failures,attempts;
    private static long lastTick=Long.MIN_VALUE;
    private static String failure="";
    private static boolean done,attemptedThisFrame;
    private static boolean hurtCase;
    private static String scenario;
    private static int targetId=-1;
    private static float targetHealthBefore;
    private static Path output;
    private static net.minecraft.world.level.GameType originalMode;
    private static java.util.concurrent.CompletableFuture<Void> modeWork,restoreModeWork;
    private static boolean finishing;
    private static int restoreTicks;
    private ArenaModelNormalClientTest(){}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(){
        cleanup();stage=ticks=generation=failures=attempts=0;ownerId=-1;lastTick=Long.MIN_VALUE;
        failure="";done=attemptedThisFrame=false;ARTIFACTS.clear();PAIRS.asList().clear();
        scenario=System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"");hurtCase=HURT_SCENARIO.equals(scenario);
        targetId=-1;targetHealthBefore=0;
        originalMode=null;modeWork=restoreModeWork=null;finishing=false;restoreTicks=0;
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/")+(hurtCase?"hurt-material-":"model-normals-")+UUID.randomUUID());
    }
    public static void cleanup(){
        Minecraft.getInstance().options.keyLeft.setDown(false);ownerId=-1;
        ArenaRuntimeTests.releasePrimaryAttack();
    }
    public static Integer tick(){
        if(done)return failures;
        if(finishing)return finish();
        try{
            if(++ticks>120||!failure.isEmpty())throw new IllegalStateException(failure.isEmpty()?"normal draw timeout stage="+stage:failure);
            if(stage==0){
                Files.createDirectories(output);
                var mc=Minecraft.getInstance();
                if(modeWork==null){
                    originalMode=mc.gameMode.getPlayerMode();
                    modeWork=setMode(net.minecraft.world.level.GameType.SURVIVAL);return null;
                }
                if(!modeWork.isDone() || mc.gameMode.getPlayerMode()!=net.minecraft.world.level.GameType.SURVIVAL)return null;
                modeWork.join();
                var request=new BareMetalCombatFixturePayload(hurtCase?"10001":"11021",hurtCase?"hit_reaction":"visual_melee_no_target");
                generation=request.generation();PacketDistributor.sendToServer(request);stage=1;ticks=0;return null;
            }
            var mc=Minecraft.getInstance();
            if(mc.player==null||!(mc.player.getVehicle() instanceof UnitEntity owner)
                    ||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(hurtCase){
                var targets=owner.level().getEntitiesOfClass(UnitEntity.class,owner.getBoundingBox().inflate(20),
                        e->e!=owner&&e.isAlive()&&e.hasAppliedUnitDefinition()&&e.getUnitId().equals("10001"));
                if(targets.size()!=1)return null;
                var target=targets.getFirst();targetId=target.getId();ownerId=targetId;
                if(stage==1&&ticks>=16){targetHealthBefore=target.getHealth();ArenaKeyboardFixture.tapSlot(0);stage=2;ticks=0;}
                if(stage==2&&owner.getWeaponSlot()==0&&owner.getSyncedAttackFsmState()==dev.capsulearena.combat.AttackState.IDLE){
                    ArenaRuntimeTests.pressPrimaryAttack(1);stage=3;ticks=0;
                }
            }else{
                ownerId=owner.getId();
                if(stage==1&&ticks>=16){ArenaKeyboardFixture.tapSlot(1);stage=2;ticks=0;}
                if(stage==2&&owner.getWeaponSlot()==1){stage=3;ticks=0;}
            }
            if(stage==3&&PAIRS.size()>=2){if(!hurtCase)mc.options.keyLeft.setDown(true);stage=4;ticks=0;}
            if(stage==4&&PAIRS.size()>=4)return finish();
            return null;
        }catch(Throwable error){failures++;failure=error.toString();return finish();}
    }

    /** Returns true only when this function submitted the real group exactly
     * once (plus the isolated legacy-normal diagnostic draw before it). */
    public static boolean drawPair(UnitEntity entity,BakedArenaModel.BakedBone bone,
            BakedArenaModel.BakedMeshGroup group,float[] world,PoseStack.Pose pose,
            MultiBufferSource buffers,RenderType renderType,int color,float opacity,int light,int overlay){
        if(done||!handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))
                ||entity.getId()!=ownerId||stage<3||stage>4||attemptedThisFrame
                ||(stage==3&&PAIRS.size()>=2)||(stage==4&&PAIRS.size()>=4)
                ||!hurtCase&&!bone.name.equals("03")||(color>>>24)!=255||opacity!=1
                ||!(buffers instanceof MultiBufferSource.BufferSource immediate))return false;
        if(!hurtCase&&stage==4&&entity.getVisualMovementFsmState()!=dev.capsulearena.movement.MovementState.RUN)return false;
        if(hurtCase&&(entity.getId()!=targetId||entity.getHitReactionSequence()!=1||entity.getHealth()>=targetHealthBefore
                ||stage==3&&entity.hurtTime<=0||stage==4&&entity.hurtTime>0))return false;
        if(entity.tickCount==lastTick)return false;
        attemptedThisFrame=true;lastTick=entity.tickCount;
        boolean submitted=false;
        try{
            if(++attempts>12)throw new IllegalStateException("normal pair visible-pixel bound exceeded");
            immediate.endBatch();
            int stride=renderType.format().getVertexSize(),normalOffset=renderType.format().getOffset(VertexFormatElement.NORMAL);
            int overlayOffset=renderType.format().getOffset(VertexFormatElement.UV1);
            if(normalOffset<0)throw new IllegalStateException("actual render format has no normal");
            try(var legacyBacking=new ByteBufferBuilder(group.faceCount*4*stride+64);
                var currentBacking=new ByteBufferBuilder(group.faceCount*4*stride+64)){
                var beforeBuilder=new BufferBuilder(legacyBacking,renderType.mode(),renderType.format());
                var afterBuilder=new BufferBuilder(currentBacking,renderType.mode(),renderType.format());
                int legacyOverlay=hurtCase&&entity.hurtTime>0
                        ?net.minecraft.client.renderer.texture.OverlayTexture.pack(0,3):overlay;
                ArenaVertexEmitter.emitGroup(beforeBuilder,pose,group,world,color,opacity,light,legacyOverlay);
                ArenaVertexEmitter.emitGroup(afterBuilder,pose,group,world,color,opacity,light,overlay);
                var legacy=beforeBuilder.buildOrThrow();var current=afterBuilder.buildOrThrow();
                ByteBuffer oldBytes=legacy.vertexBuffer(),newBytes=current.vertexBuffer();
                int differences=0;
                for(int vertex=0;vertex<group.faceCount*4;vertex++){
                    // Native NEW_ENTITY has one uninitialized padding byte;
                    // zero only that non-attribute byte in both owned buffers.
                    oldBytes.put(vertex*stride+normalOffset+3,(byte)0);
                    newBytes.put(vertex*stride+normalOffset+3,(byte)0);
                    if(hurtCase){
                        for(int axis=0;axis<4;axis++)if(oldBytes.get(vertex*stride+overlayOffset+axis)!=newBytes.get(vertex*stride+overlayOffset+axis))differences++;
                        continue;
                    }
                    int corner=vertex%4,index=group.indices[(vertex/4)*3+Math.min(corner,2)]&0xffff;
                    float nx=group.normals[index*3],ny=group.normals[index*3+1],nz=group.normals[index*3+2];
                    var old=pose.transformNormal(nx*world[0]+ny*world[4]+nz*world[8],
                            nx*world[1]+ny*world[5]+nz*world[9],-(nx*world[2]+ny*world[6]+nz*world[10]),new org.joml.Vector3f());
                    float[] values={old.x,old.y,old.z};
                    for(int axis=0;axis<3;axis++){
                        int offset=vertex*stride+normalOffset+axis;
                        byte value=(byte)((int)(Math.clamp(values[axis],-1,1)*127));
                        oldBytes.put(offset,value);if(newBytes.get(offset)!=value)differences++;
                    }
                }
                if(differences==0&&(!hurtCase||stage==3)){legacy.close();current.close();return false;}
                byte[] oldPacked=copy(oldBytes),newPacked=copy(newBytes);
                for(int offset=0;offset<oldPacked.length;offset++){
                    int field=offset%stride;
                    int attribute=hurtCase?overlayOffset:normalOffset,width=hurtCase?4:3;
                    if((field<attribute||field>=attribute+width)&&oldPacked[offset]!=newPacked[offset])
                        throw new IllegalStateException("material diagnostic changed unrelated vertex bytes");
                }
                // The same material, matrices, texture and source tick are used
                // for both draws. No alternate shader or normal-map is used.
                renderType.draw(legacy);
                try(var before=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
                    renderType.draw(current);submitted=true;
                    try(var after=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
                        int changed=0;for(int y=0;y<before.getHeight();y++)for(int x=0;x<before.getWidth();x++)
                            if(before.getPixelRGBA(x,y)!=after.getPixelRGBA(x,y))changed++;
                        String prefix="pair-"+PAIRS.size()+"-attempt-"+attempts;
                        var row=new JsonObject();row.addProperty("unit",entity.getUnitId());row.addProperty("model",hurtCase?"0209":"0548");
                        row.addProperty("node",bone.name);row.addProperty("material",group.materialIndex);
                        row.addProperty("clientTick",entity.level().getGameTime());row.addProperty("entityTick",entity.tickCount);
                        row.addProperty("movement",entity.getVisualMovementFsmState().name());row.addProperty("stage",stage);
                        row.addProperty("changedPixels",changed);row.addProperty(hurtCase?"changedOverlayBytes":"changedNormalBytes",differences);
                        row.addProperty("stride",stride);row.addProperty("normalOffset",normalOffset);row.addProperty("vertexCount",group.faceCount*4);
                        row.addProperty("onlyNormalBytesChanged",!hurtCase);row.addProperty("sameFrameNoClockAdvance",true);
                        if(hurtCase){
                            row.addProperty("onlyOverlayBytesChanged",true);row.addProperty("overlayOffset",overlayOffset);
                            row.addProperty("legacyOverlay",legacyOverlay);row.addProperty("productionOverlay",overlay);
                            row.addProperty("hurtTime",entity.hurtTime);row.addProperty("victim",entity.getId());
                            row.addProperty("sourceReactionSequence",entity.getSourceReactionSequence());
                            row.addProperty("lastHitWeapon",entity.getLastHitWeaponId());
                            row.addProperty("sourceStatus",entity.getCurrentSourceUnitStatus().name());
                            row.addProperty("healthBefore",targetHealthBefore);row.addProperty("healthAfter",entity.getHealth());
                            row.addProperty("factor368",dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedHurtOpacity368(entity.getId()));
                        }
                        row.addProperty("renderType",renderType.toString());
                        var shader=com.mojang.blaze3d.systems.RenderSystem.getShader();
                        row.addProperty("actualShader",shader==null?"":shader.getName());
                        var gson=new Gson();row.add("world",gson.toJsonTree(world));row.add("poseNormal",gson.toJsonTree(pose.normal().get(new float[9])));
                        row.add("sourceNormals",gson.toJsonTree(group.normals));row.add("sourceIndices",gson.toJsonTree(group.indices));
                        String oldPath=prefix+"-legacy.bin",newPath=prefix+"-current.bin";
                        Files.write(output.resolve(oldPath),oldPacked);Files.write(output.resolve(newPath),newPacked);
                        row.addProperty("legacyBuffer",oldPath);row.addProperty("currentBuffer",newPath);
                        before.writeToFile(output.resolve(prefix+"-legacy.png"));after.writeToFile(output.resolve(prefix+"-current.png"));
                        row.addProperty("legacyFrame",prefix+"-legacy.png");row.addProperty("currentFrame",prefix+"-current.png");
                        for(String name:List.of(oldPath,newPath,prefix+"-legacy.png",prefix+"-current.png"))artifact(output.resolve(name),"model-normal-pair");
                        PAIRS.add(row);
                        if(hurtCase&&stage==4&&changed!=0)throw new IllegalStateException("neutral legacy/current overlay still changes pixels");
                        if((!hurtCase||stage==3)&&changed==0)throw new IllegalStateException("actual material buffer changed but source mesh pixels did not");
                    }
                }
            }
        }catch(Throwable error){failure="normal GPU pair: "+error;}
        return submitted;
    }
    public static void afterWorldFrame(){attemptedThisFrame=false;}
    private static byte[] copy(ByteBuffer buffer){var copy=buffer.duplicate();copy.position(0);byte[] bytes=new byte[copy.remaining()];copy.get(bytes);return bytes;}
    private static Integer finish(){
        if(!finishing){finishing=true;cleanup();if(originalMode!=null)restoreModeWork=setMode(originalMode);}
        boolean modeRestored=originalMode==null;
        if(restoreModeWork!=null){
            if(!restoreModeWork.isDone() || Minecraft.getInstance().gameMode.getPlayerMode()!=originalMode){
                if(++restoreTicks<=80)return null;
                failures++;failure+="; original game mode restore timeout";
            }else{
                try{restoreModeWork.join();modeRestored=true;}
                catch(Throwable error){failures++;failure+="; game mode restore: "+error;}
            }
        }
        done=true;cleanup();
        try{
            var receipt=new JsonObject();receipt.addProperty("scenario",scenario);receipt.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("passed",failures==0);receipt.addProperty("failure",failure);receipt.addProperty("originalParity",false);
            receipt.addProperty("pairCount",PAIRS.size());receipt.add("pairs",PAIRS);
            receipt.addProperty("fixtureGameMode","survival");receipt.addProperty("originalGameMode",originalMode==null?"unsaved":originalMode.getName());
            receipt.addProperty("originalGameModeRestored",modeRestored);
            Files.createDirectories(output);Path path=output.resolve("receipt.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(receipt)+"\n");artifact(path,"model-normal-receipt");
        }catch(Throwable error){failures++;failure=error.toString();}
        return failures;
    }
    private static java.util.concurrent.CompletableFuture<Void> setMode(net.minecraft.world.level.GameType mode){
        var future=new java.util.concurrent.CompletableFuture<Void>();var mc=Minecraft.getInstance();
        mc.getSingleplayerServer().execute(()->{try{
            var player=mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
            if(player==null)throw new IllegalStateException("normal fixture pilot missing");
            player.setGameMode(mode);future.complete(null);
        }catch(Throwable error){future.completeExceptionally(error);}});
        return future;
    }
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static void artifact(Path path,String kind)throws Exception{
        var row=new JsonObject();row.addProperty("kind",kind);row.addProperty("path",root().relativize(path).toString().replace('\\','/'));
        row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(row);
    }
}
