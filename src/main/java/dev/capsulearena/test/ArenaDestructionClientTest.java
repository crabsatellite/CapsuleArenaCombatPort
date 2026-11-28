package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.ModEntities;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.SourceUnitDestructionVfx;
import dev.capsulearena.client.hud.ArenaBattleHudRenderer;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.SourceUiPanel;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectManager;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Natural AI rifle damage -> server death -> S2C detached explosion -> real
 * emitter pixels/body disappearance/three responsive GUI viewports -> respawn.
 * Synthetic arrangement and NPC attack requests are explicitly not local C2S inputs. */
public final class ArenaDestructionClientTest {
    public static final String SCENARIO = "runtime_render_destruction_respawn";
    public static final String MELEE = "runtime_input_special_melee_contact";
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>();
    private static final Map<String,List<JsonObject>> SEALED_ARTIFACTS = new HashMap<>();
    private static final JsonArray FRAMES = new JsonArray(), HUD = new JsonArray();
    private static final int[][] SIZES = {{960,540,2},{1024,768,2},{1280,720,3}};
    private static int stage,ticks,failures,ownerId,shooterId,viewportIndex,oldWidth,oldHeight,oldScale;
    private static boolean saved,restoring,done,deathSeen,bodyHidden,bodyRestored;
    private static Vec3 oldPosition;
    private static float oldYaw,oldPitch;
    private static GameType oldMode;
    private static long birthBaseline,deathTick,lastParticleTick,lastHudTick;
    private static CompletableFuture<Void> work;
    private static UUID authority;
    private static Path output;
    private static NativeImage beforeParticles,beforeHud;
    private static int capturedEffect;
    private static int selectedEmitter = -1, emitterCursor;
    private static final Set<Long> positiveTicks = new HashSet<>();
    private static final JsonArray MELEE_FRAMES = new JsonArray();
    private static long lastMeleeTick;
    private static int initialSp, meleeFrames;
    private static final Set<String> meleeAnimations = new HashSet<>();
    private static final java.util.concurrent.atomic.AtomicInteger destructionSounds = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.ConcurrentLinkedQueue<net.minecraft.client.resources.sounds.SoundInstance> ownedSounds = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.List<JsonObject> destructionAudioTrace = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static boolean listening;
    private static volatile double arenaY;
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> SOUND_LISTENER = event -> {
        var sound=event.getSound();
        if(!melee() && sound.getLocation().toString().equals((ContentIdentity.namespace()+":"+ContentIdentity.root()+".sfx.0019"))
                && sound instanceof dev.capsulearena.client.audio.SourceObsSoundInstance source && source.sourceEvent()!=null
                && source.sourceEvent().producer().equals("unit-destruction") && source.sourceEvent().entityId()==ownerId
                && Math.abs(sound.getX()-.5)<1 && Math.abs(sound.getY()-arenaY)<2 && Math.abs(sound.getZ()-.5)<1) {
            destructionSounds.incrementAndGet();ownedSounds.add(sound);
            var gson=new GsonBuilder().create();var row=new JsonObject();row.add("sourceEvent",gson.toJsonTree(source.sourceEvent()));
            row.add("resourceIdentity",gson.toJsonTree(source.resourceIdentity()));row.add("parameters",gson.toJsonTree(source.spatialParameters()));
            row.add("start",gson.toJsonTree(source.channelStartObservation()));row.addProperty("channelPlaying",source.channelPlayingOnAudioThread());
            destructionAudioTrace.add(row);
        }
    };
    private ArenaDestructionClientTest() { }
    public static List<JsonObject> artifacts(String scenario) { return SEALED_ARTIFACTS.getOrDefault(scenario,List.of()); }
    public static void resetForBatch() {
        stage=ticks=failures=viewportIndex=0;ownerId=shooterId=-1;
        saved=restoring=done=deathSeen=bodyHidden=bodyRestored=false;work=null;
        lastParticleTick=lastHudTick=Long.MIN_VALUE;ARTIFACTS.clear();FRAMES.asList().clear();HUD.asList().clear();positiveTicks.clear();
        birthBaseline=SourceUnitDestructionVfx.births();
        SEALED_ARTIFACTS.remove(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));
        MELEE_FRAMES.asList().clear();lastMeleeTick=Long.MIN_VALUE;initialSp=meleeFrames=0;
        selectedEmitter=-1;emitterCursor=0;
        meleeAnimations.clear();
        deathTick=0;destructionSounds.set(0);ownedSounds.clear();destructionAudioTrace.clear();
        if(listening)net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(SOUND_LISTENER);listening=false;
    }
    private static boolean melee() { return MELEE.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")); }
    public static boolean handles(String scenario) { return SCENARIO.equals(scenario)||MELEE.equals(scenario); }
    private static boolean active() { return Boolean.getBoolean("capsulearena.tests.enabled")
            && handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")) && !done && !restoring; }
    private static UnitEntity owner() { var e=Minecraft.getInstance().level.getEntity(ownerId);return e instanceof UnitEntity g?g:null; }
    private static CompletableFuture<Void> server(Runnable action) {
        var mc=Minecraft.getInstance();var future=new CompletableFuture<Void>();
        mc.getSingleplayerServer().execute(() -> { try { action.run();future.complete(null); } catch(Throwable e){future.completeExceptionally(e);} });
        return future;
    }
    public static Integer tick() {
        if(done)return failures; var mc=Minecraft.getInstance();
        try {
            if(++ticks>1200)throw new IllegalStateException("destruction scenario timeout stage="+stage);
            if(restoring) {
                if(work!=null&&!work.isDone())return null;if(work!=null)work.join();
                if(mc.player.getVehicle()!=null||mc.level.getEntity(ownerId)!=null||mc.level.getEntity(shooterId)!=null)return null;
                for(var sound:ownedSounds)mc.getSoundManager().stop(sound);
                if(ownedSounds.stream().anyMatch(mc.getSoundManager()::isActive))return null;
                if(listening){net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(SOUND_LISTENER);listening=false;}
                return finish();
            }
            if(stage==0) {
                output=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath()
                        .resolve(("run/"+ContentIdentity.researchPrefix()+"tests/destruction-")+UUID.randomUUID());Files.createDirectories(output);
                oldWidth=mc.getWindow().getWidth();oldHeight=mc.getWindow().getHeight();oldScale=mc.options.guiScale().get();
                authority=UUID.randomUUID();var pilotId=mc.player.getUUID();
                boolean isMelee=melee();
                if(!isMelee){net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(SOUND_LISTENER);listening=true;}
                work=server(() -> {
                    var p=mc.getSingleplayerServer().getPlayerList().getPlayer(pilotId);var level=p.serverLevel();
                    oldPosition=p.position();oldYaw=p.getYRot();oldPitch=p.getXRot();oldMode=p.gameMode.getGameModeForPlayer();saved=true;
                    p.setGameMode(GameType.SURVIVAL);
                    int floor=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,0,0);
                    arenaY=floor;
                    var g=create(level,.5,floor,.5,0);ownerId=g.getId();
                    if(!isMelee)g.bindSourceBattleRespawnCarrier(new dev.capsulearena.battle.SourceBattleRespawnRuntime.RoomCarrier(authority,3,-1,-1,0));
                    else g.setSourceSpForTest(30000); // initial accepted fixture, never an act/observe refill
                    var shooter=create(level,.5,floor,isMelee?20.5:12.5,180);shooterId=shooter.getId();
                    shooter.setWeaponSlot(1);
                    shooter.getAttackFSM().trySelectWeapon(1);
                    p.teleportTo(.5,floor,.5);p.setYRot(0);p.setXRot(0);
                    if(!p.startRiding(g,true))throw new IllegalStateException("destruction fixture mount failed");
                }); stage=1;ticks=0;return null;
            }
            if(stage==1) {
                if(!work.isDone())return null;work.join();
                if(owner()==null||mc.player.getVehicle()!=owner()||mc.level.getEntity(shooterId)==null)return null;
                if(UnitMeshRenderer.lastRenderedModel(ownerId)==null)return null;
                if(melee()) {
                    if(owner().getSourceSp()!=30000)return null;initialSp=owner().getSourceSp();
                    dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(dev.capsulearena.client.camera.SourceMouseProfile.load());
                    ArenaKeyboardFixture.tapSlot(3);stage=2;ticks=0;return null;
                }
                mc.options.guiScale().set(SIZES[0][2]);mc.getWindow().setWindowed(SIZES[0][0],SIZES[0][1]);mc.resizeDisplay();
                stage=2;ticks=0;return null;
            }
            if(stage==2) {
                if(melee()) {
                    if(owner().getWeaponSlot()!=3||owner().getSyncedAttackFsmState()!=AttackState.IDLE)return null;
                    ArenaRuntimeTests.pressPrimaryAttack(2);stage=3;ticks=0;return null;
                }
                if(work==null||work.isDone()) {
                    if(work!=null)work.join();
                    work=server(() -> {var s=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(shooterId);
                        var g=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(ownerId);
                        if(g.isAlive()&&s.getAttackFSM().getCurrentState()==AttackState.IDLE)s.getAttackFSM().tryAttack(1);});
                }
                var g=owner();
                if(g!=null&&g.isSourceRespawning()) {
                    deathSeen=true;deathTick=mc.level.getGameTime();stage=3;ticks=0;
                    if(work!=null&&work.isDone())work.join();work=null;
                }
                return null;
            }
            if(stage==3) {
                if(melee()) {
                    var g=owner();
                    if(g==null)throw new IllegalStateException("special owner disappeared");
                    if(g.getSyncedAttackFsmState()!=AttackState.IDLE||meleeFrames==0)return null;
                    if(dev.capsulearena.client.camera.ArenaSpecialCameraController.active())return null;
                    if(meleeFrames<5||initialSp!=30000||meleeAnimations.size()<2||g.getSourceSp()!=0)
                        throw new IllegalStateException("missing natural paired cinematic frames="+meleeFrames);
                    cleanup();return null;
                }
                var g=owner();if(g==null)throw new IllegalStateException("room removed respawn carrier");
                if(g.isSourceRespawning()) {
                    bodyHidden |= UnitMeshRenderer.lastRenderedModel(ownerId)==null;
                    if(HUD.size()>viewportIndex) {
                        if(!HUD.get(viewportIndex).getAsJsonObject().get("passed").getAsBoolean())
                            throw new IllegalStateException("source respawn HUD framebuffer mismatch viewport="+viewportIndex);
                        if(viewportIndex<2) {viewportIndex++;var size=SIZES[viewportIndex];
                            mc.options.guiScale().set(size[2]);mc.getWindow().setWindowed(size[0],size[1]);mc.resizeDisplay();}
                    }
                    if(g.getSourceRespawnRemainingTicks()==0&&work==null)
                        work=server(() -> {var s=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(ownerId);
                            if(!s.authorizeSourceBattleRespawn(authority,s.getSourceRespawnSequence()))throw new IllegalStateException("room respawn admission refused");});
                    return null;
                }
                if(work!=null&&!work.isDone())return null;if(work!=null)work.join();
                bodyRestored=UnitMeshRenderer.lastRenderedModel(ownerId)!=null;
                if(!bodyRestored)return null;
                if(SourceUnitDestructionVfx.births()-birthBaseline!=1||positiveTicks.size()<3||HUD.size()!=3||!bodyHidden||destructionSounds.get()!=1)
                    throw new IllegalStateException("missing destruction/respawn render observations births="+(SourceUnitDestructionVfx.births()-birthBaseline)+" pixelTicks="+positiveTicks.size()+" HUD="+HUD.size());
                if(!ArenaBattleHudRenderer.lastRespawnDraws().isEmpty())return null;
                stage=4;ticks=0;
            }
            if(stage==4) {
                // Do not delete a still-playing detached source effect to fake cleanup.
                if(ArenaEffectManager.getInstance().getEffect(SourceUnitDestructionVfx.lastEffectId())!=null)return null;
                cleanup();
            }
            return null;
        } catch(Throwable error) {
            failures++;CapsuleArena.LOGGER.error("[Arena destruction client] stage={}",stage,error);
            if(restoring)return finish();cleanup();return null;
        }
    }
    private static UnitEntity create(net.minecraft.server.level.ServerLevel level,double x,double y,double z,float yaw) {
        var g=ModEntities.UNIT_ENTITY.get().create(level);if(g==null)throw new IllegalStateException("create mech");
        g.setUnitId("10001");g.setNoAi(true);g.setPersistenceRequired();g.addTag(ArenaTestFixtures.TAG);g.moveTo(x,y,z,yaw,0);
        if(!level.addFreshEntity(g))throw new IllegalStateException("admit mech");return g;
    }
    public static void prepareParticleFrame(dev.capsulearena.vfx.ArenaParticleDrawPlan plan) {
        selectedEmitter=-1;
        if(!active()||melee()||FRAMES.size()>=32)return;
        var candidates=plan.batches().stream().filter(batch -> batch.effect().effectId==SourceUnitDestructionVfx.lastEffectId()).toList();
        if(!candidates.isEmpty())selectedEmitter=candidates.get(Math.floorMod(emitterCursor++,candidates.size())).emitterIndex();
    }
    public static void beforeEmitter(ArenaEffect effect,int emitter) {
        if(!active()||melee()||effect.effectId!=SourceUnitDestructionVfx.lastEffectId()||emitter!=selectedEmitter||beforeParticles!=null||FRAMES.size()>=32)return;
        long tick=Minecraft.getInstance().level.getGameTime();if(tick==lastParticleTick)return;
        lastParticleTick=tick;capturedEffect=effect.effectId;beforeParticles=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }
    public static void afterEmitter() {
        if(beforeParticles==null)return;var before=beforeParticles;beforeParticles=null;
        try(before;var after=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            int changed=0;for(int y=0;y<after.getHeight();y++)for(int x=0;x<after.getWidth();x++)
                if((before.getPixelRGBA(x,y)&0xFFFFFF)!=(after.getPixelRGBA(x,y)&0xFFFFFF))changed++;
            var row=new JsonObject();row.addProperty("effectId",capturedEffect);row.addProperty("tick",lastParticleTick);row.addProperty("changedPixels",changed);
            row.addProperty("emitterIndex",selectedEmitter);
            row.addProperty("ownerRemovedOrHidden",owner()==null||!owner().isAlive());
            row.add("before",save(before,"explosion-"+FRAMES.size()+"-before.png"));row.add("after",save(after,"explosion-"+FRAMES.size()+"-after.png"));
            FRAMES.add(row);if(changed>0)positiveTicks.add(lastParticleTick);
        }catch(Exception error){failures++;CapsuleArena.LOGGER.error("[Arena destruction client] emitter capture",error);}
    }
    public static void beforeHud(GuiGraphics graphics) {
        if(!active()||melee()||stage!=3||HUD.size()>viewportIndex||beforeHud!=null||owner()==null||!owner().isSourceRespawning())return;
        var g=owner();float p=dev.capsulearena.hud.SourceRespawnHud.progress(g.getSourceRespawnTotalTicks(),g.getSourceRespawnRemainingTicks());
        // Finish the short source explosion observation before resizing the
        // viewport; changing the swapchain must not starve that effect window.
        if(p<.4f||p>.9f||lastHudTick==Minecraft.getInstance().level.getGameTime())return;
        graphics.flush();beforeHud=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());lastHudTick=Minecraft.getInstance().level.getGameTime();
    }
    public static void afterHud(GuiGraphics graphics) {
        if(beforeHud==null)return;graphics.flush();var before=beforeHud;beforeHud=null;
        try(before;var after=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            var w=Minecraft.getInstance().getWindow();
            var row=ArenaSourceUiClientTest.compareFramebuffers(before,after,ArenaBattleHudRenderer.lastRespawnDraws(),
                    SourceUiPanel.fit(w.getWidth()/w.getGuiScale(),w.getHeight()/w.getGuiScale()));
            row.addProperty("viewportIndex",viewportIndex);row.addProperty("tick",lastHudTick);
            row.add("before",save(before,"hud-"+viewportIndex+"-before.png"));row.add("after",save(after,"hud-"+viewportIndex+"-after.png"));HUD.add(row);
        }catch(Exception error){failures++;var row=new JsonObject();row.addProperty("passed",false);HUD.add(row);}
    }
    private static JsonObject save(NativeImage image,String name)throws Exception {
        var path=output.resolve(name);image.writeToFile(path);var a=artifact(path);ARTIFACTS.add(a);return a;
    }
    public static void captureMeleeStage() {
        if(!active()||!melee()||stage!=3||MELEE_FRAMES.size()>=32)return;
        var mc=Minecraft.getInstance();long tick=mc.level.getGameTime();if(lastMeleeTick!=Long.MIN_VALUE && tick-lastMeleeTick<5)return;
        var caster=owner();var target=mc.level.getEntity(shooterId);
        if(caster==null||!(target instanceof UnitEntity victim)
                ||caster.getSpecialAttackPhase()!=dev.capsulearena.combat.SpecialAttackPhase.CINEMATIC
                ||!dev.capsulearena.client.renderer.ArenaCinematicStageRenderer.lastDrawn().containsAll(Set.of(ownerId,shooterId)))return;
        var profile=caster.getUnitDefinition().getSourceMovementProfile();
        var contact=dev.capsulearena.combat.SourceSpecialMeleeContact.sphere(caster.position(),caster.getLookAngle(),profile.unitScaleRaw25B());
        var vp=victim.getUnitDefinition().getSourceMovementProfile();
        var sphere=dev.capsulearena.combat.SourceMeleeCollision.resolveTargetUnitSphere(victim.position(),vp.unitScaleRaw25B(),vp.unitExtentRaw31E(),vp.unitCollisionCenterYRaw322());
        if(!contact.intersects(sphere))return; // tracking/correction packets may still be interpolating; do not move actors
        lastMeleeTick=tick;
        try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            var row=new JsonObject();row.addProperty("tick",tick);row.addProperty("caster",ownerId);row.addProperty("victim",shooterId);
            row.addProperty("casterZ",caster.getZ());row.addProperty("victimZ",victim.getZ());row.addProperty("distance",caster.distanceTo(victim));
            row.addProperty("sourceSphereContact",true);row.addProperty("bothActualRenderersSubmitted",true);
            row.addProperty("casterAnimation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(ownerId)));
            meleeAnimations.add(String.valueOf(UnitMeshRenderer.lastRenderedAnimation(ownerId)));
            row.addProperty("victimAnimation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(shooterId)));
            row.add("framebuffer",save(image,"melee-"+MELEE_FRAMES.size()+".png"));MELEE_FRAMES.add(row);meleeFrames++;
        }catch(Exception error){failures++;}
    }
    private static JsonObject artifact(Path path)throws Exception {
        var a=new JsonObject();var root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath();
        a.addProperty("path",root.relativize(path).toString().replace('\\','/'));
        a.addProperty("sha256",HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));return a;
    }
    public static void cleanup() {
        if(restoring||!saved)return;restoring=true;ticks=0;
        ArenaRuntimeTests.releasePrimaryAttack();
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
        if(beforeParticles!=null){beforeParticles.close();beforeParticles=null;}if(beforeHud!=null){beforeHud.close();beforeHud=null;}
        var mc=Minecraft.getInstance();mc.options.guiScale().set(oldScale);mc.getWindow().setWindowed(oldWidth,oldHeight);mc.resizeDisplay();var id=mc.player.getUUID();
        work=server(() -> {var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);p.stopRiding();
            for(int actorId:new int[]{ownerId,shooterId}) {var e=p.serverLevel().getEntity(actorId);if(e!=null)e.discard();}
            p.setGameMode(oldMode);p.teleportTo(oldPosition.x,oldPosition.y,oldPosition.z);p.setYRot(oldYaw);p.setXRot(oldPitch);});
    }
    private static int finish() {
        try {
            var r=new JsonObject();r.addProperty("scenario",melee()?MELEE:SCENARIO);r.addProperty("passed",failures==0);
            r.addProperty("cleanupPassed",restoring&&work!=null&&work.isDone());r.addProperty("deathSeen",deathSeen);
            r.addProperty("bodyHidden",bodyHidden);r.addProperty("bodyRestored",bodyRestored);r.addProperty("deathTick",deathTick);
            r.addProperty("positiveEmitterTicks",positiveTicks.size());r.addProperty("births",SourceUnitDestructionVfx.births()-birthBaseline);
            r.addProperty("originalExplosionSoundChannels",destructionSounds.get());
            r.add("unitOwnedDestructionAudio",new GsonBuilder().create().toJsonTree(destructionAudioTrace));
            r.add("emitterFrames",FRAMES);r.add("hudFrames",HUD);r.addProperty("originalPixelParity",false);
            r.add("meleeFrames",MELEE_FRAMES);r.addProperty("pairedMeleeFrames",meleeFrames);
            r.addProperty("pairedCasterAnimationCount",meleeAnimations.size());
            r.addProperty("fixtureScope",melee()?"source-full-HP caster/victim, initial30000SP, real key4/attack input/C2S/approach/contact/S2C/cinematic render and source completion; not original pixels"
                    :"source-full-HP normal NPC rifle damage, synthetic AI requests, actual renderer/GUI/played sound channel; not local C2S weapon/input parity");
            if(output!=null){var p=output.resolve("receipt.json");Files.writeString(p,new GsonBuilder().setPrettyPrinting().create().toJson(r));ARTIFACTS.add(artifact(p));}
        }catch(Exception error){failures++;}
        SEALED_ARTIFACTS.put(melee()?MELEE:SCENARIO,List.copyOf(ARTIFACTS));
        done=true;return failures;
    }
}
