package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.ModEntities;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;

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

/** One implementation for representative ordinary delivery families. Arrange
 * normal source-HP world actors; act only through input/C2S, observe server/S2C.
 * These are operability checks, NOT corpus-wide model pixels or original parity. */
public final class ArenaDeliveryClientTest {
    public record Case(String unit, int slot, int weapon, WeaponDeliveryKind kind, double distance,String suffix) {
        public Case(String unit,int slot,int weapon,WeaponDeliveryKind kind,double distance){this(unit,slot,weapon,kind,distance,"");}
        public String scenario() { return "runtime_input_delivery_" + (suffix.isEmpty()?kind.getId():suffix); }
        public boolean materialAlpha(){return suffix.startsWith("material_alpha_");}
        public boolean materialObs(){return suffix.equals("obs_material_global");}
        public boolean persistence(){return suffix.equals("world_persistence");}
        public boolean nodePass(){return suffix.startsWith("node_");}
        public boolean nodeLifecycle(){return suffix.equals("node_lifecycle_unit17025");}
        public boolean impact(){return suffix.startsWith("impact_");}
        public boolean mobImpact(){return suffix.equals("impact_mob");}
        public boolean unit10058ShieldRegression(){return unit.equals("10058")&&kind==WeaponDeliveryKind.RAPID_BEAM&&!impact();}
        public boolean rapid() { return kind == WeaponDeliveryKind.RAPID_BEAM || kind == WeaponDeliveryKind.RAPID_BALLISTIC; }
        public boolean sourceHitWithoutHurtAction() { return weapon == 41002 || weapon == 41003; }
    }
    public static final List<Case> CASES = List.of(
            new Case("10001", 1, 41002, WeaponDeliveryKind.BEAM, 12),
            new Case("10058", 0, 45132, WeaponDeliveryKind.RAPID_BEAM, 12),
            new Case("10001", 2, 41003, WeaponDeliveryKind.RAPID_BALLISTIC, 12),
            new Case("10010", 2, 28982, WeaponDeliveryKind.LINEAR_UNGUIDED_PROJECTILE, 12),
            new Case("10006", 1, 41008, WeaponDeliveryKind.SCRIPTED_MISSILE, 12),
            new Case("10024", 2, 40137, WeaponDeliveryKind.HOMING_MISSILE, 12),
            new Case("10011", 2, 41024, WeaponDeliveryKind.PHYSICAL_RANGED, 12),
            new Case("10002", 1, 42009, WeaponDeliveryKind.SNIPER_BEAM, 12),
            new Case("10002", 2, 42010, WeaponDeliveryKind.SNIPER_PHYSICAL, 12),
            new Case("12003", 2, 40021, WeaponDeliveryKind.STATUS_PROJECTILE, 12),
            new Case("17026", 2, 45041, WeaponDeliveryKind.THROWN_MELEE, 3),
            new Case("22059",1,45247,WeaponDeliveryKind.SNIPER_BEAM,12,"material_alpha_fraction"),
            new Case("18024",1,28404,WeaponDeliveryKind.LINEAR_UNGUIDED_PROJECTILE,12,"material_alpha_near_one"),
            new Case("17049",1,42368,WeaponDeliveryKind.BEAM,12,"obs_material_global"),
            new Case("10001",1,41002,WeaponDeliveryKind.BEAM,12,"world_persistence"),
            new Case("10102",0,42964,WeaponDeliveryKind.RAPID_BEAM,12,"node_screen"),
            new Case("17048",1,42365,WeaponDeliveryKind.BEAM,12,"node_double_sided"),
            new Case("12031",1,45281,WeaponDeliveryKind.BEAM,12,"model_header_unit12031"),
            new Case("10001",1,41002,WeaponDeliveryKind.BEAM,12,"impact_rifle"),
            new Case("11023",2,40140,WeaponDeliveryKind.BEAM,12,"impact_no_trace"),
            new Case("10058",0,45132,WeaponDeliveryKind.RAPID_BEAM,12,"impact_rapid"),
            new Case("10001",1,41002,WeaponDeliveryKind.BEAM,12,"impact_mob"),
            new Case("17025",1,45038,WeaponDeliveryKind.CHAIN_ARM,12,"node_lifecycle_unit17025"),
            new Case("10001",1,41002,WeaponDeliveryKind.BEAM,12,"hit_words"),
            new Case("10001",1,41002,WeaponDeliveryKind.BEAM,12,"hit_words_normal"),
            new Case("10001",1,41002,WeaponDeliveryKind.BEAM,12,"hit_words_smash"),
            new Case("10001",1,41002,WeaponDeliveryKind.BEAM,12,"hit_words_crash"),
            new Case("10001",1,41002,WeaponDeliveryKind.BEAM,12,"shot_fx_unit10001"),
            new Case("11063",1,45257,WeaponDeliveryKind.BEAM,12,"shot_fx_unit11063"),
            new Case("14008",2,41133,WeaponDeliveryKind.HOMING_MISSILE,12,"launch_node_homing"),
            new Case("10010",2,28982,WeaponDeliveryKind.LINEAR_UNGUIDED_PROJECTILE,12,"model_scale_linear"),
            new Case("10024",2,40137,WeaponDeliveryKind.HOMING_MISSILE,12,"model_scale_homing"),
            new Case("14008",2,41133,WeaponDeliveryKind.HOMING_MISSILE,12,"model_scale_node_homing"),
            new Case("17026",2,45041,WeaponDeliveryKind.THROWN_MELEE,3,"model_scale_thrown"),
            new Case("10010",2,28982,WeaponDeliveryKind.LINEAR_UNGUIDED_PROJECTILE,12,"model_basis_linear"),
            new Case("14008",2,41133,WeaponDeliveryKind.HOMING_MISSILE,12,"model_basis_node_homing"),
            new Case("17026",2,45041,WeaponDeliveryKind.THROWN_MELEE,3,"model_basis_thrown"),
            new Case("10006",1,41008,WeaponDeliveryKind.SCRIPTED_MISSILE,12,"constructor_fx_fallback"),
            new Case("10010",2,28982,WeaponDeliveryKind.LINEAR_UNGUIDED_PROJECTILE,12,"constructor_fx_explicit"));
    private static final Map<String, List<JsonObject>> ARTIFACTS = new HashMap<>();
    private static Case active;
    private static int stage, ticks, failures, ownerId, targetId, ammoBefore, minimumAmmo, soundBefore;
    private static boolean arranged, restoring, done, cleanupPassed, actionRendered, movingActorRendered, damageSeen;
    private static boolean ordinaryRangedHitSoundSuppressed;
    private static int targetObsSoundBefore, targetReactionBefore;
    private static long firstDamageTick = -1;
    private static boolean targetObsSoundVerified;
    private static boolean nodeBankReselected;
    private static boolean nodeSpecialEntered;
    private static boolean movingFireAnimationObserved;
    private static int movingFireAnimationMismatchCount;
    private static long lastMovingFireDrawTick;
    private static long wordBirthBefore;
    private static CompletableFuture<Void> wordSeedFence;
    private static final com.google.gson.JsonArray shieldMeshDraws=new com.google.gson.JsonArray();
    private static long shieldMeshDrawTick=Long.MIN_VALUE;
    private static int leftFireSamples, rightFireSamples;
    private static boolean switchedToRight;
    private static int movingFirePhase, boostLeftFireSamples;
    private static long movingFirePhaseTick;
    private static final JsonArray shieldSpriteDraws=new JsonArray();
    private static long shieldSpriteDrawTick=Long.MIN_VALUE;
    private static com.mojang.blaze3d.platform.NativeImage shieldFaceBefore;
    private static JsonObject shieldFacePass;
    private static int shieldFacePassEffect=-1;
    private static JsonArray materialAlphaDraws=new JsonArray();
    private static JsonArray materialObsDraws=new JsonArray();
    private static long lastMaterialObsTick=Long.MIN_VALUE;
    private static JsonObject materialEmissionPass;
    private static JsonObject persistenceRoundtrip;
    private static boolean persistenceSynced;
    private static int sourceModelBlendSetups;
    private static boolean sourceModelBlendVerified;
    private static String stationaryFireAnimation = "";
    private static List<ItemStack> inventory;
    private static int selected;
    private static GameType mode;
    private static Vec3 playerPosition;
    private static float yaw, pitch;
    private static List<UUID> owned;
    private static List<Integer> removedIds;
    private static net.minecraft.world.entity.LivingEntity serverTarget;
    private static float targetHealthBefore;
    private static boolean mobDamageAttributed;
    private static CompletableFuture<Void> action, restore;
    private static CompletableFuture<Sample> pending;
    private static Sample sample;
    private static JsonArray trace;
    /** Real AFTER_PARTICLES framebuffer evidence for the user-reported rapid beam. */
    private static JsonArray framebufferFrames;
    private static int framebufferFrameCount;
    private static long lastFramebufferTick = Long.MIN_VALUE;
    private static int framebufferCaptureFailures;
    private static Path output;
    private static String declaredPrimarySound;
    private static dev.capsulearena.client.camera.SourceMouseProfile aimProfile;
    private static int aimStableSamples;
    private static boolean cameraAimedBeforeFire;
    private static float expectedSampledHpDamage = Float.NaN;
    private static float observedSampledHpDamage = Float.NaN;
    private static JsonArray actualModelScaleDraws=new JsonArray();
    private static JsonArray actualModelBasisDraws=new JsonArray();
    private static final java.util.Queue<net.minecraft.client.resources.sounds.SoundInstance> SOUNDS = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.Queue<JsonObject> OBS_AUDIO_PARAMETERS = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static boolean listenerRegistered;
    private static int activeSoundsAfterReset;
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> SOUND_LISTENER = event -> {
        var sound = event.getSound();
        // The batch rejects foreign combat actors in this dedicated world.
        // Restrict further to this pair's bounded arena, not all device audio.
        if (sound.getLocation().getNamespace().equals(ContentIdentity.namespace()) && Math.abs(sound.getX() - 0.5) < 80
                && Math.abs(sound.getZ() - 0.5) < 80) {
            SOUNDS.add(sound);
            if (sound instanceof dev.capsulearena.client.audio.SourceObsSoundInstance obs) {
                var parameters = obs.spatialParameters();
                var row = new JsonObject();
                row.addProperty("sound", sound.getLocation().toString());
                row.addProperty("nearRaw", parameters.nearRaw());
                row.addProperty("farRaw", parameters.farRaw());
                row.addProperty("sourceVolume", parameters.sourceVolume());
                row.addProperty("x", sound.getX()); row.addProperty("y", sound.getY()); row.addProperty("z", sound.getZ());
                OBS_AUDIO_PARAMETERS.add(row);
            }
        }
    };

