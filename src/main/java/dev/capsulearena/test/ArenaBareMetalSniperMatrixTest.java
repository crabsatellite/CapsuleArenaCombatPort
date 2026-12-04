package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalTestControlPayload;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Whole bound cohort through real integrated-server controls, renderer and audio channel. */
public final class ArenaBareMetalSniperMatrixTest {
    public static final String SCENARIO="runtime_input_sniper_matrix";
    private static String referenceSha;
    private static JsonArray REFERENCES;
    private static int index,stage,ticks,generation,failures,passed;
    private static boolean loopSeen,fireSeen,projectileSeen,damageSeen,soundSeen,platformRequested;
    private static int loopFrames,fireFrames,projectileFrames;
    private static volatile UUID targetUuid;
    private static volatile float serverTargetHealth,initialTargetHealth;
    private static volatile boolean targetReady;
    private static long startRender;
    private static final ConcurrentLinkedQueue<String> SOUNDS=new ConcurrentLinkedQueue<>();
    private static final StringBuilder FRAMES=new StringBuilder("profile,stage,entityTick,animation,rate,frame,poseFinite,fovM11\n");
    private static final JsonArray RESULTS=new JsonArray();
    private static boolean finished;
    private static float worldProjectionM11=Float.NaN;
    private static boolean cleanupRequested;
    private static volatile boolean cleanupDone;
    private static final java.util.Map<BlockPos,net.minecraft.world.level.block.state.BlockState> REPLACED=new java.util.HashMap<>();
    private static float minLoop,maxLoop,minFire,maxFire;
    private static final ClientStallObserver STALLS=new ClientStallObserver();
    /** Cases repeated because the client froze during them. */
    private static int stallRepeats;
    private static final int STALL_REPEAT_LIMIT=3;
    /** The playback clock's frame at the start of the earliest observed advance of each clip. A long
     * render frame can draw a clip first at a later frame although its clock started at the beginning. */
    private static float loopClockStart,fireClockStart;
    private static int soundStartCount,maxObsEffects,maxDetachedObsEffects,maxRenderableParticles,maxProjectileMuzzleEffects,maxProjectileImpactEffects;
    private static long exactNodeAttachFailureBaseline;
    private static final java.util.Set<String> OBSERVED_SOUND_IDS=new java.util.HashSet<>();
    /** Literal PLAYRATE writes (C56400/C57A20 case17) the renderer actually drew, per case. */
    private static final java.util.Set<String> OBSERVED_RATE_WRITES=new java.util.HashSet<>();
    private static boolean duplicateObsEffects;
    private static String previousAnimation="";
    private static AttackState previousAttackState;
    private static float previousFrame;
    private ArenaBareMetalSniperMatrixTest() {}
    private static JsonArray load() {
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/sniper_matrix.json"))) {
            if(stream==null)throw new IllegalStateException("missing native scope matrix reference");
            byte[] data=stream.readAllBytes();referenceSha=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data));
            return JsonParser.parseString(new String(data,StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("profiles");
        } catch(Exception e){throw new IllegalStateException(e);}
    }
    private static JsonArray references() {
        if (REFERENCES == null) REFERENCES = load();
        return REFERENCES;
    }
    public static void sound(PlaySoundSourceEvent event) {
        if(SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios","")) && !finished) {
            SOUNDS.add(event.getSound().getLocation().toString());
            CapsuleArena.LOGGER.info("[Arena sniper matrix audio] location={} name={}",event.getSound().getLocation(),event.getName());
        }
    }
    public static void observeProjection(org.joml.Matrix4f projection) {worldProjectionM11=projection.m11();}
    public static Integer tick() {
        var mc=Minecraft.getInstance();
        if(mc.player==null || mc.level==null || mc.getSingleplayerServer()==null)return null;
        if(mc.screen!=null || mc.getOverlay()!=null)return null;
        if(finished)return failures;
        if(failures>0 || cleanupRequested)return finish();
        if(index>=references().size())return finish();
        if(++ticks>400)return fail("timeout stage="+stage+" targetReady="+targetReady+" state="+(current()==null?null:current().getSyncedAttackFsmState()));
        STALLS.observe(mc.level.getGameTime());
        var g=current();var ref=ref();
        String heard;while((heard=SOUNDS.poll())!=null)if(stage>=4)for(var expected:ref.getAsJsonArray("soundIds"))
            if(heard.equals((ContentIdentity.namespace()+":")+expected.getAsString())){OBSERVED_SOUND_IDS.add(expected.getAsString());soundStartCount++;}
        soundSeen=OBSERVED_SOUND_IDS.size()==ref.getAsJsonArray("soundIds").size();
        switch(stage) {
            case 0 -> {
                STALLS.reset(mc.level.getGameTime());
                mc.options.keyAttack.setDown(false);ArenaKeyboardFixture.scope(false);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(new dev.capsulearena.client.camera.SourceMouseProfile(10,50,false,false));
                loopSeen=fireSeen=projectileSeen=damageSeen=soundSeen=platformRequested=targetReady=false;
                loopFrames=fireFrames=projectileFrames=0;targetUuid=null;serverTargetHealth=initialTargetHealth=Float.NaN;SOUNDS.clear();
                minLoop=minFire=loopClockStart=fireClockStart=Float.POSITIVE_INFINITY;maxLoop=maxFire=-1;
                soundStartCount=maxObsEffects=maxDetachedObsEffects=maxRenderableParticles=maxProjectileMuzzleEffects=maxProjectileImpactEffects=0;duplicateObsEffects=false;
                exactNodeAttachFailureBaseline=dev.capsulearena.client.MechVfx.exactNodeAttachFailureCount();
                OBSERVED_SOUND_IDS.clear();OBSERVED_RATE_WRITES.clear();
                previousAnimation="";previousAttackState=null;previousFrame=0;
                var request=new BareMetalTestControlPayload(ref.get("unitId").getAsString());generation=request.generation();
                PacketDistributor.sendToServer(request);next(1);
            }
            case 1 -> {
                if(g==null || g.getTestFixtureGeneration()!=generation || !g.hasAppliedUnitDefinition() || ticks<12)return null;
                if(!platformRequested) {
                    platformRequested=true;var id=g.getUUID();var playerId=mc.player.getUUID();
                    mc.getSingleplayerServer().execute(()->{
                        var player=mc.getSingleplayerServer().getPlayerList().getPlayer(playerId);
                        if(player!=null && player.getVehicle() instanceof UnitEntity server && server.getUUID().equals(id)) {
                            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++) {
                                var pos=new BlockPos(x,63,z);REPLACED.putIfAbsent(pos,server.level().getBlockState(pos));
                                server.level().setBlock(pos,Blocks.STONE.defaultBlockState(),3);
                            }
                            server.setPos(0.5,64,0.5);server.setDeltaMovement(Vec3.ZERO);server.setOnGround(true);
                            player.connection.send(new net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket(server));
                        }
                    });return null;
                }
                if(Math.abs(g.getY()-64)>0.01 || !g.onGround())return null;
                mc.player.setYRot(0);mc.player.yRotO=0;mc.player.setXRot(0);mc.player.xRotO=0;g.setYRot(0);g.yRotO=0;
                ArenaKeyboardFixture.tapSlot(ref.get("slot").getAsInt());next(2);
            }
            case 2 -> {
                if(g==null || g.getWeaponSlot()!=ref.get("slot").getAsInt() || ticks<14)return null;
                ArenaKeyboardFixture.tapScope();startRender=ArenaCameraController.appliedFrames();next(3);
            }
            case 3 -> {
                if(g==null || !g.isSourceCameraScoped() || ticks<ref.get("prepareTicks").getAsInt()+12 || !loopSeen || loopFrames<3)return null;
                if(g.getSyncedAttackFsmState()!=AttackState.SNIPING)return fail("scope preparation did not remain scoped after key release");
                // Fixed once after camera settles. Never move a target to rescue a bad shot.
                var camera=mc.gameRenderer.getMainCamera();Vec3 center=camera.getPosition().add(new Vec3(camera.getLookVector()).scale(24));
                CapsuleArena.LOGGER.info("[Arena sniper matrix target] unit={} camera={} direction={} center={} muzzle={}",g.getUnitId(),camera.getPosition(),camera.getLookVector(),center,
                        dev.capsulearena.client.MechVfx.getWeaponPosition(g.getId(),ref.get("slot").getAsInt()));
                var playerId=mc.player.getUUID();
                mc.getSingleplayerServer().execute(()->{
                    var player=mc.getSingleplayerServer().getPlayerList().getPlayer(playerId);if(player==null)return;
                    var cow=EntityType.COW.create(player.serverLevel());if(cow==null)return;
                    cow.addTag("arena_bare_metal_fixture");cow.setNoAi(true);cow.setNoGravity(true);
                    cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024);cow.setHealth(cow.getMaxHealth());
                    cow.setPos(center.x,center.y-cow.getBbHeight()/2,center.z);
                    player.serverLevel().addFreshEntity(cow);targetUuid=cow.getUUID();serverTargetHealth=initialTargetHealth=cow.getHealth();targetReady=true;
                });next(4);
            }
            case 4 -> {
                if(g==null || !targetReady || ticks<8)return null;
                SOUNDS.clear();soundSeen=false;ArenaRuntimeTests.pressPrimaryAttack(2);next(5);
            }
            case 5 -> {
                if(g==null)return null;
                for(var p:mc.level.getEntitiesOfClass(ArenaProjectileEntity.class,g.getBoundingBox().inflate(160),p->p.getOwner()==g && p.getSourceWeaponId()==ref.get("weaponId").getAsInt())) {
                    if(!projectileSeen)CapsuleArena.LOGGER.info("[Arena sniper matrix projectile] unit={} position={} traceStart={} traceEnd={} beamEnd={}",g.getUnitId(),p.position(),p.getSourceTraceStart(),p.getSourceTraceEnd(),p.getBeamEnd());
                    projectileSeen=true;projectileFrames=Math.max(projectileFrames,p.getClientRenderedFrames());
                    if(p.getClientMuzzleEffectId()>=0)maxProjectileMuzzleEffects++;
                    if(p.getClientImpactEffectId()>=0)maxProjectileImpactEffects++;
                }
                var id=targetUuid;var playerId=mc.player.getUUID();
                if(id!=null)mc.getSingleplayerServer().execute(()->{
                    var player=mc.getSingleplayerServer().getPlayerList().getPlayer(playerId);
                    if(player!=null && player.serverLevel().getEntity(id) instanceof Cow cow)serverTargetHealth=cow.getHealth();
                });
                damageSeen|=Float.isFinite(initialTargetHealth) && serverTargetHealth<initialTargetHealth;
                boolean requiredSound=!ref.getAsJsonArray("soundIds").isEmpty();
                if(fireSeen && fireFrames>=2 && projectileSeen && projectileFrames>0 && damageSeen && (!requiredSound||soundSeen)
                        && g.getSyncedAttackFsmState()==AttackState.SNIPING && ticks>ref.get("fireTicks").getAsInt()+5) {
                    ArenaKeyboardFixture.tapScope();next(6);
                }
                if(ticks%60==0)CapsuleArena.LOGGER.info("[Arena sniper matrix waiting] unit={} slot={} loop={} fire={} projectile={} frames={} damage={} sound={} health={}",
                        ref.get("unitId"),ref.get("slot"),loopSeen,fireSeen,projectileSeen,projectileFrames,damageSeen,soundSeen,serverTargetHealth);
            }
            case 6 -> {
                if(g==null || g.isSourceCameraScoped() || ticks<30 || g.getSyncedAttackFsmState()!=AttackState.IDLE)return null;
                if(STALLS.stalled()){
                    if(++stallRepeats>STALL_REPEAT_LIMIT)return fail("the client froze during the case in every attempt");
                    CapsuleArena.LOGGER.info("[ArenaBareMetalSniperMatrixTest] index={} the client froze during the case; repeating it",index);
                    next(0);return null;
                }
                JsonObject result=new JsonObject();result.addProperty("index",index);result.addProperty("unitId",g.getUnitId());result.addProperty("slot",ref.get("slot").getAsInt());
                result.addProperty("weaponId",ref.get("weaponId").getAsInt());result.addProperty("loopFrames",loopFrames);result.addProperty("fireFrames",fireFrames);
                result.addProperty("projectileRenderedFrames",projectileFrames);result.addProperty("damage",initialTargetHealth-serverTargetHealth);
                result.addProperty("loopFrameMin",minLoop);result.addProperty("loopFrameMax",maxLoop);result.addProperty("fireFrameMin",minFire);result.addProperty("fireFrameMax",maxFire);
                result.addProperty("loopClockStart",loopClockStart);result.addProperty("fireClockStart",fireClockStart);
                float loopStart=Math.min(minLoop,loopClockStart),fireStart=Math.min(minFire,fireClockStart);
                if(loopStart>1.5f || fireStart>1.5f || maxLoop<ref.get("prepareFrames").getAsFloat()-2.5f || maxFire<ref.get("fireFrames").getAsFloat()-2.5f)
                    return fail("rendered animation window incomplete loop="+minLoop+".."+maxLoop+" (clock from "+loopClockStart
                            +") fire="+minFire+".."+maxFire+" (clock from "+fireClockStart+")");
                result.addProperty("soundChannelStarted",soundSeen);result.addProperty("soundRequired",!ref.getAsJsonArray("soundIds").isEmpty());
                var observedSounds=new JsonArray();OBSERVED_SOUND_IDS.stream().sorted().forEach(observedSounds::add);result.add("observedSoundIds",observedSounds);
                result.addProperty("soundStartCount",soundStartCount);result.addProperty("maximumObsEffects",maxObsEffects);
                result.addProperty("maximumDetachedObsEffects",maxDetachedObsEffects);
                result.addProperty("exactNodeAttachFailures",
                        dev.capsulearena.client.MechVfx.exactNodeAttachFailureCount()-exactNodeAttachFailureBaseline);
                result.addProperty("maximumRenderableParticles",maxRenderableParticles);result.addProperty("projectileMuzzleEffectObservations",maxProjectileMuzzleEffects);
                result.addProperty("projectileImpactEffectObservations",maxProjectileImpactEffects);result.addProperty("duplicateObsEffects",duplicateObsEffects);
                int declaredAttachments=ref.get("fireAttachEffectCount").getAsInt();
                int exactVisualAttachments=ref.get("fireAttachExactVisualNodeCount").getAsInt();
                if(exactVisualAttachments>0 && maxObsEffects<1)return fail("source fire attachment with an exact visual node never became active");
                if(declaredAttachments>exactVisualAttachments
                        && (maxDetachedObsEffects<1
                        || dev.capsulearena.client.MechVfx.exactNodeAttachFailureCount()
                        <= exactNodeAttachFailureBaseline))
                    return fail("source fire attachment node miss was not retained as a detached exact-lookup failure: maxDetached="
                            +maxDetachedObsEffects+" maxActive="+maxObsEffects+" failureDelta="
                            +(dev.capsulearena.client.MechVfx.exactNodeAttachFailureCount()-exactNodeAttachFailureBaseline)
                            +" fireFrames="+fireFrames+" fire="+minFire+".."+maxFire);
                if(duplicateObsEffects)return fail("duplicate OBS effect key observed during scope action");
                for(boolean fireAction:new boolean[]{false,true}){
                    var plan=actionPlan(g,ref.get("slot").getAsInt(),fireAction);
                    float reached=fireAction?maxFire:maxLoop;
                    if(plan!=null)for(var write:plan.rates())
                        if(write.frame()<reached-1 && !OBSERVED_RATE_WRITES.contains(rateKey(fireAction,write)))
                            return fail("literal PLAYRATE "+write.value()+" at frame "+write.frame()+" never reached the rendered "+(fireAction?"fire":"scope")+" action");
                }
                RESULTS.add(result);
                CapsuleArena.LOGGER.info("[Arena sniper matrix case] {}",result);passed++;index++;next(0);
            }
        }
        return null;
    }
    /** Actual renderer callback after the model has emitted its vertices. */
    public static void rendered(UnitEntity g,String animation,float rate,float frame,int totalFrames,boolean finite,boolean predicted) {
        if(finished || cleanupRequested || index>=references().size() || g.getTestFixtureGeneration()!=generation || !SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios","")))return;
        var ref=ref();boolean loop=animation.endsWith("/"+ref.get("loopAnimation").getAsString()+".ani"),fire=animation.endsWith("/"+ref.get("fireAnimation").getAsString()+".ani");
        var state=predicted?AttackState.SNIPER_ATTACK:g.getSyncedAttackFsmState();
        if((loop && totalFrames!=ref.get("prepareFrames").getAsInt()) || (fire && totalFrames!=ref.get("fireFrames").getAsInt())) {
            fail("rendered ANI frame count differs from literal reference "+totalFrames);return;
        }
        if((state==AttackState.SNIPING&&!loop) || (state==AttackState.SNIPER_ATTACK&&!fire)) {
            fail("actual rendered action differs from scope state: "+state+" "+animation);return;
        }
        if((loop||fire) && state==previousAttackState && animation.equals(previousAnimation) && frame+0.1f<previousFrame) {
            fail("source one-shot scope animation unexpectedly rewound "+previousFrame+" -> "+frame);return;
        }
        previousAttackState=state;previousAnimation=animation;previousFrame=frame;
        if((loop||fire) && (!finite || !literalRate(g,ref.get("slot").getAsInt(),fire,frame,rate))) {fail("rendered scope pose/rate invalid "+animation+" rate="+rate+" finite="+finite);return;}
        // The renderer switches clips before it records an advance's starting frame, so the advance
        // that produced this draw tells where the clip's clock stood before it.
        var advance=dev.capsulearena.client.renderer.UnitMeshRenderer.lastPlaybackAdvance(g);
        float clockStart=advance!=null&&advance.currentFrame()==frame?advance.previousFrame():Float.POSITIVE_INFINITY;
        if(loop){loopSeen=true;loopFrames++;minLoop=Math.min(minLoop,frame);maxLoop=Math.max(maxLoop,frame);loopClockStart=Math.min(loopClockStart,clockStart);}
        if(fire){fireSeen=true;fireFrames++;minFire=Math.min(minFire,frame);maxFire=Math.max(maxFire,frame);fireClockStart=Math.min(fireClockStart,clockStart);
            maxObsEffects=Math.max(maxObsEffects,dev.capsulearena.client.MechVfx.activeObsEffectCount(g.getId()));
            maxDetachedObsEffects=Math.max(maxDetachedObsEffects,dev.capsulearena.client.MechVfx.detachedObsEffectCount(g.getId()));
            maxRenderableParticles=Math.max(maxRenderableParticles,dev.capsulearena.vfx.ArenaEffectManager.getInstance().renderableParticleCountForEntity(g.getId()));
            duplicateObsEffects|=dev.capsulearena.client.MechVfx.hasDuplicateObsEffectKeys(g.getId());}
        FRAMES.append(index).append(',').append(stage).append(',').append(g.tickCount).append(',').append(animation).append(',').append(rate).append(',').append(frame)
            .append(',').append(finite).append(',').append(worldProjectionM11).append('\n');
    }
    private static JsonObject ref(){return references().get(index).getAsJsonObject();}
    private static dev.capsulearena.combat.SourceActionTiming.Plan actionPlan(UnitEntity g,int slot,boolean fire){
        var weapon=g.getAttackFSM().getWeaponSlot(slot);
        return weapon==null?null:weapon.getSourceActionTiming(fire?"snipe_fire":"snipe_loop",1f);
    }
    private static String rateKey(boolean fire,dev.capsulearena.combat.SourceActionTiming.RateWrite write){
        return (fire?"fire:":"loop:")+write.frame()+":"+write.value();
    }
    /** SniperAttackInit/SnipingInit start the action at rate 1; a literal PLAYRATE event then writes
     * an absolute rate from its frame on (2992 sniper02: 3 at frame 3). */
    private static boolean literalRate(UnitEntity g,int slot,boolean fire,float frame,float rate){
        if(Math.abs(rate-1)<=1e-6)return true;
        var plan=actionPlan(g,slot,fire);
        if(plan==null)return false;
        for(var write:plan.rates())
            if(write.frame()<=frame+1e-3f&&Math.abs(rate-write.value())<=1e-6){OBSERVED_RATE_WRITES.add(rateKey(fire,write));return true;}
        return false;
    }
    private static UnitEntity current(){var p=Minecraft.getInstance().player;return p!=null && p.getVehicle() instanceof UnitEntity g?g:null;}
    private static void next(int value){stage=value;ticks=0;}
    private static Integer fail(String message){failures++;CapsuleArena.LOGGER.error("[ArenaBareMetalSniperMatrixTest] index={} unit={} {}",index,ref().get("unitId"),message);return finish();}
    private static Integer finish(){
        if(finished)return failures;var mc=Minecraft.getInstance();mc.options.keyAttack.setDown(false);ArenaKeyboardFixture.scope(false);
        if(!cleanupRequested) {
            cleanupRequested=true;var playerId=mc.player.getUUID();
            mc.getSingleplayerServer().execute(()->{
                var player=mc.getSingleplayerServer().getPlayerList().getPlayer(playerId);
                if(player!=null) {
                    player.stopRiding();var level=player.serverLevel();
                    for(var entity:level.getEntities(player,player.getBoundingBox().inflate(256),e->e.getTags().contains("arena_bare_metal_fixture")))entity.discard();
                    REPLACED.forEach((pos,old)->{if(level.getBlockState(pos).is(Blocks.STONE))level.setBlock(pos,old,3);});
                    double ground=level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,3,3);
                    player.connection.teleport(3.5,ground,3.5,0,0);
                }
                cleanupDone=true;
            });return null;
        }
        if(!cleanupDone || mc.player.getVehicle()!=null)return null;
        finished=true;
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
        try {
            var dir=Minecraft.getInstance().gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests"));java.nio.file.Files.createDirectories(dir);
            String name="sniper-matrix-"+UUID.randomUUID();var frames=dir.resolve(name+".csv");var results=dir.resolve(name+".json");
            java.nio.file.Files.writeString(frames,FRAMES);java.nio.file.Files.writeString(results,RESULTS.toString());
            var hash=java.security.MessageDigest.getInstance("SHA-256");
            CapsuleArena.LOGGER.info("[Arena sniper matrix artifacts] referenceSha256={} frames={} frameSha256={} results={} resultSha256={}",referenceSha,frames.getFileName(),java.util.HexFormat.of().formatHex(hash.digest(java.nio.file.Files.readAllBytes(frames))),results.getFileName(),java.util.HexFormat.of().formatHex(hash.digest(java.nio.file.Files.readAllBytes(results))));
        } catch(Exception e){failures++;CapsuleArena.LOGGER.error("[ArenaBareMetalSniperMatrixTest] cannot save evidence",e);}
        CapsuleArena.LOGGER.info("[ArenaBareMetalSniperMatrixTest] completed={} expected={} failures={} scope=controls-render-identity-damage-audio-not-original-pixel-parity",passed,references().size(),failures);
        return failures;
    }
}
