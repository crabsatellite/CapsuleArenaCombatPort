package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.ModEntities;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import org.lwjgl.glfw.GLFW;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Source HP/ammo fixtures, real public input -> C2S -> server combat -> S2C.
 * Arranging actors is synthetic; no test call performs damage, reload or cancel.
 * Synthetic attack KeyMapping is NOT a hardware MouseHandler button callback.
 */
public final class ArenaWorldCombatClientTest {
    public static final String FIRE = "runtime_input_world_fire_reload_kill";
    public static final String MELEE = "runtime_input_world_melee_reentry";
    public static final String AUDIO = "runtime_input_world_audio_channels";
    public static final String SP = "runtime_input_world_natural_sp_special";
    public static final String SWEEP = "runtime_input_world_melee_sweep";
    public static final String MCA = "runtime_input_world_mca_cycles";
    private static int mcaCycles;
    private static boolean directSwingObserved, trackingDuringSweep;
    private static float sweepStartYaw, sweepEndYaw;
    private static int naturalKills, naturalShotCount;
    private static long naturalCallbacksBefore, naturalCameraFramesBefore;
    private static long naturalCameraSessionsBefore, naturalCameraCleanupBefore, naturalCameraInvocationsBefore;
    private static long naturalCameraFrames, naturalCameraSessions, naturalCameraCleanup, naturalCameraInvocations;
    private static boolean naturalSpecialDamage;
    private static final Map<String,java.util.concurrent.atomic.AtomicInteger> AUDIO_CHANNELS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Queue<net.minecraft.client.resources.sounds.SoundInstance> AUDIO_SOUNDS = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static int audioActiveAfterReset, audioStopRequests;
    private static volatile double audioFloor;
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> AUDIO_LISTENER = event -> {
        var idScope=System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"");
        if (!AUDIO.equals(idScope) && !SWEEP.equals(idScope) && !MCA.equals(idScope)) return;
        var id=event.getSound().getLocation();
        if (id.getNamespace().equals(ContentIdentity.namespace()) && id.getPath().startsWith((ContentIdentity.root()+".sfx."))) {
            AUDIO_SOUNDS.add(event.getSound());
            AUDIO_CHANNELS.computeIfAbsent(id.toString(),ignored->new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet();
        }
        else if (id.getNamespace().equals("minecraft") && id.getPath().endsWith(".step")
                && Math.abs(event.getSound().getX()-0.5)<1.0 && Math.abs(event.getSound().getY()-audioFloor)<3.0
                && event.getSound().getZ()>=0 && event.getSound().getZ()<80)
            AUDIO_CHANNELS.computeIfAbsent("owned-lane-vanilla-step",ignored->new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet();
    };
    private static boolean audioListenerRegistered, audioDashObserved;
    private static long audioStartedTick;
    private static double audioWalkDistance, audioBoostDistance;
    private static final Map<String,List<JsonObject>> ARTIFACTS = new HashMap<>();
    private static final List<UUID> owned = new ArrayList<>();
    private static String scenario;
    private static int stage, ticks, failures, ownerId, targetId, partialAmmo, shots, soundStart;
    private static long partialStart, emptyTick, lastShotTick;
    private static float targetInitialHp, firstHitHp;
    private static Vec3 walkStart;
    private static double moved;
    private static float turnStart, turnEnd;
    private static List<ItemStack> inventory;
    private static int selected;
    private static GameType gameType;
    private static Vec3 playerPosition;
    private static float playerYaw, playerPitch;
    private static boolean arranged, restoring, done, cleanupPassed;
    private static CompletableFuture<Void> action, restore;
    private static CompletableFuture<Sample> pending;
    private static Sample sample;
    // Server-thread-only reference preserves the natural lethal hit's provenance
    // after tickDeath removes the actor from the level in that same update.
    private static UnitEntity serverTarget;
    private static JsonArray trace;
    private static Path output;

    private ArenaWorldCombatClientTest() {}
    public static boolean handles(String id) { return FIRE.equals(id) || MELEE.equals(id) || AUDIO.equals(id) || SP.equals(id) || SWEEP.equals(id) || MCA.equals(id); }
    public static List<JsonObject> artifacts(String id) { return ARTIFACTS.getOrDefault(id,List.of()); }

    public static void resetForScenario(String id) {
        if (!handles(id)) throw new IllegalArgumentException(id);
        scenario=id; stage=ticks=failures=shots=0; ownerId=targetId=-1;
        arranged=restoring=done=cleanupPassed=false; pending=null; action=restore=null;
        inventory=null; owned.clear(); trace=new JsonArray(); sample=null; serverTarget=null; moved=0;
        ARTIFACTS.remove(id);
        if(audioListenerRegistered)net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO_LISTENER);
        audioListenerRegistered=audioDashObserved=false;AUDIO_CHANNELS.clear();audioWalkDistance=audioBoostDistance=0;
        AUDIO_SOUNDS.clear();audioActiveAfterReset=audioStopRequests=0;
        naturalKills=naturalShotCount=0;naturalSpecialDamage=false;
        mcaCycles=0;directSwingObserved=trackingDuringSweep=false;
    }