    private ArenaDeliveryClientTest() {}
    public static boolean handles(String id) { return CASES.stream().anyMatch(c -> c.scenario().equals(id)); }
    public static List<JsonObject> artifacts(String id) { return ARTIFACTS.getOrDefault(id, List.of()); }
    public static void resetForScenario(String id) {
        active = CASES.stream().filter(c -> c.scenario().equals(id)).findFirst().orElseThrow();
        ArenaNodePassClientChecks.reset(active.suffix());
        ArenaImpactClientChecks.reset(active.suffix());
        stage = ticks = failures = 0; ownerId = targetId = -1;
        arranged = restoring = done = cleanupPassed = actionRendered = movingActorRendered = damageSeen = false;
        ordinaryRangedHitSoundSuppressed = false;
        targetObsSoundBefore = targetReactionBefore = 0;
        firstDamageTick = -1;
        targetObsSoundVerified = false;
        nodeBankReselected=false;
        nodeSpecialEntered=false;
        targetHealthBefore=0;mobDamageAttributed=false;
        movingFireAnimationObserved = false; leftFireSamples = rightFireSamples = 0;
        movingFireAnimationMismatchCount=0; lastMovingFireDrawTick=Long.MIN_VALUE;
        shieldMeshDraws.asList().clear();shieldMeshDrawTick=Long.MIN_VALUE;
        switchedToRight = false;
        movingFirePhase=0;boostLeftFireSamples=0;movingFirePhaseTick=0;
        shieldSpriteDraws.asList().clear();shieldSpriteDrawTick=Long.MIN_VALUE;
        if(shieldFaceBefore!=null)shieldFaceBefore.close();shieldFaceBefore=null;shieldFacePass=null;shieldFacePassEffect=-1;
        materialAlphaDraws=new JsonArray();sourceModelBlendSetups=0;sourceModelBlendVerified=false;
        materialObsDraws=new JsonArray();lastMaterialObsTick=Long.MIN_VALUE;
        materialEmissionPass=null;
        persistenceRoundtrip=null;persistenceSynced=false;
        stationaryFireAnimation = "";
        inventory = null; owned = new ArrayList<>(); removedIds = List.of(); trace = new JsonArray();
        framebufferFrames = new JsonArray(); framebufferFrameCount = 0;
        lastFramebufferTick = Long.MIN_VALUE; framebufferCaptureFailures = 0;
        action = restore = null; pending = null; sample = null; serverTarget = null;
        ARTIFACTS.remove(id);
        SOUNDS.clear(); OBS_AUDIO_PARAMETERS.clear(); activeSoundsAfterReset = 0;
        declaredPrimarySound = "";
        aimProfile = null; aimStableSamples = 0; cameraAimedBeforeFire = false;
        expectedSampledHpDamage = observedSampledHpDamage = Float.NaN;
        actualModelScaleDraws=new JsonArray();
        actualModelBasisDraws=new JsonArray();
    }

    public static Integer tick() {
        if (done) return failures;
        var mc = Minecraft.getInstance();
        try {
            if (++ticks > 300) throw new IllegalStateException("delivery timeout stage=" + stage);
            if (restoring) {
                if (!restore.isDone()) return null;
                restore.join();
                if (mc.player.getVehicle() != null || removedIds.stream().anyMatch(id -> mc.level.getEntity(id) != null)) return null;
                SOUNDS.forEach(mc.getSoundManager()::stop);
                activeSoundsAfterReset = (int) SOUNDS.stream().filter(mc.getSoundManager()::isActive).count();
                if (activeSoundsAfterReset != 0) return null;
                cleanupPassed = true;
                return finish();
            }
            if (stage == 0) { arrange(); next(1); return null; }
            if (stage == 1) {
                if (!action.isDone()) return null;
                action.join();
                var g = current();
                if (g == null || g.getId() != ownerId || mc.level.getEntity(targetId) == null) return null;
                mc.player.setYRot(0); mc.player.setXRot(0); g.setYRot(0); g.setXRot(0);
                aimProfile = dev.capsulearena.client.camera.SourceMouseProfile.load();
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(aimProfile);
                // A persistence test must observe the loaded slot/mount ACK,
                // not repair a failed selection by tapping a new weapon key.
                if(!active.persistence())ArenaKeyboardFixture.tapSlot(active.slot()); next(2); return null;
            }
            sample = poll();
            if (sample == null) return null;
            var g = current();
            if (g == null || !sample.ownerAlive()) throw new IllegalStateException("delivery pilot lost");
            observe(g);
            if(active.suffix().startsWith("shot_fx_"))ArenaSingleShotClientChecks.observe();
            if (stage == 2) {
                if (sample.slot() != active.slot() || g.getWeaponSlot() != active.slot() || sample.state() != AttackState.IDLE || ticks < 8) return null;
                if (sample.weapon() != active.weapon() || sample.kind() != active.kind() || sample.targetHp() != targetHealthBefore)
                    throw new IllegalStateException("source weapon/full HP fixture mismatch " + sample);
                if(active.persistence()) {
                    if(mc.player.getInventory().selected!=active.slot()||Math.abs(g.getHealth()-192f)>.001f
                            ||Math.abs(g.getSyncedSourceShieldCurrent()-23f)>.001f||g.getLockedTargetId()!=-1)
                        throw new IllegalStateException("loaded capacities/slot did not reach live pilot S2C state");
                    persistenceSynced=true;
                }
                ammoBefore = minimumAmmo = sample.ammo(); soundBefore = sample.sounds();
                declaredPrimarySound = sample.primarySound();
                if (active.sourceHitWithoutHurtAction() && !active.mobImpact()) {
                    var source = g.getAttackFSM().getWeaponSlot(active.slot()).getSourceProfile();
                    if (source.hurtTypeRaw() != 0 || source.stunBaseRaw() != 0 || source.stunFinalRaw() != 0
                            || source.specialFeatureId() != 0)
                        throw new IllegalStateException("zero-hurt weapon fixture differs from its authored input");
                }
                if (mc.level.getEntity(targetId) instanceof UnitEntity victim) {
                    // Baseline on the client immediately before the real
                    // attack; the integrated server and render thread share
                    // the OBS telemetry map, so an earlier server-side read
                    // can otherwise include fixture-load sounds.
                    targetObsSoundBefore = dev.capsulearena.animation.obs.ObsEventProcessor
                            .soundSequence(victim.getId());
                    targetReactionBefore = victim.getSourceReactionSequence();
                }
                // Public lock action, not a target-id setter; the original lock
                // resolver and C2S packet decide whether this target is legal.
                mc.options.keyUse.setDown(true); next(3);
            } else if (stage == 3) {
                if(active.suffix().equals("node_static_unit17025")||active.nodeLifecycle()) {
                    if(ticks==2)ArenaKeyboardFixture.key(mc.options.keyLeft.getKey().getValue(),org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    if(ticks<20)return null;
                    ArenaKeyboardFixture.key(mc.options.keyLeft.getKey().getValue(),org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                }
                if (ticks < 10) return null;
                if (!aimAtUnchangedTarget(g)) return null;
                cameraAimedBeforeFire = true;
                if(active.suffix().startsWith("hit_words_")) {
                    if(wordSeedFence==null) {
                        wordSeedFence=new CompletableFuture<>();var fence=wordSeedFence;int id=ownerId;
                        mc.getSingleplayerServer().execute(()->{
                            try {var owner=(UnitEntity)mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID()).serverLevel().getEntity(id);
                                if(!owner.setSourceAttackRandomSeedForTest(active.suffix().endsWith("smash")?10000:1))throw new IllegalStateException("srand fixture rejected");
                                fence.complete(null);
                            }catch(Throwable error){fence.completeExceptionally(error);}
                        });return null;
                    }
                    if(!wordSeedFence.isDone())return null;wordSeedFence.join();
                }
                if (active.unit10058ShieldRegression()) {
                    // Begin at naturally full boost; spending a whole rapid-fire
                    // burst first can legitimately exhaust the source gauge.
                    ArenaKeyboardFixture.key(mc.options.keyLeft.getKey().getValue(),org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    movingFirePhase=2;movingFirePhaseTick=g.level().getGameTime();next(6);return null;
                }
                if(active.suffix().startsWith("shot_fx_"))ArenaSingleShotClientChecks.begin(g,active.slot());
                if(active.suffix().equals("launch_node_homing")||active.suffix().equals("model_basis_node_homing"))
                    ArenaLaunchDirectionClientChecks.begin(g,active.slot());
                ArenaRuntimeTests.pressPrimaryAttack(active.rapid() ? 10_000 : 3); next(4);
            } else if(stage==6) {
                long now=g.level().getGameTime();int left=mc.options.keyLeft.getKey().getValue();
                advanceMovingFireInput(g);
                if(movingFirePhase==4&&g.getVisualMovementFsmState()==dev.capsulearena.movement.MovementState.BOOST_DASH
                        &&sample.state()==AttackState.IDLE) {
                    ArenaRuntimeTests.pressPrimaryAttack(10_000);movingFirePhase=5;movingFirePhaseTick=now;
                } else if(movingFirePhase==5&&boostLeftFireSamples>=3) {
                    ArenaRuntimeTests.releasePrimaryAttack();ArenaKeyboardFixture.key(left,org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    movingFirePhase=6;movingFirePhaseTick=now;
                } else if(movingFirePhase==6&&now-movingFirePhaseTick>=11&&sample.state()==AttackState.IDLE) {
                    // Outside the strict <30 source-update double-tap window.
                    ArenaKeyboardFixture.key(left,org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    ArenaRuntimeTests.pressPrimaryAttack(10_000);movingFirePhase=0;next(4);
                }
            } else if (stage == 4) {
                if (active.unit10058ShieldRegression()
                        && !switchedToRight && leftFireSamples >= 3) {
                    ArenaKeyboardFixture.key(mc.options.keyLeft.getKey().getValue(),org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    ArenaKeyboardFixture.key(mc.options.keyRight.getKey().getValue(),org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    switchedToRight = true;
                    movingFirePhase=1;
                }
                minimumAmmo = Math.min(minimumAmmo, sample.ammo());
                mobDamageAttributed|=sample.ownerDamage();
                boolean damageBefore = damageSeen;
                damageSeen |= sample.targetHp() < targetHealthBefore
                        && (active.mobImpact()?sample.ownerDamage():sample.hitWeapon() == active.weapon());
                if (!damageBefore && damageSeen) firstDamageTick = sample.tick();
                observeTargetHurtSound(mc);
                if (active.weapon() == 41002 && damageSeen) {
                    // Native damage-receipt code does not consume weapon +1461.
                    ordinaryRangedHitSoundSuppressed = g.getHitSoundSequence() == 0
                            && SOUNDS.stream().noneMatch(sound -> sound.getLocation().toString()
                            .equals((ContentIdentity.namespace()+":"+ContentIdentity.root()+".sfx.0156")));
                }
                if (damageSeen && (!active.rapid() || sample.sounds() - soundBefore >= 3)
                        &&(!active.impact()||!active.rapid()||ArenaImpactClientChecks.observedPixels())
                        && (!active.unit10058ShieldRegression()||leftFireSamples>=3&&rightFireSamples>=3&&boostLeftFireSamples>=3)) {
                    ArenaRuntimeTests.releasePrimaryAttack(); next(5);
                }
            } else if (stage == 5 && sample.state() == AttackState.IDLE
                    && g.getSyncedAttackFsmState() == AttackState.IDLE && ticks >= 8) {
                observeTargetHurtSound(mc);
                if(active.suffix().startsWith("model_scale_")&&actualModelScaleDraws.isEmpty())
                    throw new IllegalStateException("actual source model edge was never emitted at verified native scale");
                if(active.suffix().startsWith("model_basis_")&&actualModelBasisDraws.isEmpty())
                    throw new IllegalStateException("ordinary default/basis never reached production mesh emission");
                if((active.suffix().equals("launch_node_homing")||active.suffix().equals("model_basis_node_homing"))
                        &&(!ArenaLaunchDirectionClientChecks.passed()||!movingActorRendered))
                    throw new IllegalStateException("source node direction did not reach a rendered actual actor birth: "+ArenaLaunchDirectionClientChecks.result());
                if(active.suffix().startsWith("shot_fx_")&&!ArenaSingleShotClientChecks.result(minimumAmmo).get("passed").getAsBoolean())
                    throw new IllegalStateException("single-shot FX mismatch "+ArenaSingleShotClientChecks.result(minimumAmmo));
                if(active.suffix().startsWith("hit_words")) {
                    if(!ArenaHitWordClientChecks.passed()&&ticks<40)return null;
                    if(!ArenaHitWordClientChecks.passed())throw new IllegalStateException("natural contact did not submit visible native word pixels");
                    if(dev.capsulearena.client.hud.ArenaHitWordRenderer.birthCount()-wordBirthBefore!=(active.suffix().endsWith("crash")?2:1))
                        throw new IllegalStateException("one natural shot did not publish exactly one word");
                    if(dev.capsulearena.client.hud.ArenaHitWordRenderer.activeCount()>0&&ticks<80)return null;
                    if(dev.capsulearena.client.hud.ArenaHitWordRenderer.activeCount()>0)throw new IllegalStateException("native word failed to end naturally");
                    int expectedWord=active.suffix().endsWith("smash")?110002:active.suffix().endsWith("normal")?110001:110003;
                    var expectedIds=active.suffix().endsWith("crash")?java.util.Set.of(110007,110008):java.util.Set.of(expectedWord);
                    if(ArenaHitWordClientChecks.frames().asList().stream().flatMap(v->v.getAsJsonObject().getAsJsonArray("actualWordDraws").asList().stream())
                            .anyMatch(v->!expectedIds.contains(v.getAsJsonObject().get("gridId").getAsInt())))
                        throw new IllegalStateException("natural word producer did not enter requested kind "+expectedWord);
                    if(active.suffix().endsWith("crash")&&ArenaHitWordClientChecks.frames().asList().stream()
                            .flatMap(v->v.getAsJsonObject().getAsJsonArray("actualWordDraws").asList().stream())
                            .noneMatch(v->v.getAsJsonObject().get("gridId").getAsInt()==110008))
                        throw new IllegalStateException("actual shield depletion never drew source Crash");
                }
                if(active.impact()&&!ArenaImpactClientChecks.observedPixels()&&ticks<40)return null;
                if(active.suffix().startsWith("constructor_fx_")
                        &&(!ArenaImpactClientChecks.observedPixels()||!ArenaImpactClientChecks.constructorLifecyclePassed())) {
                    if(ticks<60)return null;
                    throw new IllegalStateException("native constructor effect missing pixels, duplicate controller, or failed natural detach/stop");
                }
                var target = mc.level.getEntity(targetId) instanceof net.minecraft.world.entity.LivingEntity t ? t : null;
                if (active.suffix().equals("hit_words_normal") || active.suffix().equals("hit_words_smash")) {
                    if (!(target instanceof UnitEntity victim)) throw new IllegalStateException("sampled HP victim absent");
                    int expectedPacket = active.suffix().equals("hit_words_normal") ? 990 : 1264;
                    expectedSampledHpDamage = dev.capsulearena.combat.ArenaDamageFormula.compute(
                            dev.capsulearena.data.ArenaStatAdapter.toMinecraftDamage(expectedPacket),
                            g.getUnitAttack(), victim.getUnitDefense(), g.getSourceDamageAffinity(victim));
                    observedSampledHpDamage = targetHealthBefore - sample.targetHp();
                    if (g.getLastAttackPacketDamageAfter() != expectedPacket
                            || Math.abs(observedSampledHpDamage - expectedSampledHpDamage) > .001f
                            || Math.abs(targetHealthBefore - victim.getHealth() - expectedSampledHpDamage) > .001f)
                        throw new IllegalStateException("sampled word/packet/serverHP/S2C HP diverged expected="
                                + expectedSampledHpDamage + " actual=" + observedSampledHpDamage);
                }
                if (target != null && (target.getHealth() >= targetHealthBefore
                        ||target instanceof UnitEntity suit&&suit.getLastHitWeaponId() != active.weapon())) return null;
                boolean primarySoundMatches = declaredPrimarySound.isBlank()
                        ? sample.sounds() == soundBefore : sample.sounds() > soundBefore;
                if (!damageSeen || !actionRendered || minimumAmmo >= ammoBefore || !primarySoundMatches)
                    throw new IllegalStateException("damage/render/ammo/audio causal evidence missing");
                if (target instanceof UnitEntity && !active.mobImpact()) {
                    if (!targetObsSoundVerified && ticks < 30) return null;
                    if (active.sourceHitWithoutHurtAction()) {
                        ArenaEvidenceCapture.still(active.scenario() + "-damage-without-hurt");
                    } else if (!targetObsSoundVerified) {
                        throw new IllegalStateException("target hurt OBS sound was not observed in the damage window");
                    }
                }
                if(active.suffix().equals("node_double_sided")) {
                    // Literal3127 Box01..14 are descendants of BS. Source groups
                    // are [BS,Tube_R,BS,BS]; ranged slot1 correctly hides BS.
                    // Reselect via the real slot key, never force node visibility.
                    ArenaKeyboardFixture.tapSlot(0);next(7);
                } else if(active.nodeLifecycle()) {
                    ArenaKeyboardFixture.tapSlot(3);next(8);
                } else cleanup();
            } else if(stage==7&&ticks>=8&&sample.slot()==0&&g.getWeaponSlot()==0
                    &&sample.state()==AttackState.IDLE) {
                nodeBankReselected=true;
                trace.add("actual slot0 C2S/S2C reselected original BS parent after causal ranged shot");
                cleanup();
            } else if(stage==8&&ticks>=8&&g.getWeaponSlot()==3&&sample.slot()==3
                    &&sample.state()==AttackState.IDLE) {
                ArenaRuntimeTests.pressPrimaryAttack(3);next(9);
            } else if(stage==9) {
                nodeSpecialEntered|=g.getSyncedAttackFsmState().name().startsWith("SPECIAL_");
                if(nodeSpecialEntered&&sample.state()==AttackState.IDLE
                        &&g.getSyncedAttackFsmState()==AttackState.IDLE&&ticks>=12) {
                    if(!ArenaNodePassClientChecks.lifecycleComplete())
                        throw new IllegalStateException("natural skill did not render the source SHOW/HIDE windows");
                    cleanup();
                }
            }
            return null;
        } catch (Throwable error) {
            failures++; trace.add("FAIL: " + error);
            CapsuleArena.LOGGER.error("[Arena delivery] {} stage={}", active.scenario(), stage, error);
            if (restoring || !arranged) return finish();
            cleanup(); return null;
        }
    }

    private static void observeTargetHurtSound(Minecraft mc) {
        if (!damageSeen || targetObsSoundVerified
                || !(mc.level.getEntity(targetId) instanceof UnitEntity victim)) return;
        if (active.sourceHitWithoutHurtAction()) {
            // The original zero-hurt command changes HP without starting a victim OBS action.
            boolean victimHurtChannelStarted = SOUNDS.stream().anyMatch(sound ->
                    sound instanceof dev.capsulearena.client.audio.SourceObsSoundInstance obs
                            && obs.sourceEvent() != null
                            && obs.sourceEvent().entityId() == victim.getId()
                            && "victim-hurt-obs".equals(obs.sourceEvent().producer()));
            if (victim.getSourceReactionSequence() != targetReactionBefore || victimHurtChannelStarted)
                throw new IllegalStateException("zero-hurt hit started an unexpected victim reaction");
            return;
        }
        int sequence = dev.capsulearena.animation.obs.ObsEventProcessor.soundSequence(victim.getId());
        if (sequence <= targetObsSoundBefore) return;
        String producer = dev.capsulearena.animation.obs.ObsEventProcessor
                .lastSoundProducer(victim.getId());
        long soundTick = dev.capsulearena.animation.obs.ObsEventProcessor
                .lastSoundTick(victim.getId());
        var position = dev.capsulearena.animation.obs.ObsEventProcessor
                .lastSoundPosition(victim.getId());
        boolean sourceProducer = "victim-hurt-obs".equals(producer);
        boolean sameWindow = firstDamageTick < 0 || Math.abs(soundTick - firstDamageTick) <= 3;
        boolean atVictim = position != null
                && victim.getBoundingBox().inflate(0.75)
                .contains(position[0], position[1], position[2]);
        if (!sourceProducer || !sameWindow || !atVictim) {
            throw new IllegalStateException("victim hurt OBS timing/position mismatch "
                    + "producer=" + producer + " soundTick=" + soundTick
                    + " damageTick=" + firstDamageTick + " position="
                    + java.util.Arrays.toString(position));
        }
        targetObsSoundVerified = true;
    }

    private static void advanceMovingFireInput(UnitEntity entity) {
        var mc=Minecraft.getInstance();long now=entity.level().getGameTime();
        int left=mc.options.keyLeft.getKey().getValue(),right=mc.options.keyRight.getKey().getValue();
        if(movingFirePhase==2&&now-movingFirePhaseTick>=2) {
            ArenaKeyboardFixture.key(left,org.lwjgl.glfw.GLFW.GLFW_RELEASE);
            movingFirePhase=3;movingFirePhaseTick=now;
        } else if(movingFirePhase==3&&now-movingFirePhaseTick>=2) {
            // Actual KeyboardHandler second press inside native <30 source updates.
            ArenaKeyboardFixture.key(left,org.lwjgl.glfw.GLFW.GLFW_PRESS);
            movingFirePhase=4;movingFirePhaseTick=now;
        }
    }

    /** Positive delivery cases must actually aim the production camera at
     * their unchanged victim. A lock is not a hit helper. Drive raw mouse
     * input through the ordinary filter/controller/C2S path, not pose setters. */
    private static boolean aimAtUnchangedTarget(UnitEntity owner) {
        var mc = Minecraft.getInstance();
        var target = mc.level.getEntity(targetId);
        if (!(target instanceof net.minecraft.world.entity.LivingEntity living)) return false;
        var camera = mc.gameRenderer.getMainCamera();
        var delta = living.getBoundingBox().getCenter().subtract(camera.getPosition());
        double wantedYaw = Math.toDegrees(Math.atan2(-delta.x, delta.z));
        double wantedPitch = -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z)));
        double denominator = owner.getSourceCameraInputScale() * (aimProfile.mouseSettingRaw208() * 30.0 + 150.0);
        int dx = (int)Math.round(Math.toRadians(net.minecraft.util.Mth.wrapDegrees((float)(wantedYaw - camera.getYRot()))) * denominator * .75);
        int dy = (int)Math.round(Math.toRadians(wantedPitch - camera.getXRot()) * denominator * .75);
        ((dev.capsulearena.client.camera.SourceMouseTestAccess)(Object)mc.mouseHandler)
                .capsulearena$injectMouseMotion(dx, aimProfile.invertMouseY() ? -dy : dy, 1f / 60f);
        boolean aligned = new Vec3(camera.getLookVector()).dot(delta.normalize()) >= Math.cos(Math.toRadians(.5));
        aimStableSamples = aligned ? aimStableSamples + 1 : 0;
        return aimStableSamples >= 3;
    }

    private static void arrange() throws Exception {
        var mc = Minecraft.getInstance();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/delivery-") + UUID.randomUUID()); Files.createDirectories(output);
        if(active.suffix().startsWith("hit_words")){
            wordSeedFence=null;
            wordBirthBefore=dev.capsulearena.client.hud.ArenaHitWordRenderer.birthCount();ArenaHitWordClientChecks.begin(output);
        }
        ArenaImpactClientChecks.setOutput(output);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(SOUND_LISTENER); listenerRegistered = true;
        action = new CompletableFuture<>(); var future = action; var player = mc.player.getUUID();
        mc.getSingleplayerServer().execute(() -> {
            try {
                var p = mc.getSingleplayerServer().getPlayerList().getPlayer(player); var level = p.serverLevel();
                ArenaTestFixtures.requireDedicatedWorld(level);
                if (p.getVehicle() != null) throw new IllegalStateException("fixture player already mounted");
                inventory = new ArrayList<>();
                for (int i = 0; i < p.getInventory().getContainerSize(); i++) inventory.add(p.getInventory().getItem(i).copy());
                selected = p.getInventory().selected; mode = p.gameMode.getGameModeForPlayer();
                playerPosition = p.position(); yaw = p.getYRot(); pitch = p.getXRot(); arranged = true;
                p.setGameMode(GameType.SURVIVAL);
                int floor = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 0, 0);
                var g = create(level, active.unit(), floor, 0.5); ownerId = g.getId();
                if(active.nodeLifecycle())g.setSourceSpForTest(30000);
                if(active.persistence()) {
                    g.setWeaponSlot(active.slot());g.setHealth(g.getMaxHealth()*.4f);
                    if(!g.getAttackFSM().getGuardSystem().restoreCapacity(23))throw new IllegalStateException("legal damaged shield arrangement");
                    var w=g.getAttackFSM().getWeaponSlot(active.slot());w.consumeAmmo();w.consumeAmmo();int ammo=w.getAmmoCurrent();
                    var saved=new net.minecraft.nbt.CompoundTag();if(!g.save(saved))throw new IllegalStateException("Entity.save refused");
                    var encoded=new java.io.ByteArrayOutputStream();net.minecraft.nbt.NbtIo.write(saved,new java.io.DataOutputStream(encoded));
                    var bytes=encoded.toByteArray();var path=output.resolve("world-suit.nbt");Files.write(path,bytes);
                    var decoded=net.minecraft.nbt.NbtIo.read(new java.io.DataInputStream(new java.io.ByteArrayInputStream(Files.readAllBytes(path))),
                            net.minecraft.nbt.NbtAccounter.unlimitedHeap());
                    var uuid=g.getUUID();int previousId=g.getId();g.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    var restored=net.minecraft.world.entity.EntityType.loadEntityRecursive(decoded,level,e->e);
                    if(!(restored instanceof UnitEntity loaded)||!loaded.getUUID().equals(uuid)
                            ||loaded.getWeaponSlot()!=active.slot()||loaded.getHealth()!=192f
                            ||loaded.getAttackFSM().getGuardSystem().getGuardHp()!=23f
                            ||loaded.getAttackFSM().getWeaponSlot(active.slot()).getAmmoCurrent()!=ammo
                            ||!level.addFreshEntity(loaded))throw new IllegalStateException("NBT bytes/factory/world capacity restore mismatch");
                    g=loaded;ownerId=loaded.getId();
                    persistenceRoundtrip=new JsonObject();persistenceRoundtrip.addProperty("nbt",root().relativize(path).toString().replace('\\','/'));
                    persistenceRoundtrip.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
                    persistenceRoundtrip.addProperty("oldEntityId",previousId);persistenceRoundtrip.addProperty("newEntityId",ownerId);
                    persistenceRoundtrip.addProperty("uuidPreserved",true);persistenceRoundtrip.addProperty("health",192);
                    persistenceRoundtrip.addProperty("shield",23);persistenceRoundtrip.addProperty("slot",active.slot());persistenceRoundtrip.addProperty("ammo",ammo);
                    persistenceRoundtrip.addProperty("scope","actual-NbtIo-disk-bytes-EntityType-load-world-replacement; not-full-chunk-disk-save-or-server-restart");
                }
                if(active.mobImpact()) {
                    // The reusable world is peaceful. Use an ordinary max-HP
                    // golem, rather than a hostile mob that despawns before
                    // client tracking; do not alter the world's difficulty.
                    var mob=net.minecraft.world.entity.EntityType.IRON_GOLEM.create(level);
                    if(mob==null)throw new IllegalStateException("vanilla mob construction failed");
                    owned.add(mob.getUUID());mob.setNoAi(true);mob.setPersistenceRequired();
                    mob.addTag(ArenaTestFixtures.TAG);mob.moveTo(0.5,floor,0.5+active.distance(),180,0);
                    if(!level.addFreshEntity(mob))throw new IllegalStateException("vanilla mob admission failed");
                    serverTarget=mob;
                } else serverTarget = create(level, active.suffix().startsWith("hit_words_")&&!active.suffix().endsWith("crash")?"10002":"10001", floor, 0.5 + active.distance());
                if(active.suffix().startsWith("hit_words_")) {
                    serverTarget.setYRot(180); // Source front class1; literal form10002 has zero shield capacity.
                    // Test srand fixture, not injected damage/words or original reseed parity.
                    dev.capsulearena.combat.SourceCrtRandomStreams.seedSession(p.getUUID(),active.suffix().endsWith("smash")?10000:1);
                }
                if(active.suffix().endsWith("crash")) {
                    serverTarget.setYRot(90); // Literal unit 10001 passive mode1 accepts original direction class4.
                    var suit=(UnitEntity)serverTarget;
                    if(!suit.getAttackFSM().getGuardSystem().restoreCapacity(1))throw new IllegalStateException("legal low shield fixture rejected");
                }
                targetId = serverTarget.getId();targetHealthBefore=serverTarget.getHealth();
                targetObsSoundBefore = serverTarget instanceof UnitEntity victim
                        ? dev.capsulearena.animation.obs.ObsEventProcessor.soundSequence(victim.getId()) : 0;
                p.teleportTo(0.5, floor, 0.5); p.setYRot(0); p.setXRot(0);
                if (!p.startRiding(g, true)) throw new IllegalStateException("fixture mount rejected");
                future.complete(null);
            } catch (Throwable error) { future.completeExceptionally(error); }
        });
    }
    private static UnitEntity create(net.minecraft.server.level.ServerLevel level, String unit, int floor, double z) {
        var g = ModEntities.UNIT_ENTITY.get().create(level);
        if (g == null) throw new IllegalStateException("mech construction failed");
        owned.add(g.getUUID()); g.setUnitId(unit); g.moveTo(0.5, floor, z, 0, 0);
        g.addTag(ArenaTestFixtures.TAG); g.setPersistenceRequired();
        if (!level.addFreshEntity(g)) throw new IllegalStateException("mech admission failed");
        return g;
    }
    private static Sample poll() {
        var mc = Minecraft.getInstance();
        if (pending == null) {
            pending = new CompletableFuture<>(); var future = pending;
            mc.getSingleplayerServer().execute(() -> {
                try {
                    var level = (net.minecraft.server.level.ServerLevel) serverTarget.level(); var g = (UnitEntity) level.getEntity(ownerId);
                    var w = g.getAttackFSM().getWeaponSlot(active.slot());
                    future.complete(new Sample(level.getGameTime(), g.isAlive(), g.getWeaponSlot(),
                            g.getAttackFSM().getCurrentState(), w.getSourceWeaponId(), w.getDeliveryKind(),
                            w.getAmmoCurrent(), g.getWeaponSoundSequence(), serverTarget.getHealth(),
                            serverTarget instanceof UnitEntity suit?suit.getLastHitWeaponId():-1,
                            w.getSourceProfile().soundPath(),serverTarget.getLastDamageSource()!=null
                                    &&serverTarget.getLastDamageSource().getEntity()==g));
                } catch (Throwable error) { future.completeExceptionally(error); }
            }); return null;
        }
        if (!pending.isDone()) return null;
        var value = pending.join(); pending = null; return value;
    }
    private static void observe(UnitEntity g) {
        var draw = UnitMeshRenderer.lastActionDraw(g);
        actionRendered |= draw != null && draw.state() == AttackState.RANGE_ATTACK;
        var renderedAnimation = UnitMeshRenderer.lastRenderedAnimation(g.getId());
        String renderedPath = renderedAnimation == null ? "" : renderedAnimation.getPath();
        if (active.unit10058ShieldRegression() && draw != null
                && draw.state() == AttackState.RANGE_ATTACK&&draw.renderTick()!=lastMovingFireDrawTick) {
            lastMovingFireDrawTick=draw.renderTick();
            var definition=g.getUnitDefinition();
            var expected=dev.capsulearena.client.animation.SourceRangedAnimationSelection.resolve(
                    definition,definition.getCombatWeapon(draw.activeSlot()),draw.movement(),draw.direction());
            if(expected!=null&&(draw.direction()==3||draw.direction()==4)) {
                boolean matching=expected.animation().equals(draw.animation())&&expected.action().equals(draw.sourceAction());
                if(matching) {
                    if(draw.movement()==dev.capsulearena.movement.MovementState.BOOST_DASH&&draw.direction()==4)boostLeftFireSamples++;
                    if(draw.movement()==dev.capsulearena.movement.MovementState.RUN&&draw.direction()==4)leftFireSamples++;
                    if(draw.movement()==dev.capsulearena.movement.MovementState.RUN&&draw.direction()==3)rightFireSamples++;
                    movingFireAnimationObserved=true;
                } else {
                    movingFireAnimationMismatchCount++;
                    stationaryFireAnimation=String.valueOf(draw.animation())+":"+draw.sourceAction();
                }
            }
        }
        for (var actor : g.level().getEntitiesOfClass(ArenaProjectileEntity.class, g.getBoundingBox().inflate(80), p -> p.getOwner() == g)) {
            movingActorRendered |= actor.isMovingDelivery() && actor.getClientRenderedFrames() > 0;
            if(active.suffix().startsWith("model_basis_")&&actualModelBasisDraws.isEmpty()) {
                var basis=dev.capsulearena.client.renderer.ArenaProjectileRenderer.lastModelOrientationDraw(actor.getId());
                if(basis==null)continue;
                // Compare the submitted linear basis. Inverting the unrelated
                // camera-relative translation introduces large-coordinate float
                // cancellation; it is not an orientation observation.
                double error=0;for(int i=0;i<12;i++)if(i%4!=3)
                    error=Math.max(error,Math.abs(basis.actualMatrix()[i]-basis.sourceMatrix()[i]));
                // Models with no default OBS retain native no-op, never fabricate ANI.
                var model=dev.capsulearena.client.model.ArenaModelManager.getModel(net.minecraft.resources.ResourceLocation
                        .fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/models/")+actor.getProjectileModelPath().replace('\\','/').substring(actor.getProjectileModelPath().replace('\\','/').lastIndexOf('/')+1).toLowerCase(java.util.Locale.ROOT)));
                boolean hasDefault=model!=null&&model.getObsDataStore().getAnimation("default")!=null;
                if(error>1e-6 || basis.weaponId()!=active.weapon() || (hasDefault&&!basis.action().equals("default")))
                    throw new IllegalStateException("production ordinary source basis/default mismatch "+basis+" error="+error);
                var row=new JsonObject();row.addProperty("actorId",actor.getId());row.addProperty("weaponId",basis.weaponId());
                row.addProperty("matrixError",error);row.addProperty("sourceAction",basis.action());row.addProperty("sourceFrame",basis.sourceFrame());
                row.addProperty("defaultActionPresent",hasDefault);row.addProperty("tick",basis.tick());
                var axes=new JsonArray();for(float v:basis.actualMatrix())axes.add(v);row.add("actualEmittedMatrix",axes);
                row.addProperty("scope","production pose at mesh emission plus native basis adapter; not original pixels");
                actualModelBasisDraws.add(row);
            }
            if(active.suffix().startsWith("model_scale_")&&actualModelScaleDraws.isEmpty()) {
                var scaleDraw=dev.capsulearena.client.renderer.ArenaProjectileRenderer.lastModelScaleDraw(actor.getId());
                if(scaleDraw==null)continue;
                var source=dev.capsulearena.combat.SourceMissileModelProfile.forWeapon(active.weapon());
                float expected=dev.capsulearena.combat.ArenaCombatSpatialAdapter.toMinecraftModelScale(source.scaleRaw());
                if(scaleDraw.weaponId()!=active.weapon()||scaleDraw.rawModelScale()!=source.scaleRaw()
                        ||Math.abs(scaleDraw.emittedEdgeScale()-expected)>1e-6f||actor.getClientSourceModelDrawCount()<1)
                    throw new IllegalStateException("actual mesh emission uses wrong native model scale "+scaleDraw);
                var row=new JsonObject();row.addProperty("actorId",scaleDraw.entityId());row.addProperty("weaponId",scaleDraw.weaponId());
                row.addProperty("sourceModelScaleRaw",source.scaleRaw());row.addProperty("expectedWorldScale",expected);
                row.addProperty("actualEmittedEdgeScale",scaleDraw.emittedEdgeScale());row.addProperty("renderTick",scaleDraw.tick());
                row.addProperty("scope","production mesh edge/pose emission, not original pixel/material acceptance");
                actualModelScaleDraws.add(row);
            }
        }
        var row = new JsonObject();
        row.addProperty("stage", stage); row.addProperty("serverTick", sample.tick()); row.addProperty("clientTick", g.level().getGameTime());
        row.addProperty("weapon", sample.weapon()); row.addProperty("kind", sample.kind().getId());
        row.addProperty("serverSlot", sample.slot()); row.addProperty("clientSlot", g.getWeaponSlot());
        row.addProperty("state", sample.state().name()); row.addProperty("ammo", sample.ammo());
        row.addProperty("clientAmmo", g.getSyncedWeaponHudAmmoCurrent(active.slot())); row.addProperty("soundSequence", sample.sounds());
        row.addProperty("obsSoundSequence", dev.capsulearena.animation.obs.ObsEventProcessor.soundSequence(g.getId()));
        row.addProperty("obsSoundId", dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundId(g.getId()));
            row.addProperty("obsSoundProducer", dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundProducer(g.getId()));
            row.addProperty("obsSoundTick", dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundTick(g.getId()));
            row.addProperty("obsSoundAction", dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundAction(g.getId()));
            row.addProperty("obsSoundFrame", dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundFrame(g.getId()));
            var ownerSoundPosition = dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundPosition(g.getId());
            if (ownerSoundPosition != null) {
                row.addProperty("obsSoundX", ownerSoundPosition[0]);
                row.addProperty("obsSoundY", ownerSoundPosition[1]);
                row.addProperty("obsSoundZ", ownerSoundPosition[2]);
            }
        row.addProperty("targetHp", sample.targetHp()); row.addProperty("hitWeapon", sample.hitWeapon());
        var target = g.level().getEntity(targetId) instanceof UnitEntity t ? t : null;
        row.addProperty("clientTargetHp", target == null ? 0 : target.getHealth());
        if (target != null) {
            row.addProperty("targetReactionAction", target.getSourceReactionAction());
            row.addProperty("targetReactionSequence", target.getSourceReactionSequence());
            row.addProperty("targetReactionStage", target.getSourceReactionStage().name());
            row.addProperty("targetReactionFrame", target.getSourceReactionFrame());
            row.addProperty("targetReactionStartTick", target.getSourceReactionStartTick());
            row.addProperty("targetRenderedAnimation", String.valueOf(
                    UnitMeshRenderer.lastRenderedAnimation(target.getId())));
            row.addProperty("targetObsSoundSequence",
                    dev.capsulearena.animation.obs.ObsEventProcessor.soundSequence(target.getId()));
            row.addProperty("targetObsSoundId",
                    dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundId(target.getId()));
            row.addProperty("targetObsSoundProducer",
                    dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundProducer(target.getId()));
            row.addProperty("targetObsSoundTick",
                    dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundTick(target.getId()));
            row.addProperty("targetObsSoundAction",
                    dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundAction(target.getId()));
            row.addProperty("targetObsSoundFrame",
                    dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundFrame(target.getId()));
            var targetSoundPosition = dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundPosition(target.getId());
            if (targetSoundPosition != null) {
                row.addProperty("targetObsSoundX", targetSoundPosition[0]);
                row.addProperty("targetObsSoundY", targetSoundPosition[1]);
                row.addProperty("targetObsSoundZ", targetSoundPosition[2]);
            }
        }
        row.addProperty("actionRendered", actionRendered); row.addProperty("movingActorRendered", movingActorRendered);
        if(active.mobImpact())row.addProperty("vanillaDamageSourceOwnerMatches",sample.ownerDamage());
        row.addProperty("renderedAnimation", renderedPath);
        row.addProperty("movementDirection", g.getMovementDirection());
        row.addProperty("boostGauge",g.getBoostGauge());
        row.addProperty("clientPredictorBoostGauge",g.getBoostSystem().getBoostGauge());
        row.addProperty("boostCommand",g.getClientDirectionalInputSample().command());
        row.addProperty("attackMovementLocked",g.isAttackMovementLocked());
        if(draw!=null) {
            row.addProperty("drawTick",draw.renderTick()); row.addProperty("drawDirection",draw.direction());
            row.addProperty("drawMovement",draw.movement().name()); row.addProperty("drawAction",draw.sourceAction());
            row.addProperty("drawAnimation",String.valueOf(draw.animation()));
            row.addProperty("drawState",draw.state().name());row.addProperty("drawActiveSlot",draw.activeSlot());
        }
        trace.add(row);
    }

    /**
     * Capture the actual world framebuffer after original effects have been flushed.
     * This is limited to the rapid-beam case from the visual report; it does
     * not replace the broader delivery operability receipt.
     */
    public static void captureRapidBeamFrame() {
        if (active == null || (active.kind() != WeaponDeliveryKind.RAPID_BEAM&&!active.materialObs()&&!active.persistence()&&!active.nodePass())
                || !arranged || done || output == null || stage < 3 || stage > (active.nodeLifecycle()?9:7)
                || framebufferFrameCount >= (active.nodeLifecycle()?240:96)) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.getMainRenderTarget() == null) return;
        long tick = mc.level.getGameTime();
        if (tick == lastFramebufferTick) return;
        lastFramebufferTick = tick;
        try (var pixels = net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            Files.createDirectories(output.resolve("rapid-beam-frames"));
            String name = String.format(java.util.Locale.ROOT,
                    "frame-%02d-tick-%d.png", framebufferFrameCount, tick);
            Path path = output.resolve("rapid-beam-frames").resolve(name);
            pixels.writeToFile(path);
            var frame = new JsonObject();
            frame.addProperty("index", framebufferFrameCount++);
            frame.addProperty("tick", tick);
            frame.addProperty("stage", stage);
            frame.addProperty("renderPipeline",dev.capsulearena.client.camera.ArenaSpecialCameraController.active()
                    ?"production-cinematic-stage":"production-level-renderer-after-particles");
            frame.addProperty("shieldMeshSuppressedDiagnostic",suppressShieldMeshForDiagnostic(current()));
            frame.addProperty("shieldFaceSuppressedDiagnostic",suppressShieldFaceForDiagnostic(null));
            frame.addProperty("shieldMeshDrawTick",shieldMeshDrawTick);
            frame.add("shieldMeshDraws",shieldMeshDraws.deepCopy());
            frame.addProperty("shieldSpriteDrawTick",shieldSpriteDrawTick);
            frame.add("shieldSpriteDraws",shieldSpriteDraws.deepCopy());
            if(active.materialObs())frame.add("materialObsDraws",materialObsDraws.deepCopy());
            frame.addProperty("framebuffer", path.toAbsolutePath().toString());
            frame.addProperty("width", pixels.getWidth());
            frame.addProperty("height", pixels.getHeight());
            int nonBlack = 0;
            for (int y = 0; y < pixels.getHeight(); y += 8) {
                for (int x = 0; x < pixels.getWidth(); x += 8) {
                    if ((pixels.getPixelRGBA(x, y) & 0x00FFFFFF) != 0) nonBlack++;
                }
            }
            frame.addProperty("nonBlackSamples8px", nonBlack);
            var owner = current();
            if (owner != null) {
                var draw=UnitMeshRenderer.lastActionDraw(owner);
                if(draw!=null) {
                    frame.addProperty("drawTick",draw.renderTick());frame.addProperty("drawDirection",draw.direction());
                    frame.addProperty("drawMovement",draw.movement().name());frame.addProperty("drawAction",draw.sourceAction());
                    frame.addProperty("drawAnimation",String.valueOf(draw.animation()));
                    frame.addProperty("drawSourceFrame",draw.frame());
                }
                if(active.nodeLifecycle())frame.add("nodeLifecycle",ArenaNodePassClientChecks.lastLifecycleFrame());
                var shields=new com.google.gson.JsonArray();
                var manager=dev.capsulearena.vfx.ArenaEffectManager.getInstance();
                for(int effectId:manager.getEffectsForEntity(owner.getId())) {
                    var effect=manager.getEffect(effectId);
                    if(effect==null||(!effect.def.sourcePath.contains("0868")&&!effect.def.sourcePath.contains("0869")))continue;
                    var shield=new JsonObject();shield.addProperty("effectId",effectId);shield.addProperty("source",effect.def.sourcePath);
                    shield.addProperty("node",effect.getBoneName());addVec(shield,"position",effect.getPosition());
                    shield.addProperty("renderEnabled",effect.isRenderEnabled());shield.addProperty("sourceOpacity",effect.getSourceOpacity());
                    var matrix=new com.google.gson.JsonArray();for(float value:effect.sourceParticleFrame().world())matrix.add(value);
                    shield.add("sourceWorldMatrix",matrix);
                    var emitters=new com.google.gson.JsonArray();
                    for(var emitter:effect.getEmitters()) {
                        var item=new JsonObject();item.addProperty("texture",emitter.def.textureName);
                        item.addProperty("drawStyle",emitter.def.drawStyle.name());
                        item.addProperty("coordinate",emitter.def.coordinateSystem.value);
                        item.addProperty("facing",emitter.def.facingDirection.value);
                        item.addProperty("zTest",emitter.def.zTest);item.addProperty("zWrite",emitter.def.zWrite);
                        var sizes=new com.google.gson.JsonArray();
                        for(var particle:emitter.getParticles())if(particle.alive) {
                            var size=new com.google.gson.JsonArray();size.add(particle.sourceSizeX);size.add(particle.sourceSizeY);size.add(particle.sourceSizeZ);
                            size.add(particle.colorR);size.add(particle.colorG);size.add(particle.colorB);size.add(particle.colorA);size.add(particle.age);sizes.add(size);
                        }
                        item.add("liveSourceSizes",sizes);emitters.add(item);
                    }
                    shield.add("emitters",emitters);shields.add(shield);
                }
                frame.add("persistentShieldResources",shields);
                var weaponSample = dev.capsulearena.client.MechVfx.getWeaponSample(
                        owner, active.slot());
                if (weaponSample != null) {
                    addVec(frame, "renderedMuzzle", weaponSample.worldPosition());
                    frame.addProperty("muzzleCapturedTick", weaponSample.capturedTick());
                }
                for (var projectile : owner.level().getEntitiesOfClass(
                        ArenaProjectileEntity.class, owner.getBoundingBox().inflate(80),
                        p -> p.getOwner() == owner && !p.isImpactOnly())) {
                    frame.addProperty("projectileId", projectile.getId());
                    addVec(frame, "traceStart", projectile.getSourceTraceStart());
                    addVec(frame, "traceEnd", projectile.getSourceTraceEnd());
                    addVec(frame, "beamEnd", projectile.getBeamEnd());
                    frame.addProperty("traceSequence", projectile.getSourceTraceSequence());
                    if (projectile.getClientMuzzleEffectId() >= 0) {
                        var effect = dev.capsulearena.vfx.ArenaEffectManager.getInstance()
                                .getEffect(projectile.getClientMuzzleEffectId());
                        if (effect != null) {
                            var emitters = new com.google.gson.JsonArray();
                            for (var emitter : effect.def.emitters) {
                                var def = new JsonObject();
                                def.addProperty("type", emitter.emitterType.name());
                                def.addProperty("texture", emitter.textureName);
                                def.addProperty("drawStyle", emitter.drawStyle.name());
                                def.addProperty("meshModel", emitter.meshModelName);
                                def.addProperty("meshFlag0", emitter.meshFlag0);
                                def.addProperty("meshFlag1", emitter.meshFlag1);
                                def.addProperty("meshFlag2", emitter.meshFlag2);
                                emitters.add(def);
                            }
                            frame.add("muzzleEmitters", emitters);
                        }
                    }
                    if (projectile.getClientImpactEffectId() >= 0) {
                        var impact = dev.capsulearena.vfx.ArenaEffectManager.getInstance()
                                .getEffect(projectile.getClientImpactEffectId());
                        if (impact != null) {
                            var emitters = new com.google.gson.JsonArray();
                            for (var emitter : impact.def.emitters) {
                                var def = new JsonObject();
                                def.addProperty("type", emitter.emitterType.name());
                                def.addProperty("texture", emitter.textureName);
                                def.addProperty("drawStyle", emitter.drawStyle.name());
                                def.addProperty("meshModel", emitter.meshModelName);
                                emitters.add(def);
                            }
                            frame.add("impactEmitters", emitters);
                        }
                    }
                    break;
                }
            }
            frame.addProperty("sha256", HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            framebufferFrames.add(frame);
        } catch (Exception error) {
            framebufferCaptureFailures++;
            CapsuleArena.LOGGER.error("[Arena delivery] rapid-beam framebuffer capture failed", error);
        }
    }

    /** A/B isolate authored projector meshes; diagnostic only, never a production fix. */
    public static boolean suppressShieldMeshForDiagnostic(UnitEntity entity) {
        return Boolean.getBoolean("capsulearena.tests.enabled")&&active!=null
                &&active.unit10058ShieldRegression()&&arranged&&!restoring&&!done
                &&entity!=null&&entity.getId()==ownerId&&stage==3&&ticks>=3;
    }

    public static boolean suppressShieldFaceForDiagnostic(dev.capsulearena.vfx.ArenaEffect effect) {
        return Boolean.getBoolean("capsulearena.tests.enabled")&&active!=null
                &&active.unit10058ShieldRegression()&&arranged&&!restoring&&!done
                &&(effect==null||effect.entityId==ownerId&&effect.def.sourcePath.contains("0868"))
                &&stage==3&&ticks>=6;
    }

    public static void observeShieldSpriteDraw(dev.capsulearena.vfx.ArenaEffect effect,
            dev.capsulearena.vfx.ArenaEmitterDef def,dev.capsulearena.vfx.SourceSpriteRenderAdapter.Vertex[] vertices) {
        if(active==null||!active.unit10058ShieldRegression()||effect.entityId!=ownerId
                ||!effect.def.sourcePath.contains("0868"))return;
        var mc=Minecraft.getInstance();long tick=mc.level.getGameTime();
        if(shieldSpriteDrawTick!=tick){shieldSpriteDrawTick=tick;shieldSpriteDraws.asList().clear();}
        var row=new JsonObject();row.addProperty("texture",def.textureName);row.addProperty("effectId",effect.effectId);
        var quad=new JsonArray();for(var v:vertices) {
            var vertex=new JsonArray();vertex.add(v.position().x);vertex.add(v.position().y);vertex.add(v.position().z);
            vertex.add(v.u());vertex.add(v.v());vertex.add(Integer.toUnsignedLong(v.argb()));quad.add(vertex);
        }
        row.add("quad",quad);shieldSpriteDraws.add(row);
    }

    /** Paired real framebuffer capture within ONE render, with no world/camera/clock change. */
    public static void beforeShieldFacePass(dev.capsulearena.vfx.ArenaEffect effect) {
        if(shieldFacePass!=null||shieldFaceBefore!=null||active==null||!active.unit10058ShieldRegression()
                ||effect.entityId!=ownerId||!effect.def.sourcePath.contains("0868")||stage<3||stage>6
                ||suppressShieldFaceForDiagnostic(effect)||suppressShieldMeshForDiagnostic(current()))return;
        boolean coloured=effect.getEmitters().stream().anyMatch(e->java.util.Arrays.stream(e.getParticles())
                .anyMatch(p->p.alive&&p.colorR+p.colorG+p.colorB>.003f&&p.colorA>0));
        if(!coloured)return;
        shieldFaceBefore=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
        shieldFacePassEffect=effect.effectId;
    }

    public static void afterShieldFacePass(int nextEffectId) {
        if(shieldFaceBefore==null||nextEffectId==shieldFacePassEffect)return;
        var before=shieldFaceBefore;shieldFaceBefore=null;
        try(before;var after=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            var row=new JsonObject();int changed=0,positive=0,negative=0,maxDelta=0,minDelta=0;
            for(int y=0;y<before.getHeight();y++)for(int x=0;x<before.getWidth();x++) {
                int a=before.getPixelRGBA(x,y),b=after.getPixelRGBA(x,y);boolean change=false,pos=false,neg=false;
                for(int channel=0;channel<3;channel++) {
                    int delta=((b>>>(8*channel))&255)-((a>>>(8*channel))&255);
                    change|=delta!=0;pos|=delta>1;neg|=delta< -1;maxDelta=Math.max(maxDelta,delta);minDelta=Math.min(minDelta,delta);
                }
                if(change)changed++;if(pos)positive++;if(neg)negative++;
            }
            row.addProperty("tick",Minecraft.getInstance().level.getGameTime());row.addProperty("effectId",shieldFacePassEffect);
            row.addProperty("sameRenderNoClockAdvance",true);row.addProperty("changedPixels",changed);
            row.addProperty("positivePixels",positive);row.addProperty("negativePixels",negative);
            row.addProperty("maximumRgbDelta",maxDelta);row.addProperty("minimumRgbDelta",minDelta);
            row.addProperty("originalPixelParity",false);
            row.addProperty("scope","actual-production-0868-only-before-after-pass-not-between-tick-screenshots");
            Path beforePath=output.resolve("shield-face-before.png"),afterPath=output.resolve("shield-face-after.png");
            before.writeToFile(beforePath);after.writeToFile(afterPath);
            row.addProperty("before",root().relativize(beforePath).toString().replace('\\','/'));
            row.addProperty("after",root().relativize(afterPath).toString().replace('\\','/'));
            row.addProperty("beforeSha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(beforePath))));
            row.addProperty("afterSha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(afterPath))));
            shieldFacePass=row;
        } catch(Exception error) {
            shieldFacePass=new JsonObject();shieldFacePass.addProperty("error",error.toString());
        } finally {shieldFacePassEffect=-1;}
    }

    public static void observeShieldMeshDraw(UnitEntity entity,
            dev.capsulearena.client.model.BakedArenaModel.BakedBone bone,
            dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup group,float[] world,int light) {
        if(active==null||!active.unit10058ShieldRegression()||entity.getId()!=ownerId
                ||!java.util.Set.of("SLD_bit1","SLD_bit2","SLD_bit3").contains(bone.name))return;
        long tick=entity.level().getGameTime();
        if(shieldMeshDrawTick!=tick){shieldMeshDrawTick=tick;shieldMeshDraws.asList().clear();}
        var row=new JsonObject();row.addProperty("node",bone.name);row.addProperty("texture",group.textureId);
        row.addProperty("argb",Integer.toHexString(group.color));row.addProperty("light",light);
        row.addProperty("faces",group.faceCount);
        var matrix=new com.google.gson.JsonArray();for(float v:world)matrix.add(v);row.add("matrix",matrix);
        var uv=new com.google.gson.JsonArray();for(float v:group.uvs)uv.add(v);row.add("uvs",uv);
        shieldMeshDraws.add(row);
    }

    public static void observeMaterialAlphaDraw(UnitEntity entity,
            dev.capsulearena.client.model.BakedArenaModel.BakedBone bone,
            dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup group,net.minecraft.client.renderer.RenderType type) {
        if(active==null||!active.materialAlpha()||entity.getId()!=ownerId||group.sourceDiffuseAlpha>=1||materialAlphaDraws.size()>=12)return;
        var row=new JsonObject();row.addProperty("tick",entity.level().getGameTime());row.addProperty("node",bone.name);
        row.addProperty("alpha",group.sourceDiffuseAlpha);row.addProperty("renderType",type.toString());
        row.addProperty("packedAlpha",group.color>>>24);row.addProperty("faces",group.faceCount);materialAlphaDraws.add(row);
    }

    public static void observeSourceModelBlendSetup() {
        if(active==null||(!active.materialAlpha()&&!active.materialObs())||done)return;
        sourceModelBlendSetups++;
        var shader=com.mojang.blaze3d.systems.RenderSystem.getShader();
        sourceModelBlendVerified|=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND)
                &&org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL14.GL_BLEND_SRC_RGB)==org.lwjgl.opengl.GL11.GL_SRC_ALPHA
                &&org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL14.GL_BLEND_DST_RGB)==org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA
                &&shader!=null&&shader.getName().contains((ContentIdentity.root()+"_model_material"));
    }

    /** Actual emitted mesh fields and existing adapter RGB, not a pixel-parity oracle. */
    public static void observeMaterialObsDraw(UnitEntity entity,
            dev.capsulearena.client.model.BakedArenaModel.BakedBone bone,
            dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup group,
            dev.capsulearena.client.render.SourceModelMaterialState.Material draw,int argb,int light) {
        if(active==null||!active.materialObs()||entity.getId()!=ownerId||group.materialIndex!=10||draw==null
                ||materialObsDraws.size()>=12||lastMaterialObsTick==entity.level().getGameTime())return;
        var original=UnitMeshRenderer.materialSnapshot(entity,10,false);if(original==null)return;
        lastMaterialObsTick=entity.level().getGameTime();var row=new JsonObject();
        row.addProperty("tick",lastMaterialObsTick);row.addProperty("node",bone.name);row.addProperty("materialIndex",10);
        row.addProperty("faces",group.faceCount);row.addProperty("emittedArgb",Integer.toHexString(argb));row.addProperty("light",light);
        row.add("original",new com.google.gson.Gson().toJsonTree(original.values()));
        row.add("draw",new com.google.gson.Gson().toJsonTree(draw.values()));
        row.addProperty("nativeLightingParity",false);materialObsDraws.add(row);
    }

    /** Actual production shader: same mesh/camera/pose/tick, only emission is
     * zeroed for the diagnostic baseline. Does not mutate source material state.
     * The real (emission-enabled) group is submitted here exactly once.
     */
    public static boolean drawMaterialEmissionPair(UnitEntity entity,
            dev.capsulearena.client.model.BakedArenaModel.BakedBone bone,
            dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup group,float[] world,
            com.mojang.blaze3d.vertex.PoseStack.Pose pose,net.minecraft.client.renderer.MultiBufferSource buffers,
            net.minecraft.client.renderer.RenderType production,net.minecraft.client.renderer.RenderType baseline,
            int color,int light,int overlay,dev.capsulearena.client.render.SourceModelMaterialState.Colour emission) {
        if(active==null||!active.materialObs()||done||materialEmissionPass!=null||stage<3||stage>5
                ||entity.getId()!=ownerId||group.materialIndex!=10||emission.r()<=0
                ||(color>>>24)!=255||!(buffers instanceof net.minecraft.client.renderer.MultiBufferSource.BufferSource immediate))return false;
        boolean submitted=false;
        try {
            immediate.endBatch();
            dev.capsulearena.client.render.ArenaVertexEmitter.emitGroup(immediate.getBuffer(baseline),pose,group,world,color,1f,light,overlay);
            immediate.endBatch(baseline);
            var mc=Minecraft.getInstance();
            try(var before=net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                dev.capsulearena.client.render.ArenaVertexEmitter.emitGroup(immediate.getBuffer(production),pose,group,world,color,1f,light,overlay);
                submitted=true;immediate.endBatch(production);
                try(var after=net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                    var row=new JsonObject();int changed=0,positive=0,negative=0,green=0,blue=0,max=0;
                    for(int y=0;y<before.getHeight();y++)for(int x=0;x<before.getWidth();x++) {
                        int a=before.getPixelRGBA(x,y),b=after.getPixelRGBA(x,y);
                        int dr=(b&255)-(a&255),dg=((b>>>8)&255)-((a>>>8)&255),db=((b>>>16)&255)-((a>>>16)&255);
                        if(dr!=0||dg!=0||db!=0)changed++;if(dr>1)positive++;
                        if(dr< -1||dg< -1||db< -1)negative++;if(dg!=0)green++;if(db!=0)blue++;max=Math.max(max,dr);
                    }
                    var shader=dev.capsulearena.client.ArenaShaders.modelMaterialShader();
                    int location=org.lwjgl.opengl.GL20.glGetUniformLocation(shader.getId(),"MaterialEmission");
                    float[] gpu=new float[3];if(location<0)throw new IllegalStateException("MaterialEmission optimized away or absent");
                    org.lwjgl.opengl.GL20.glGetUniformfv(shader.getId(),location,gpu);
                    row.addProperty("tick",entity.level().getGameTime());row.addProperty("node",bone.name);row.addProperty("materialIndex",10);
                    row.addProperty("sameRenderNoClockAdvance",true);row.addProperty("onlyEmissionUniformChanged",true);
                    row.addProperty("changedPixels",changed);row.addProperty("positiveRedPixels",positive);row.addProperty("negativePixels",negative);
                    row.addProperty("changedGreenPixels",green);row.addProperty("changedBluePixels",blue);row.addProperty("maximumRedDelta",max);
                    row.add("sourceEmission",new com.google.gson.Gson().toJsonTree(new float[]{emission.r(),emission.g(),emission.b()}));
                    row.add("actualGpuEmission",new com.google.gson.Gson().toJsonTree(gpu));row.addProperty("originalPixelParity",false);
                    row.addProperty("scope","natural-3128-Global_Script-opaque-L13; same-production-shader-emission-zero-vs-source; scene/native-full-lighting-open");
                    for(String phase:List.of("before","after")) {
                        var path=output.resolve("material-emission-"+phase+".png");
                        (phase.equals("before")?before:after).writeToFile(path);
                        row.addProperty(phase,root().relativize(path).toString().replace('\\','/'));
                        row.addProperty(phase+"Sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
                    }
                    materialEmissionPass=row;
                }
            }
        } catch(Exception error) {
            materialEmissionPass=new JsonObject();materialEmissionPass.addProperty("error",error.toString());
            CapsuleArena.LOGGER.error("[Arena material] same-render emission capture failed",error);
        }
        return submitted;
    }

    private static void addVec(JsonObject object, String prefix, Vec3 value) {
        if (value == null) return;
        object.addProperty(prefix + "X", value.x);
        object.addProperty(prefix + "Y", value.y);
        object.addProperty(prefix + "Z", value.z);
    }

    public static void cleanup() {
        Minecraft.getInstance().options.keyUse.setDown(false);
        ArenaLaunchDirectionClientChecks.end();
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
        ArenaSingleShotClientChecks.end();
        if(active!=null&&active.suffix().startsWith("hit_words"))ArenaHitWordClientChecks.end();
        if (!arranged || restoring) return;
        restoring = true; ticks = 0; ArenaRuntimeTests.releasePrimaryAttack();
        restore = new CompletableFuture<>(); var future = restore; var mc = Minecraft.getInstance(); var player = mc.player.getUUID();
        mc.options.keyLeft.setDown(false);
        mc.options.keyRight.setDown(false);
        mc.getSingleplayerServer().execute(() -> {
            try {
                var p = mc.getSingleplayerServer().getPlayerList().getPlayer(player); var level = p.serverLevel();
                var actors = new ArrayList<Entity>();
                for (var e : level.getAllEntities()) if (owned.contains(e.getUUID())) actors.add(e);
                for (var e : level.getAllEntities()) if (e instanceof ArenaProjectileEntity projectile && projectile.getOwner() != null
                        && owned.contains(projectile.getOwner().getUUID())) actors.add(e);
                removedIds = actors.stream().map(Entity::getId).toList();
                if (p.getVehicle() != null && owned.contains(p.getVehicle().getUUID())) p.stopRiding();
                actors.forEach(Entity::discard);
                p.setGameMode(mode);
                for (int i = 0; i < inventory.size(); i++) p.getInventory().setItem(i, inventory.get(i));
                p.getInventory().selected = selected;
                p.connection.teleport(playerPosition.x, playerPosition.y, playerPosition.z, yaw, pitch);
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(selected));
                for (var e : level.getAllEntities()) if (removedIds.contains(e.getId())) throw new IllegalStateException("owned fixture retained");
                future.complete(null);
            } catch (Throwable error) { future.completeExceptionally(error); }
        });
    }
    private static Integer finish() {
        done = true;
        if (listenerRegistered) { net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(SOUND_LISTENER); listenerRegistered = false; }
        try {
            boolean movingFireGate = !active.unit10058ShieldRegression()
                    || (leftFireSamples >= 3 && rightFireSamples >= 3 && boostLeftFireSamples>=3&&movingFireAnimationObserved&&movingFireAnimationMismatchCount==0);
            if (!movingFireGate) failures++;
            boolean shieldFaceGate=!active.unit10058ShieldRegression()
                    ||shieldFacePass!=null&&!shieldFacePass.has("error")&&shieldFacePass.get("positivePixels").getAsInt()>0
                    &&shieldFacePass.get("negativePixels").getAsInt()==0;
            if(!shieldFaceGate)failures++;
            boolean materialAlphaGate=!active.materialAlpha()||!materialAlphaDraws.isEmpty()&&sourceModelBlendSetups>0&&sourceModelBlendVerified;
            if(!materialAlphaGate)failures++;
            boolean materialObsGate=!active.materialObs()||materialObsDraws.size()>=3&&sourceModelBlendVerified
                    &&materialObsDraws.asList().stream().allMatch(value->{var row=value.getAsJsonObject();
                        var original=row.getAsJsonArray("original");var draw=row.getAsJsonArray("draw");
                        return row.get("faces").getAsInt()>0&&Math.abs(original.get(12).getAsFloat()-.39215687f)<1e-6f
                                &&original.get(13).getAsFloat()==0&&original.get(14).getAsFloat()==0
                                &&original.get(15).getAsFloat()==1&&original.get(16).getAsFloat()==0
                                &&draw.get(12).equals(original.get(12))&&draw.get(16).getAsFloat()==20;});
            if(!materialObsGate)failures++;
            boolean materialEmissionGate=!active.materialObs()||materialEmissionPass!=null&&!materialEmissionPass.has("error")
                    &&materialEmissionPass.get("positiveRedPixels").getAsInt()>0&&materialEmissionPass.get("negativePixels").getAsInt()==0
                    &&materialEmissionPass.get("changedGreenPixels").getAsInt()==0&&materialEmissionPass.get("changedBluePixels").getAsInt()==0
                    &&Math.abs(materialEmissionPass.getAsJsonArray("actualGpuEmission").get(0).getAsFloat()-.39215687f)<1e-6f;
            if(!materialEmissionGate)failures++;
            boolean persistenceGate=!active.persistence()||persistenceRoundtrip!=null&&persistenceSynced;
            if(!persistenceGate)failures++;
            var nodePass=ArenaNodePassClientChecks.finish();
            if(active.nodePass()&&!nodePass.get("passed").getAsBoolean())failures++;
            var impactPass=ArenaImpactClientChecks.finish();
            if((active.impact()||active.suffix().startsWith("constructor_fx_"))&&!impactPass.get("passed").getAsBoolean())failures++;
            boolean framebufferGate = (active.kind() != WeaponDeliveryKind.RAPID_BEAM&&!active.materialObs()&&!active.persistence()&&!active.nodePass())
                    || (framebufferFrameCount >= 6 && framebufferCaptureFailures == 0);
            if(active.nodeLifecycle())framebufferGate&=framebufferFrames.asList().stream().anyMatch(v->{
                var f=v.getAsJsonObject();return "production-cinematic-stage".equals(f.get("renderPipeline").getAsString())
                        &&f.has("nodeLifecycle")&&f.getAsJsonObject("nodeLifecycle").has("drawn")
                        &&f.getAsJsonObject("nodeLifecycle").get("drawn").getAsBoolean()
                        &&f.get("nonBlackSamples8px").getAsInt()>0;});
            if (!framebufferGate) failures++;
            boolean rangedHitSoundGate = active.weapon() != 41002
                    || ordinaryRangedHitSoundSuppressed;
            if (!rangedHitSoundGate) failures++;
            boolean obsDefaultSpatialApplicable = List.of(41002, 28982, 40137).contains(active.weapon());
            boolean obsDefaultSpatialGate = !obsDefaultSpatialApplicable || (!OBS_AUDIO_PARAMETERS.isEmpty()
                    && OBS_AUDIO_PARAMETERS.stream().allMatch(row -> row.get("nearRaw").getAsFloat() == 1000.0f
                            && row.get("farRaw").getAsFloat() == 3000.0f));
            if (!obsDefaultSpatialGate) failures++;
            var receipt = new JsonObject(); receipt.addProperty("schemaVersion", 1);
            receipt.addProperty("scenario", active.scenario()); receipt.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("unit", active.unit()); receipt.addProperty("slot", active.slot()); receipt.addProperty("weapon", active.weapon());
            receipt.addProperty("delivery", active.kind().getId()); receipt.addProperty("passed", failures == 0 && cleanupPassed);
            receipt.addProperty("cleanupPassed", cleanupPassed); receipt.addProperty("initialTargetHp", targetHealthBefore);
            receipt.addProperty("sourceHitWithoutHurtAction", active.sourceHitWithoutHurtAction() && !active.mobImpact());
            receipt.addProperty("targetEntityType",active.mobImpact()?"minecraft:iron_golem":"capsulearena:unit");
            if(active.mobImpact())receipt.addProperty("vanillaDamageSourceOwnerMatches",mobDamageAttributed);
            receipt.addProperty("ammoBefore", ammoBefore); receipt.addProperty("minimumAmmo", minimumAmmo);
            receipt.addProperty("actionRendered", actionRendered); receipt.addProperty("movingActorRendered", movingActorRendered);
            receipt.addProperty("damageSeen", damageSeen); receipt.addProperty("distanceBlocks", active.distance());
            receipt.addProperty("cameraAimedBeforeFire", cameraAimedBeforeFire);
            if (Float.isFinite(expectedSampledHpDamage)) {
                receipt.addProperty("expectedSampledHpDamage", expectedSampledHpDamage);
                receipt.addProperty("observedSampledHpDamage", observedSampledHpDamage);
                receipt.addProperty("sampledPacketAndActualHpMatched", Math.abs(expectedSampledHpDamage - observedSampledHpDamage) <= .001f);
            }
            receipt.addProperty("aimInputScope", "raw MouseHandler/controller/C2S toward unchanged target; lock alone is not contact");
            if(active.nodePass())receipt.add("sourceNodePass",nodePass);
            if(active.suffix().equals("node_static_unit17025"))receipt.addProperty("staticRootDiagnosticOnly",true);
            if(active.impact())receipt.add("naturalImpactPass",impactPass);
            if(active.suffix().startsWith("constructor_fx_"))receipt.add("naturalConstructorPass",impactPass);
            if(active.nodePass())receipt.addProperty("nodeBankReselectionObserved",nodeBankReselected);
            receipt.addProperty("activeOwnedSoundsAfterReset", activeSoundsAfterReset);
            receipt.addProperty("ownedSoundInstanceCount", SOUNDS.size());
            receipt.addProperty("declaredPrimarySound", declaredPrimarySound);
            var channels = new JsonObject();
            SOUNDS.forEach(sound -> { var id = sound.getLocation().toString(); channels.addProperty(id, channels.has(id) ? channels.get(id).getAsInt() + 1 : 1); });
            receipt.add("actualAudioChannelStarts", channels);
            var parameters = new JsonArray(); OBS_AUDIO_PARAMETERS.forEach(parameters::add);
            receipt.add("actualObsAudioChannelParameters", parameters);
            receipt.addProperty("obsDefaultSpatialGateApplicable", obsDefaultSpatialApplicable);
            receipt.addProperty("obsDefaultSpatialGatePassed", obsDefaultSpatialGate);
            receipt.addProperty("obsSpatialScope", "actual-OBS-channel-parameters-no-creator-or-destroyable-block-override; not-Miles-gain-pan-or-waveform-parity");
            receipt.addProperty("ordinaryRangedHitSoundSuppressed", rangedHitSoundGate);
            receipt.addProperty("inputScope", "actual-KeyboardHandler-slot; synthetic-KeyMapping-attack-and-lock; real-C2S-S2C");
            receipt.addProperty("fixtureScope",active.mobImpact()
                    ?"normal-source-HP-mech-and-vanilla-max-HP-iron-golem-no-AI; peaceful-world-unchanged; no-damage-ammo-reload-or-kill-helper"
                    :"normal-source-HP-world-mech-pair; no-damage-ammo-reload-or-kill-helper");
            receipt.addProperty("scope", "representative-ordinary-delivery-operability; sniper-unscoped; status-damage-only; not-all-units-pixels-status-or-original-parity");
            receipt.addProperty("framebufferGatePassed", framebufferGate);
            receipt.addProperty("framebufferGateScope","capture-success-only-not-shield-or-original-visual-parity");
            receipt.addProperty("framebufferCaptureFailures", framebufferCaptureFailures);
            receipt.addProperty("framebufferFrameCount", framebufferFrameCount);
            receipt.addProperty("movingFireAnimationGatePassed", movingFireGate);
            receipt.addProperty("leftFireSamples", leftFireSamples);
            receipt.addProperty("rightFireSamples", rightFireSamples);
            receipt.addProperty("boostLeftFireSamples",boostLeftFireSamples);
            receipt.addProperty("movingFireInputPhase",movingFirePhase);
            receipt.addProperty("movingFireAnimationObserved", movingFireAnimationObserved);
            receipt.addProperty("movingFireAnimationMismatchCount",movingFireAnimationMismatchCount);
            receipt.addProperty("originalVisualParityPassed",false);
            receipt.addProperty("sourceMaterialAlphaDrawGatePassed",materialAlphaGate);
            receipt.addProperty("sourceModelBlendSetups",sourceModelBlendSetups);receipt.addProperty("sourceModelBlendVerified",sourceModelBlendVerified);
            receipt.add("materialAlphaDraws",materialAlphaDraws);
            receipt.addProperty("sourceMaterialObsStateAndDrawGatePassed",materialObsGate);
            receipt.addProperty("sourceMaterialObsScope","natural-3128-Global_Script-instance-fields-and-mesh-emission; timed-attack-D3D-lighting-and-original-pixels-open");
            receipt.add("materialObsDraws",materialObsDraws);
            receipt.addProperty("worldPersistenceRoundtripGatePassed",persistenceGate);
            receipt.addProperty("worldPersistenceS2CPilotStateObserved",persistenceSynced);
            if(persistenceRoundtrip!=null)receipt.add("worldPersistenceRoundtrip",persistenceRoundtrip);
            receipt.addProperty("sourceMaterialEmissionPixelGatePassed",materialEmissionGate);
            if(materialEmissionPass!=null)receipt.add("materialEmissionPass",materialEmissionPass);
            receipt.addProperty("shieldFaceActualPixelContributionGatePassed",shieldFaceGate);
            if(shieldFacePass!=null)receipt.add("shieldFacePass",shieldFacePass);
            receipt.addProperty("stationaryFireAnimationDuringMotion", stationaryFireAnimation);
            receipt.add("framebufferFrames", framebufferFrames);
            if(active.suffix().startsWith("shot_fx_"))receipt.add("singleShotFx",ArenaSingleShotClientChecks.result(minimumAmmo));
            if(active.suffix().equals("launch_node_homing")||active.suffix().equals("model_basis_node_homing"))
                receipt.add("sourceNodeLaunch",ArenaLaunchDirectionClientChecks.result());
            if(active.suffix().startsWith("model_scale_"))receipt.add("actualModelScaleDraws",actualModelScaleDraws);
            if(active.suffix().startsWith("model_basis_"))receipt.add("actualModelBasisDraws",actualModelBasisDraws);
            if(active.suffix().startsWith("hit_words")){
                receipt.add("nativeWordFrames",ArenaHitWordClientChecks.frames());
                receipt.addProperty("nativeWordBirths",dev.capsulearena.client.hud.ArenaHitWordRenderer.birthCount()-wordBirthBefore);
                receipt.addProperty("nativeWordEndedNaturally",dev.capsulearena.client.hud.ArenaHitWordRenderer.activeCount()==0);
            }
            receipt.add("trace", trace);
            var path = output.resolve("receipt.json"); Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(receipt) + "\n");
            var artifact = new JsonObject(); artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            var artifacts = new ArrayList<JsonObject>();
            if(active.suffix().startsWith("hit_words"))for(var value:ArenaHitWordClientChecks.frames()){
                var word=value.getAsJsonObject();artifacts.add(word.getAsJsonObject("before"));artifacts.add(word.getAsJsonObject("after"));
            }
            artifacts.add(artifact);
            artifacts.addAll(ArenaImpactClientChecks.artifacts());
            if(persistenceRoundtrip!=null) {
                var a=new JsonObject();a.addProperty("path",persistenceRoundtrip.get("nbt").getAsString());
                a.addProperty("sha256",persistenceRoundtrip.get("sha256").getAsString());artifacts.add(a);
            }
            if(materialEmissionPass!=null&&!materialEmissionPass.has("error"))for(String phase:List.of("before","after")) {
                var a=new JsonObject();a.addProperty("path",materialEmissionPass.get(phase).getAsString());
                a.addProperty("sha256",materialEmissionPass.get(phase+"Sha256").getAsString());artifacts.add(a);
            }
            if(shieldFacePass!=null&&!shieldFacePass.has("error"))for(String phase:List.of("before","after")) {
                var faceArtifact=new JsonObject();faceArtifact.addProperty("path",shieldFacePass.get(phase).getAsString());
                faceArtifact.addProperty("sha256",shieldFacePass.get(phase+"Sha256").getAsString());artifacts.add(faceArtifact);
            }
            for (var frameValue : framebufferFrames) {
                var frame = frameValue.getAsJsonObject();
                var frameArtifact = new JsonObject();
                Path framePath = Path.of(frame.get("framebuffer").getAsString());
                frameArtifact.addProperty("path", root().relativize(framePath).toString().replace('\\', '/'));
                frameArtifact.addProperty("sha256", frame.get("sha256").getAsString());
                artifacts.add(frameArtifact);
            }
            ARTIFACTS.put(active.scenario(), List.copyOf(artifacts));
        } catch (Exception error) { failures++; CapsuleArena.LOGGER.error("delivery evidence cannot be sealed", error); }
        return failures;
    }
    private static void next(int value) { stage = value; ticks = 0; }
    private static UnitEntity current() { return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g ? g : null; }
    private static Path root() { return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath().normalize(); }
    private record Sample(long tick, boolean ownerAlive, int slot, AttackState state, int weapon,
                          WeaponDeliveryKind kind, int ammo, int sounds, float targetHp, int hitWeapon, String primarySound,
                          boolean ownerDamage) {}
}