    public static Integer tick() {
        var mc=Minecraft.getInstance(); if(done)return failures;
        try {
            if(++ticks>500) throw new IllegalStateException("stage timeout " + stage);
            if(restoring) {
                if(restore==null || !restore.isDone())return null;
                restore.join();
                if(mc.player.getVehicle()!=null || mc.level.getEntity(ownerId)!=null || mc.level.getEntity(targetId)!=null)return null;
                if(AUDIO.equals(scenario) || SWEEP.equals(scenario) || MCA.equals(scenario)) {
                    // Keep listening through the removal fence so a late audio
                    // thread start is owned too. Stop exact instances, not all
                    // sounds, and prove SoundEngine no longer considers them active.
                    stopOwnedAudio();
                    audioActiveAfterReset=(int)AUDIO_SOUNDS.stream().filter(mc.getSoundManager()::isActive).count();
                    if(audioActiveAfterReset!=0)return null;
                }
                cleanupPassed=true; return finish();
            }
            if(stage==0) { arrange(); next(1); return null; }
            if(stage==1) {
                if(!action.isDone())return null; action.join();
                var g=current(); if(g==null || g.getId()!=ownerId || mc.level.getEntity(targetId)==null)return null;
                float yaw=SWEEP.equals(scenario)?180:0;
                mc.player.setYRot(yaw);mc.player.setXRot(0);g.setYRot(yaw);g.setXRot(0);
                sweepStartYaw=yaw;
                ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(SP.equals(scenario)?3:FIRE.equals(scenario)?2:0); next(2);return null;
            }
            sample=poll(); if(sample==null)return null;
            if(sample.ownerPresent() && !sample.ownerAlive())throw new IllegalStateException("fixture pilot unexpectedly destroyed");
            recordSample(mc);
            if(stage==2) {
                var g=current();int slot=SP.equals(scenario)?3:FIRE.equals(scenario)?2:0;
                if(g==null || g.getWeaponSlot()!=slot || sample.slot()!=slot || sample.state()!=AttackState.IDLE || ticks<8)return null;
                targetInitialHp=sample.hp();soundStart=sample.sound();
                if(SP.equals(scenario)) {
                    if(sample.sp()!=0 || sample.specialConsume()!=0)throw new IllegalStateException("new world mech did not start with zero SP");
                    ArenaRuntimeTests.pressPrimaryAttack(3);next(3);return null;
                }
                if(AUDIO.equals(scenario)) {
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(AUDIO_LISTENER);audioListenerRegistered=true;
                    walkStart=g.position();audioStartedTick=sample.tick();
                    ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),GLFW.GLFW_PRESS);next(3);return null;
                }
                if(FIRE.equals(scenario) && (sample.ammo()!=sample.maxAmmo() || sample.weapon()!=41003
                        || sample.delivery()!=WeaponDeliveryKind.RAPID_BALLISTIC || sample.reloadTicks()!=80))
                    throw new IllegalStateException("unit 10001 source Vulcan fixture mismatch");
                if(SWEEP.equals(scenario) || MCA.equals(scenario)) {
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(AUDIO_LISTENER);audioListenerRegistered=true;
                }
                ArenaRuntimeTests.pressPrimaryAttack(FIRE.equals(scenario)?10_000:4);next(3);return null;
            }
            if(SWEEP.equals(scenario))sweep(mc);else if(MCA.equals(scenario))mca(mc);
            else if(SP.equals(scenario))naturalSp(mc);else if(AUDIO.equals(scenario))audio(mc);else if(FIRE.equals(scenario))fire(mc);else melee(mc);
            return null;
        } catch(Throwable error) {
            failures++;trace.add("FAIL: "+error);CapsuleArena.LOGGER.error("[Arena world combat] {} stage={}",scenario,stage,error);
            if(restoring || !arranged) {cleanupPassed=false;return finish();}
            cleanup();return null;
        }
    }

    private static void fire(Minecraft mc) {
        if(stage==3 && sample.sound()-soundStart>=5 && sample.ammo()<=sample.maxAmmo()-5) {
            if(sample.hp()!=targetInitialHp)throw new IllegalStateException("Vulcan empty-scene aim hit behind target");
            ArenaRuntimeTests.releasePrimaryAttack();next(4);
        } else if(stage==4 && sample.state()==AttackState.IDLE && ticks>=8) {
            partialAmmo=sample.ammo();partialStart=sample.tick();soundStart=sample.sound();
            if(partialAmmo<=0 || partialAmmo>=sample.maxAmmo())throw new IllegalStateException("missing partly spent magazine");
            event("held-fire-repeated",sample.maxAmmo()-partialAmmo);next(5);
        } else if(stage==5) {
            if(sample.ammo()!=partialAmmo || sample.reloadProgress()!=0 || sample.sound()!=soundStart)
                throw new IllegalStateException("partial magazine regenerated or release kept firing");
            if(sample.tick()-partialStart>=85) {
                event("partial-magazine-no-regeneration",sample.tick()-partialStart);
                ArenaRuntimeTests.pressPrimaryAttack(10_000);next(6);
            }
        } else if(stage==6 && sample.ammo()==0) {
            ArenaRuntimeTests.releasePrimaryAttack();emptyTick=sample.tick();
            event("actual-held-fire-empty-magazine",sample.reloadProgress());next(7);
        } else if(stage==7) {
            if(sample.ammo()!=0 && sample.ammo()!=sample.maxAmmo())throw new IllegalStateException("empty-magazine reload returned a partial magazine");
            if(sample.ammo()==sample.maxAmmo()) {
                if(sample.tick()-emptyTick<70 || sample.reloadProgress()!=0)throw new IllegalStateException("premature or uncleared source reload");
                event("natural-full-magazine-restored",sample.tick()-emptyTick);
                action=new CompletableFuture<>();var id=mc.player.getUUID();
                mc.getSingleplayerServer().execute(()->{
                    try {var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);
                        var g=(UnitEntity)p.serverLevel().getEntity(ownerId);
                        var t=p.serverLevel().getEntity(targetId);t.setPos(g.getX(),g.getY(),g.getZ()+10);
                        action.complete(null);
                    }catch(Throwable e){action.completeExceptionally(e);}
                });next(8);
            }
        } else if(stage==8 && action.isDone()) {
            action.join();var t=mc.level.getEntity(targetId);var g=current();
            if(t==null || g==null || t.getZ()<=g.getZ())return;
            mc.player.setYRot(0);mc.player.setXRot(0);ArenaKeyboardFixture.tapSlot(1);next(9);
        } else if(stage==9 && sample.slot()==1 && current().getWeaponSlot()==1 && ticks>=8) {
            if(sample.weapon()!=41002)throw new IllegalStateException("key2 did not select source beam rifle");
            lastShotTick=-100;next(10);
        } else if(stage==10) {
            if(sample.hp()<targetInitialHp && sample.hitWeapon()!=41002)throw new IllegalStateException("damage came from a foreign weapon");
            if(!sample.targetAlive()) {ArenaRuntimeTests.releasePrimaryAttack();event("natural-source-weapon-lethal-hit",sample.hp());next(11);return;}
            if(sample.state()==AttackState.IDLE && sample.cooldown()==0 && sample.tick()-lastShotTick>=8) {
                if(++shots>20)throw new IllegalStateException("rifle failed to naturally kill source-HP target");
                lastShotTick=sample.tick();ArenaRuntimeTests.pressPrimaryAttack(3);
            }
        } else if(stage==11 && !sample.targetPresent() && mc.level.getEntity(targetId)==null) {
            event("natural-world-destruction-S2C-removal",shots);cleanup();
        }
    }

    private static void melee(Minecraft mc) {
        if(stage==3 && sample.hp()<targetInitialHp && sample.state()==AttackState.MELEE_ATTACK) {
            if(sample.hitWeapon()!=41001)throw new IllegalStateException("first melee hit has wrong source weapon");
            firstHitHp=sample.hp();ArenaRuntimeTests.releasePrimaryAttack();ArenaKeyboardFixture.tapSlot(1);
            event("first-melee-contact-key2-sheath",firstHitHp);next(4);
        } else if(stage==4 && sample.slot()==1 && sample.state()==AttackState.IDLE && current().getWeaponSlot()==1) {
            walkStart=current().position();turnStart=mc.player.getYRot();
            ArenaKeyboardFixture.key(mc.options.keyLeft.getKey().getValue(),GLFW.GLFW_PRESS);next(5);
        } else if(stage==5) {
            if(sample.hp()!=firstHitHp)throw new IllegalStateException("sheathed melee caused an extra hit");
            ((SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(4,0,1.0/20.0);
            if(ticks>=10) {
                ArenaKeyboardFixture.key(mc.options.keyLeft.getKey().getValue(),GLFW.GLFW_RELEASE);
                moved=current().position().distanceTo(walkStart);turnEnd=mc.player.getYRot();
                if(moved<1 || Math.abs(net.minecraft.util.Mth.wrapDegrees(turnEnd-turnStart))<1)
                    throw new IllegalStateException("sheath did not unlock real movement plus mouse turning");
                event("post-sheath-strafe-and-source-mouse",moved);ArenaKeyboardFixture.tapSlot(0);next(6);
            }
        } else if(stage==6 && sample.slot()==0 && sample.state()==AttackState.IDLE && ticks>=20) {
            // Re-entry is an actual player-input request, not sourceHit/helper damage.
            // Hold a deterministic server tick fence after carried-slot S2C
            // selection and the previous primary-release edge.
            ArenaRuntimeTests.pressPrimaryAttack(4);next(7);
        } else if(stage==7 && sample.hp()<firstHitHp) {
            if(sample.hitWeapon()!=41001)throw new IllegalStateException("melee re-entry provenance mismatch");
            event("key1-melee-reentry-natural-hit",sample.hp());ArenaRuntimeTests.releasePrimaryAttack();
            if(!sample.targetAlive())next(8);else cleanup();
        } else if(stage==8 && !sample.targetPresent() && mc.level.getEntity(targetId)==null) {
            event("reentry-natural-world-kill-S2C-removal",0);cleanup();
        }
    }
    private static void turnToward(Minecraft mc,float desiredYaw) {
        var g=current();var profile=SourceMouseProfile.load();
        float error=net.minecraft.util.Mth.wrapDegrees(desiredYaw-mc.player.getYRot());
        double denominator=g.getSourceCameraInputScale()*(profile.mouseSettingRaw208()*30.0+150.0);
        int dx=(int)Math.round(Math.toRadians(error)*denominator*.75);
        ((SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(dx,0,1.0/60.0);
    }
    private static void sweep(Minecraft mc) {
        if(stage==3) {
            trackingDuringSweep|=sample.state()==AttackState.LOCK_ON || sample.state()==AttackState.MELEE_TRACKING;
            directSwingObserved|=sample.state()==AttackState.MELEE_ATTACK && current().getMeleeTargetId()<0;
            if(directSwingObserved)turnToward(mc,0);
            if(sample.hp()<targetInitialHp) {
                if(trackingDuringSweep || !directSwingObserved || sample.hitWeapon()!=41001)
                    throw new IllegalStateException("sweep used automatic backwards tracking or wrong source contact");
                sweepEndYaw=mc.player.getYRot();
                if(Math.abs(net.minecraft.util.Mth.wrapDegrees(sweepEndYaw-sweepStartYaw))<90)
                    throw new IllegalStateException("sweep did not consume actual large mouse turn");
                event("look-away-direct-swing-real-mouse-swept-contact",sample.hp());
                ArenaRuntimeTests.releasePrimaryAttack();next(4);
            }
        }else if(stage==4 && sample.state()==AttackState.IDLE && ticks>=8)cleanup();
    }
    private static void mca(Minecraft mc) {
        if(stage==3 && sample.hp()<targetInitialHp) {
            if(sample.hitWeapon()!=41001)throw new IllegalStateException("MCA source contact differs");
            firstHitHp=sample.hp();ArenaRuntimeTests.releasePrimaryAttack();ArenaKeyboardFixture.tapSlot(1);next(4);
        }else if(stage==4 && sample.slot()==1 && current().getWeaponSlot()==1 && sample.state()==AttackState.IDLE) {
            walkStart=current().position();turnStart=mc.player.getYRot();
            ArenaKeyboardFixture.key(mc.options.keyRight.getKey().getValue(),GLFW.GLFW_PRESS);next(5);
        }else if(stage==5) {
            if(sample.hp()!=firstHitHp)throw new IllegalStateException("cancelled melee leaked another contact");
            turnToward(mc,15);
            if(ticks>=4) {
                ArenaKeyboardFixture.key(mc.options.keyRight.getKey().getValue(),GLFW.GLFW_RELEASE);
                moved+=current().position().distanceTo(walkStart);turnEnd=mc.player.getYRot();
                ArenaKeyboardFixture.tapSlot(0);next(6);
            }
        }else if(stage==6 && sample.slot()==0 && current().getWeaponSlot()==0 && sample.state()==AttackState.IDLE && ticks>=8) {
            targetInitialHp=sample.hp();ArenaRuntimeTests.pressPrimaryAttack(4);next(7);
        }else if(stage==7 && sample.hp()<targetInitialHp) {
            if(sample.hitWeapon()!=41001 || moved<.5)throw new IllegalStateException("MCA actual move/re-entry contact missing");
            mcaCycles++;event("MCA-cycle-contact",mcaCycles);ArenaRuntimeTests.releasePrimaryAttack();
            if(mcaCycles>=2) {next(8);return;}
            firstHitHp=sample.hp();ArenaKeyboardFixture.tapSlot(1);next(4);
        }else if(stage==8 && sample.state()==AttackState.IDLE && current().getSyncedAttackFsmState()==AttackState.IDLE && ticks>=8)cleanup();
    }

    private static void audio(Minecraft mc) {
        if(stage==3 && sample.tick()-audioStartedTick>=40) {
            audioWalkDistance=current().position().distanceTo(walkStart);
            if(audioWalkDistance<8 || audioChannels((ContentIdentity.root()+".sfx.0002"))<2)
                throw new IllegalStateException("actual walk/OBS footstep channels missing: distance="+audioWalkDistance+" counts="+AUDIO_CHANNELS);
            event("real-W-source-footstep-channels",audioChannels((ContentIdentity.root()+".sfx.0002")));
            ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),GLFW.GLFW_RELEASE);next(4);
        } else if(stage==4 && ticks>=4) {
            ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),GLFW.GLFW_PRESS);next(5);
        } else if(stage==5 && ticks>=2) {
            ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),GLFW.GLFW_RELEASE);next(6);
        } else if(stage==6 && ticks>=2) {
            walkStart=current().position();audioStartedTick=sample.tick();
            ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),GLFW.GLFW_PRESS);next(7);
        } else if(stage==7) {
            audioDashObserved|=current().getMovementState()==UnitEntity.STATE_DASH;
            if(sample.tick()-audioStartedTick>=20) {
                audioBoostDistance=current().position().distanceTo(walkStart);
                if(!audioDashObserved || audioBoostDistance<10 || audioChannels((ContentIdentity.root()+".sfx.0064"))<1)
                    throw new IllegalStateException("actual double-W/boost audio channels missing: distance="+audioBoostDistance+" counts="+AUDIO_CHANNELS);
                event("real-double-W-source-boost-channels",audioChannels((ContentIdentity.root()+".sfx.0064")));
                ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),GLFW.GLFW_RELEASE);next(8);
            }
        } else if(stage==8 && ticks>=20) {
            if(audioChannels("owned-lane-vanilla-step")!=0)throw new IllegalStateException("vanilla block footsteps leaked into the source mech audio lane");
            ArenaKeyboardFixture.tapSlot(1);next(9);
        } else if(stage==9 && sample.slot()==1 && sample.state()==AttackState.IDLE && ticks>=8) {
            ArenaRuntimeTests.pressPrimaryAttack(4);next(10);
        } else if(stage==10 && sample.state()==AttackState.IDLE && ticks>=20 && audioChannels((ContentIdentity.root()+".sfx.0003"))>=1) {
            event("real-key2-source-rifle-OBS-audio-channel",audioChannels((ContentIdentity.root()+".sfx.0003")));
            ArenaKeyboardFixture.tapSlot(2);next(11);
        } else if(stage==11 && sample.slot()==2 && sample.state()==AttackState.IDLE && ticks>=8) {
            ArenaRuntimeTests.pressPrimaryAttack(30);next(12);
        } else if(stage==12 && ticks>=32) {
            ArenaRuntimeTests.releasePrimaryAttack();next(13);
        } else if(stage==13 && sample.state()==AttackState.IDLE && ticks>=8 && audioChannels((ContentIdentity.root()+".sfx.0045"))>=2) {
            event("real-held-key3-source-vulcan-OBS-audio-channels",audioChannels((ContentIdentity.root()+".sfx.0045")));
            ArenaKeyboardFixture.tapSlot(0);next(14);
        } else if(stage==14 && sample.slot()==0 && sample.state()==AttackState.IDLE && ticks>=8) {
            ArenaRuntimeTests.pressPrimaryAttack(4);next(15);
        } else if(stage==15 && sample.state()==AttackState.IDLE && ticks>=30 && audioChannels((ContentIdentity.root()+".sfx.0030"))>=1) {
            if(audioChannels("owned-lane-vanilla-step")!=0)throw new IllegalStateException("vanilla step channel leaked");
            event("real-key1-source-melee-OBS-audio-channel",audioChannels((ContentIdentity.root()+".sfx.0030")));cleanup();
        }
    }

    private static int audioChannels(String id) {
        var value=AUDIO_CHANNELS.get(id.equals("owned-lane-vanilla-step")?id:(ContentIdentity.namespace()+":")+id);return value==null?0:value.get();
    }

    private static void naturalSp(Minecraft mc) {
        if(stage==3 && ticks>=15) {
            if(sample.sp()!=0 || sample.specialConsume()!=0 || sample.hp()!=targetInitialHp || sample.state()!=AttackState.IDLE)
                throw new IllegalStateException("zero-SP key4 changed combat state/damage/SP");
            event("actual-zero-SP-key4-rejected",0);ArenaKeyboardFixture.tapSlot(1);lastShotTick=-100;next(4);
        } else if(stage==4) {
            if(sample.sp()>=30000) {
                ArenaRuntimeTests.releasePrimaryAttack();event("natural-reported-hit-SP-full",sample.sp());
                if(!sample.targetAlive()) {replaceNaturalTarget(mc,5);} else next(5);
                return;
            }
            if(!sample.targetAlive()) {
                naturalKills++;event("natural-ordinary-world-kill",naturalKills);replaceNaturalTarget(mc,4);return;
            }
            if(sample.slot()==1 && current().getWeaponSlot()==1 && sample.state()==AttackState.IDLE && sample.cooldown()==0 && sample.tick()-lastShotTick>=8) {
                if(++naturalShotCount>40)throw new IllegalStateException("natural SP failed to fill from real player shots");
                lastShotTick=sample.tick();ArenaRuntimeTests.pressPrimaryAttack(3);
            }
        } else if(stage==5) {
            if(action!=null && !action.isDone())return;
            if(action!=null)action.join();
            if(sample.state()!=AttackState.IDLE || !sample.targetAlive())return;
            naturalCallbacksBefore=dev.capsulearena.client.camera.ArenaSpecialCameraController.completedNativeCallbacks();
            naturalCameraFramesBefore=dev.capsulearena.client.camera.ArenaSpecialCameraController.appliedFrames();
            naturalCameraSessionsBefore=dev.capsulearena.client.camera.ArenaSpecialCameraController.sessionStarts();
            naturalCameraCleanupBefore=dev.capsulearena.client.camera.ArenaSpecialCameraController.cleanupCount();
            naturalCameraInvocationsBefore=dev.capsulearena.client.camera.ArenaSpecialCameraController.sourceScriptInvocations();
            targetInitialHp=sample.hp();ArenaKeyboardFixture.tapSlot(3);next(6);
        } else if(stage==6 && sample.slot()==3 && current().getWeaponSlot()==3 && sample.state()==AttackState.IDLE && ticks>=8) {
            ArenaRuntimeTests.pressPrimaryAttack(4);next(7);
        } else if(stage==7) {
            naturalSpecialDamage|=sample.hp()<targetInitialHp;
            if(sample.specialConsume()==1 && sample.sp()==20000)eventOnce("natural-full-SP-key4-cost",20000);
            if(sample.specialConsume()==1 && sample.state()==AttackState.IDLE && ticks>=30
                    && current()!=null && current().getSyncedAttackFsmState()==AttackState.IDLE
                    && current().getSourceSp()==0
                    && !dev.capsulearena.client.camera.ArenaSpecialCameraController.active()) {
                long callbacks=dev.capsulearena.client.camera.ArenaSpecialCameraController.completedNativeCallbacks()-naturalCallbacksBefore;
                long frames=dev.capsulearena.client.camera.ArenaSpecialCameraController.appliedFrames()-naturalCameraFramesBefore;
                long sessions=dev.capsulearena.client.camera.ArenaSpecialCameraController.sessionStarts()-naturalCameraSessionsBefore;
                long cleanups=dev.capsulearena.client.camera.ArenaSpecialCameraController.cleanupCount()-naturalCameraCleanupBefore;
                long invocations=dev.capsulearena.client.camera.ArenaSpecialCameraController.sourceScriptInvocations()-naturalCameraInvocationsBefore;
                // Unit 10001's attributed legacy loop is not the newer authoritative
                // timeline's terminal-callback lane. Prove its real session,
                // script work, rendered frames and normal cleanup instead.
                if(!naturalSpecialDamage || sample.sp()!=0 || sessions!=1 || cleanups!=1 || invocations<1 || frames<10
                        || dev.capsulearena.client.camera.ArenaSpecialCameraController.active() || sample.before()!=30000 || sample.after()!=20000)
                    throw new IllegalStateException("natural SP special did not finish damage/camera/cost: callbacks="+callbacks+" sessions="+sessions+" cleanups="+cleanups+" frames="+frames+" damage="+naturalSpecialDamage);
                naturalCameraFrames=frames;naturalCameraSessions=sessions;naturalCameraCleanup=cleanups;naturalCameraInvocations=invocations;
                event("natural-special-damage-and-camera-complete",sessions);cleanup();
            }
        }
    }

    private static void eventOnce(String name,Number value) {
        for(var row:trace)if(row.isJsonObject() && row.getAsJsonObject().has("event") && name.equals(row.getAsJsonObject().get("event").getAsString()))return;
        event(name,value);
    }
    private static void replaceNaturalTarget(Minecraft mc,int nextStage) {
        ArenaRuntimeTests.releasePrimaryAttack();action=new CompletableFuture<>();var future=action;var id=mc.player.getUUID();
        mc.getSingleplayerServer().execute(()->{
            try{var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);var g=(UnitEntity)p.serverLevel().getEntity(ownerId);
                serverTarget=create(p.serverLevel(),g.getX(),g.getY(),g.getZ()+10);targetId=serverTarget.getId();future.complete(null);
            }catch(Throwable e){future.completeExceptionally(e);}
        });next(nextStage);pending=null;
    }

    private static void arrange() throws Exception {
        var mc=Minecraft.getInstance();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/world-combat-")+UUID.randomUUID());Files.createDirectories(output);
        action=new CompletableFuture<>();var id=mc.player.getUUID();
        mc.getSingleplayerServer().execute(()->{
            try {var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);var level=p.serverLevel();
                ArenaTestFixtures.requireDedicatedWorld(level);
                if(p.getVehicle()!=null)throw new IllegalStateException("fixture player already mounted");
                inventory=new ArrayList<>();for(int i=0;i<p.getInventory().getContainerSize();i++)inventory.add(p.getInventory().getItem(i).copy());
                selected=p.getInventory().selected;gameType=p.gameMode.getGameModeForPlayer();playerPosition=p.position();playerYaw=p.getYRot();playerPitch=p.getXRot();arranged=true;
                p.setGameMode(GameType.SURVIVAL);
                int floor=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,0,0);audioFloor=floor;
                var g=create(level,0.5,floor,0.5);ownerId=g.getId();
                var t=create(level,0.5,floor,SWEEP.equals(scenario)||MCA.equals(scenario)?3.5:MELEE.equals(scenario)||SP.equals(scenario)?10.5:-19.5);targetId=t.getId();serverTarget=t;
                p.teleportTo(0.5,floor,0.5);p.setYRot(0);p.setXRot(0);
                if(!p.startRiding(g,true))throw new IllegalStateException("fixture mount failed");
                action.complete(null);
            }catch(Throwable e){action.completeExceptionally(e);}
        });
    }

    private static UnitEntity create(net.minecraft.server.level.ServerLevel level,double x,double y,double z) {
        var g=ModEntities.UNIT_ENTITY.get().create(level);if(g==null)throw new IllegalStateException("mech construction failed");
        owned.add(g.getUUID());g.setUnitId("10001");g.moveTo(x,y,z,0,0);g.addTag(ArenaTestFixtures.TAG);g.setPersistenceRequired();
        if(!level.addFreshEntity(g))throw new IllegalStateException("mech admission failed");return g;
    }

    private static Sample poll() {
        var mc=Minecraft.getInstance();
        if(pending==null) {
            pending=new CompletableFuture<>();var future=pending;var id=mc.player.getUUID();
            mc.getSingleplayerServer().execute(()->{
                try {var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);var l=p.serverLevel();
                    var g=(UnitEntity)l.getEntity(ownerId);var present=l.getEntity(targetId)!=null;var t=serverTarget;
                    var w=g.getAttackFSM().getWeaponSlot(g.getWeaponSlot());
                    future.complete(new Sample(l.getGameTime(),true,g.isAlive(),g.getWeaponSlot(),g.getAttackFSM().getCurrentState(),w.getSourceWeaponId(),w.getDeliveryKind(),
                            w.getAmmoCurrent(),w.getAmmoMax(),w.getReloadProgress(),w.reloadTimeTicks,g.getWeaponSoundSequence(),g.getLastWeaponSoundId(),
                            g.getAttackFSM().getCooldownTimer(g.getWeaponSlot()),present,t!=null&&t.isAlive(),t==null?0:t.getHealth(),t==null?0:t.getLastHitWeaponId(),
                            g.getSourceSp(),g.getSpecialSpConsumeSequence(),g.getLastSpecialSpBefore(),g.getLastSpecialSpAfter()));
                }catch(Throwable e){future.completeExceptionally(e);}
            });return null;
        }
        if(!pending.isDone())return null;var result=pending.join();pending=null;return result;
    }

    private static void recordSample(Minecraft mc) {
        var row=new JsonObject();row.addProperty("stage",stage);row.addProperty("serverTick",sample.tick());row.addProperty("clientTick",mc.level.getGameTime());
        row.addProperty("slot",sample.slot());row.addProperty("state",sample.state().name());row.addProperty("weapon",sample.weapon());
        row.addProperty("ammo",sample.ammo());row.addProperty("maxAmmo",sample.maxAmmo());row.addProperty("reloadProgress",sample.reloadProgress());
        row.addProperty("soundSequence",sample.sound());row.addProperty("soundId",sample.soundId());row.addProperty("targetHp",sample.hp());
        row.addProperty("targetAlive",sample.targetAlive());row.addProperty("targetPresent",sample.targetPresent());row.addProperty("lastHitWeapon",sample.hitWeapon());
        row.addProperty("sp",sample.sp());row.addProperty("specialConsumeSequence",sample.specialConsume());row.addProperty("specialSpBefore",sample.before());row.addProperty("specialSpAfter",sample.after());
        var g=current();if(g!=null){row.addProperty("clientSlot",g.getWeaponSlot());row.addProperty("clientAmmo",g.getSyncedWeaponHudAmmoCurrent(sample.slot()));
            row.addProperty("clientSp",g.getSourceSp());
            row.addProperty("clientTargetHp",mc.level.getEntity(targetId) instanceof UnitEntity t?t.getHealth():0);
            var draw=dev.capsulearena.client.renderer.UnitMeshRenderer.lastActionDraw(g);row.addProperty("actualRendererObserved",draw!=null);}
        trace.add(row);
    }

    public static void cleanup() {
        if(!arranged || restoring)return;
        restoring=true;ticks=0;ArenaRuntimeTests.releasePrimaryAttack();
        var mc=Minecraft.getInstance();mc.options.keyLeft.setDown(false);mc.options.keyUp.setDown(false);
        if(AUDIO.equals(scenario) || SWEEP.equals(scenario) || MCA.equals(scenario))stopOwnedAudio();
        ArenaKeyboardFixture.key(mc.options.keyRight.getKey().getValue(),GLFW.GLFW_RELEASE);
        ArenaMouseInputController.endDeterministicTest();
        restore=new CompletableFuture<>();var future=restore;var id=mc.player.getUUID();
        mc.getSingleplayerServer().execute(()->{
            try {var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);var level=p.serverLevel();
                var actors=new ArrayList<Entity>();for(var e:level.getAllEntities())
                    if(owned.contains(e.getUUID()) || e instanceof ArenaProjectileEntity projectile && projectile.getOwner()!=null && owned.contains(projectile.getOwner().getUUID()))actors.add(e);
                if(p.getVehicle()!=null && owned.contains(p.getVehicle().getUUID()))p.stopRiding();actors.forEach(Entity::discard);
                p.setGameMode(gameType);for(int i=0;i<inventory.size();i++)p.getInventory().setItem(i,inventory.get(i));p.getInventory().selected=selected;
                p.connection.teleport(playerPosition.x,playerPosition.y,playerPosition.z,playerYaw,playerPitch);
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(selected));
                for(var e:level.getAllEntities())if(owned.contains(e.getUUID()))throw new IllegalStateException("owned fixture retained after reset");
                future.complete(null);
            }catch(Throwable e){future.completeExceptionally(e);}
        });
    }

    private static Integer finish() {
        if(audioListenerRegistered){net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO_LISTENER);audioListenerRegistered=false;}
        done=true;try {
            var receipt=new JsonObject();receipt.addProperty("schemaVersion",1);receipt.addProperty("scenario",scenario);
            receipt.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));receipt.addProperty("passed",failures==0&&cleanupPassed);
            receipt.addProperty("cleanupPassed",cleanupPassed);receipt.addProperty("inputScope","actual-KeyboardHandler-slots-and-movement; synthetic-attack-KeyMapping; actual-MouseHandler-motion; real-C2S-S2C");
            receipt.addProperty("fixtureScope","synthetic-source-full-HP-mech-pair; no-direct-damage-ammo-reload-cancel-or-kill-helper");
            receipt.addProperty("originalParityPassed",false);receipt.addProperty("connectedMultiplayerPassed",false);receipt.addProperty("fullCombatFeelPassed",false);
            receipt.addProperty("strafeDistance",moved);receipt.addProperty("yawChange",net.minecraft.util.Mth.wrapDegrees(turnEnd-turnStart));receipt.add("trace",trace);
            if(SWEEP.equals(scenario) || MCA.equals(scenario)) {
                receipt.addProperty("mcaCycles",mcaCycles);receipt.addProperty("directSwingObserved",directSwingObserved);
                receipt.addProperty("trackingDuringSweep",trackingDuringSweep);
                receipt.addProperty("sweepYawChange",net.minecraft.util.Mth.wrapDegrees(sweepEndYaw-sweepStartYaw));
                receipt.addProperty("activeOwnedSoundInstancesAfterReset",audioActiveAfterReset);
            }
            if(AUDIO.equals(scenario)) {
                var counts=new JsonObject();AUDIO_CHANNELS.forEach((id,n)->counts.addProperty(id,n.get()));
                receipt.add("actualAudioChannelStarts",counts);receipt.addProperty("audioWalkDistance",audioWalkDistance);
                receipt.addProperty("audioBoostDistance",audioBoostDistance);receipt.addProperty("audioDashObserved",audioDashObserved);
                receipt.addProperty("vanillaFootstepChannels",audioChannels("owned-lane-vanilla-step"));
                receipt.addProperty("ownedSoundInstanceCount",AUDIO_SOUNDS.size());
                receipt.addProperty("ownedSoundStopRequests",audioStopRequests);
                receipt.addProperty("activeOwnedSoundInstancesAfterReset",audioActiveAfterReset);
                receipt.addProperty("audioScope","actual-SoundEngine-channel-starts-under-silent-device; not-original-waveform-spatial-differential");
            }
            if(SP.equals(scenario)) {
                receipt.addProperty("naturalOrdinaryKills",naturalKills);receipt.addProperty("naturalShotCount",naturalShotCount);
                receipt.addProperty("naturalSpecialDamage",naturalSpecialDamage);
                receipt.addProperty("naturalCameraFrames",naturalCameraFrames);receipt.addProperty("naturalCameraSessions",naturalCameraSessions);
                receipt.addProperty("naturalCameraCleanup",naturalCameraCleanup);receipt.addProperty("naturalCameraInvocations",naturalCameraInvocations);
                receipt.addProperty("spScope","zero-to-full-from-real-player-hit-reports; no-setSourceSpForTest-or-SP-restore; normal-source-HP-targets");
            }
            var file=output.resolve("receipt.json");Files.writeString(file,new GsonBuilder().setPrettyPrinting().create().toJson(receipt)+"\n",StandardCharsets.UTF_8);
            var a=new JsonObject();a.addProperty("path",root().relativize(file).toString().replace('\\','/'));
            a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))));ARTIFACTS.put(scenario,List.of(a));
            CapsuleArena.LOGGER.info("[Arena world combat] {} passed={} cleanup={} receipt={}",scenario,failures==0&&cleanupPassed,cleanupPassed,file);
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("world combat receipt failed",e);}return failures;
    }

    private static UnitEntity current(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    private static void stopOwnedAudio() {
        for(var sound:AUDIO_SOUNDS){Minecraft.getInstance().getSoundManager().stop(sound);audioStopRequests++;}
    }
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static void next(int value){stage=value;ticks=0;pending=null;CapsuleArena.LOGGER.info("[Arena world combat] {} stage={}",scenario,stage);}
    private static void event(String name,Number value){var e=new JsonObject();e.addProperty("event",name);e.addProperty("value",value);trace.add(e);}
    private record Sample(long tick,boolean ownerPresent,boolean ownerAlive,int slot,AttackState state,int weapon,WeaponDeliveryKind delivery,
                          int ammo,int maxAmmo,float reloadProgress,int reloadTicks,int sound,String soundId,int cooldown,
                          boolean targetPresent,boolean targetAlive,float hp,int hitWeapon,int sp,int specialConsume,int before,int after) {}
}
