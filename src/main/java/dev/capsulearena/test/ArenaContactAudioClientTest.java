package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Actual keyboard/mouse -> C2S -> contact -> pilot-only S2C -> real SoundEngine
 * channels. Natural phases share one world, with no direct damage/audio helper.
 * The ordinary melee phase also captures actual emitter framebuffer deltas.
 * Original pixel/PCM/predictive-latency parity is not claimed by this gate. */
public final class ArenaContactAudioClientTest {
    public static final String SCENARIO = "runtime_render_contact_audio";
    public static final String MATRIX_SCENARIO="runtime_render_contact_audio_families";
    public static final String FIRST_ELIGIBLE_SCENARIO="runtime_render_first_eligible_contact_audio";
    public static final String REJECTED_SCENARIO="runtime_render_sender_rejected_contact_audio";
    public static boolean handles(String scenario){return SCENARIO.equals(scenario)||MATRIX_SCENARIO.equals(scenario)||FIRST_ELIGIBLE_SCENARIO.equals(scenario)||REJECTED_SCENARIO.equals(scenario);}
    private record Case(String id, String fixture, int slot, int expectedContacts,String unit,boolean transformInFlight) {
        Case(String id,String fixture,int slot,int contacts){this(id,fixture,slot,contacts,"10001",false);}
    }
    private static final List<Case> CASES = List.of(new Case("rifle-hit", "beam_rifle", 1, 1),
            new Case("rifle-miss", "named_missile_miss", 1, 0),
            new Case("vulcan-five-bullets", "beam_rifle", 2, 5),
            new Case("melee-five-contacts", "normal_melee_unit", 0, 5));
    private static final List<Case> MATRIX=List.of(new Case("instant-solid","beam_rifle",2,5,"10003",false),
            new Case("moving-missile","beam_rifle",1,2,"10006",false),
            new Case("moving-missile-after-r","contact_far",2,16,"22011",true));
    private static final List<Case> FIRST_ELIGIBLE=List.of(new Case("first-eligible-rifle-hit","beam_rifle",1,1));
    // Literal unit 12026: ordinary42387 speed60/range87.5/ANI15ticks,
    // special43351 range50/attack-point20ticks. No projectile field overrides.
    private static final int REJECTED_WEAPON=42387,REJECTED_POWER=1350;
    private static final List<Case> REJECTED=List.of(new Case("pending-missile-during-special","contact_far_special",1,1,"12026",false));
    private static boolean rejectedOverlap(){return REJECTED_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    private static boolean firstEligible(){return FIRST_ELIGIBLE_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    private static List<Case> cases(){return rejectedOverlap()?REJECTED:firstEligible()?FIRST_ELIGIBLE:MATRIX_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))?MATRIX:CASES;}
    private static String scenario(){return rejectedOverlap()?REJECTED_SCENARIO:firstEligible()?FIRST_ELIGIBLE_SCENARIO:MATRIX_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))?MATRIX_SCENARIO:SCENARIO;}
    private record Sample(long gameTick, long contacts, int releases, int targetReaction,
                          float targetHp, AttackState state, int combo,String form,int selectedSlot,int sp) { }
    private static int phase, stage, ticks, totalTicks, generation, failures;
    private static volatile int ownerId = -1;
    private static volatile int targetId = -1;
    private static long inputTick;
    private static long secondInputTick = -1;
    private static long transformInputTick=-1;
    private static boolean transformCommitted;
    private static long specialSelectionTick=-1,specialInputTick=-1,specialAdmittedTick=-1;
    private static final List<JsonObject> ADMISSIONS=new CopyOnWriteArrayList<>(), RECEIVED_WORDS=new CopyOnWriteArrayList<>();
    private static final List<JsonObject> WORD_LIFECYCLE=new CopyOnWriteArrayList<>();
    private static long fixtureReadyClientTick=-1,firstInputClientTick=-1;
    private static int preparationWaitTicks;
    private static int muzzleResourceId = -1;
    private static List<dev.capsulearena.client.MechVfx.LoadedEffectSnapshot> initialEffects = List.of();
    private static dev.capsulearena.client.audio.SourceAudioBufferWarmup.Snapshot contactBufferBeforeInput;
    private static List<dev.capsulearena.client.audio.SourceAudioBufferWarmup.Snapshot> decodedBuffersBeforeInput=List.of();
    private static final Set<Integer> frameParticleDraws = new LinkedHashSet<>();
    private static final List<JsonObject> WORLD_FRAMES = new ArrayList<>();
    private static final List<JsonObject> IMPACT_PIXELS = new ArrayList<>();
    private static final List<JsonObject> CONTACT_VISUALS = new ArrayList<>();
    private static final Map<Integer,Integer> IMPACT_PIXEL_ATTEMPTS = new java.util.HashMap<>();
    private static int selectedImpactEffect=-1,selectedImpactEmitter=-1;
    private static com.mojang.blaze3d.platform.NativeImage beforeImpact;
    private static JsonObject pendingImpact;
    private static String renderFailure = "";
    private static float targetHpBefore;
    private static CompletableFuture<Sample> pending;
    private static final JsonArray SAMPLES = new JsonArray(), PHASES = new JsonArray();
    private static final List<JsonObject> CHANNELS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> OBS_CHANNELS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> SOUND_LIFECYCLE = new CopyOnWriteArrayList<>();
    private static AutoCloseable soundObservation;
    private static final List<JsonObject> ARTIFACTS = new java.util.ArrayList<>();
    private static final List<JsonObject> INTEGER_PACKETS=new CopyOnWriteArrayList<>();
    private static boolean done;
    private static Path output;
    private static final Consumer<PlaySoundSourceEvent> AUDIO = event -> {
        if (!handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))) return;
        var gson = new GsonBuilder().create();
        if (event.getSound() instanceof SourceHitConfirmationSoundInstance sound) {
            var row = new JsonObject(); row.addProperty("sound", sound.getLocation().getPath());
            row.add("sourceEvent", gson.toJsonTree(sound.sourceEvent()));
            row.addProperty("handle", sound.handle()); row.addProperty("sampleSlotIndex", sound.sampleSlotIndex());
            row.addProperty("relative", sound.isRelative()); row.addProperty("requestedGain", sound.getVolume());
            row.add("channelStartObservation", gson.toJsonTree(sound.channelStartObservation()));
            row.addProperty("retired", sound.retired()); row.addProperty("channelPlaying", sound.channelPlayingOnAudioThread());
            row.addProperty("channelStartNanos", System.nanoTime()); CHANNELS.add(row);
        } else if (event.getSound() instanceof SourceObsSoundInstance sound && sound.sourceEvent() != null) {
            var row = new JsonObject(); row.addProperty("sound", sound.getLocation().getPath());
            row.add("sourceEvent", gson.toJsonTree(sound.sourceEvent()));
            row.add("channelStartObservation", gson.toJsonTree(sound.channelStartObservation()));
            row.addProperty("channelStartNanos", System.nanoTime()); OBS_CHANNELS.add(row);
        }
    };
    private ArenaContactAudioClientTest() { }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static void resetForBatch() {
        cleanup(); phase = stage = ticks = totalTicks = generation = failures = 0; done = false;
        ownerId = targetId = -1; pending = null; SAMPLES.asList().clear(); PHASES.asList().clear();
        CHANNELS.clear(); OBS_CHANNELS.clear(); SOUND_LIFECYCLE.clear(); ARTIFACTS.clear();INTEGER_PACKETS.clear();
        ADMISSIONS.clear();RECEIVED_WORDS.clear();specialSelectionTick=specialInputTick=specialAdmittedTick=-1;
        WORD_LIFECYCLE.clear();
        WORLD_FRAMES.clear(); IMPACT_PIXELS.clear(); CONTACT_VISUALS.clear(); IMPACT_PIXEL_ATTEMPTS.clear(); frameParticleDraws.clear(); renderFailure = "";
        muzzleResourceId = -1; initialEffects = List.of(); secondInputTick = -1;transformInputTick=-1;transformCommitted=false;
        fixtureReadyClientTick=firstInputClientTick=-1;preparationWaitTicks=0;
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/contact-audio-") + UUID.randomUUID() + ".json");
        NeoForge.EVENT_BUS.addListener(AUDIO);
    }
    public static void cleanup() {
        closeSoundObservation();
        if(beforeImpact!=null){beforeImpact.close();beforeImpact=null;}pendingImpact=null;
        NeoForge.EVENT_BUS.unregister(AUDIO); ArenaRuntimeTests.releasePrimaryAttack();
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
        if(rejectedOverlap())ArenaHitWordClientChecks.end();
    }
    private static void next(int value) { stage = value; ticks = 0; }
    private static UnitEntity owner() {
        var mc = Minecraft.getInstance();
        return mc.player != null && mc.player.getVehicle() instanceof UnitEntity value
                && value.getTestFixtureGeneration() == generation ? value : null;
    }
    public static Integer tick() {
        if (done) return failures;
        var mc = Minecraft.getInstance();
        try {
            ticks++; if (++totalTicks > 560) throw new IllegalStateException("contact audio total timeout phase=" + phase + " stage=" + stage);
            Case current = cases().get(phase);
            if (stage == 0) {
                ArenaRuntimeTests.releasePrimaryAttack();
                secondInputTick = -1; muzzleResourceId = -1; initialEffects = List.of();transformInputTick=-1;transformCommitted=false;
                var request = new BareMetalCombatFixturePayload(current.unit(), current.fixture());
                generation = request.generation(); PacketDistributor.sendToServer(request); next(1); return null;
            }
            var owner = owner(); if (owner == null || !owner.hasAppliedUnitDefinition()) return null;
            if (stage == 1) {
                if (!firstEligible()&&ticks < 16) return null;
                var targets = mc.level.getEntitiesOfClass(UnitEntity.class, owner.getBoundingBox().inflate(80), g -> g != owner);
                if(firstEligible()&&current.expectedContacts()>0&&targets.isEmpty())return null; // wait for actual fixture delivery, not an arbitrary timer
                if (current.expectedContacts() == 0) require(targets.isEmpty(), "empty scene has a leftover victim");
                else require(targets.size() == 1, "contact fixture target count=" + targets.size());
                ownerId = owner.getId(); targetId = targets.isEmpty() ? -1 : targets.getFirst().getId();
                if(firstEligible())fixtureReadyClientTick=mc.level.getGameTime();
                targetHpBefore = targets.isEmpty() ? -1 : targets.getFirst().getHealth();
                mc.player.setYRot(0); mc.player.setXRot(0); owner.setYRot(0); owner.setXRot(0);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(current.slot()); next(2); return null;
            }
            Sample sample = poll(owner); if (sample == null) return null;
            var row = new JsonObject(); row.addProperty("phase", current.id()); row.addProperty("owner", ownerId);
            row.addProperty("clientTick", mc.level.getGameTime()); row.add("server", new GsonBuilder().create().toJsonTree(sample)); SAMPLES.add(row);
            if (stage == 2) {
                if ((!firstEligible()&&ticks < 20) || owner.getWeaponSlot() != current.slot() || sample.state() != AttackState.IDLE) return null;
                if(firstEligible())preparationWaitTicks=ticks;
                if (current.expectedContacts()>0&&current.slot()!=0 && !aimAtActualVictim(owner)) return null;
                require(sample.contacts() == 0, "confirmation fired before input/contact");
                initialEffects = dev.capsulearena.client.MechVfx.loadedEffectSnapshot(ownerId);
                if(firstEligible()&&initialEffects.isEmpty())return null; // authentic model-resource readiness; never gate on host audio decode
                decodedBuffersBeforeInput=dev.capsulearena.client.audio.SourceAudioBufferWarmup.snapshot();
                contactBufferBeforeInput=dev.capsulearena.client.audio.SourceAudioBufferWarmup.snapshotFor(owner.getUnitDefinition().getCombatWeapon(current.slot()).getSourceProfile().soundPath());
                // New lane observes, rather than requires, host decode readiness.
                // It must not be sold as "cold cache": coldness is measured.
                if(current.expectedContacts()>0&&!firstEligible())require(contactBufferBeforeInput!=null&&contactBufferBeforeInput.ready()
                        &&contactBufferBeforeInput.error().isEmpty(),"production contact buffer not decoded before first natural input");
                require(!initialEffects.isEmpty(), "model-owned CEffect table was not prepared before natural input");
                if (scenario().equals(SCENARIO)&&current.slot() == 1) {
                    var resources = initialEffects.stream().filter(e -> e.owner().equals("unit-form:10001")
                            && e.path().endsWith("0199.zfx")).toList();
                    require(resources.size() == 1, "natural rifle does not have one preconstructed 0199 descriptor");
                    muzzleResourceId = resources.getFirst().id();
                }
                inputTick = sample.gameTick();
                if(rejectedOverlap())ArenaHitWordClientChecks.begin(output.getParent().resolve(output.getFileName().toString().replace(".json","")+"-words"),
                        ownerId,targetId,dev.capsulearena.data.ArenaStatAdapter.toSourceDamage(owner.getUnitDefinition().getCombatWeapon(current.slot()).getDamage()));
                if(firstEligible())firstInputClientTick=mc.level.getGameTime();
                if(firstEligible())soundObservation=dev.capsulearena.showcase.ArenaShowcaseRecorder
                        .beginSoundLifecycleAudit(scenario(), SOUND_LIFECYCLE::add);
                ArenaRuntimeTests.pressPrimaryAttack(current.slot() == 0 ? 100 : 1); next(3); return null;
            }
            if (stage == 3) {
                require(renderFailure.isBlank(), renderFailure);
                long elapsed = sample.gameTick() - inputTick;
                if((scenario().equals(MATRIX_SCENARIO)||rejectedOverlap())&&specialInputTick<0&&sample.releases()>0)ArenaRuntimeTests.releasePrimaryAttack();
                if(rejectedOverlap()) {
                    if(specialSelectionTick<0&&sample.releases()>0&&sample.state()==AttackState.IDLE) {
                        require(sample.contacts()==0,"old missile contacted before the real special selection opportunity");
                        specialSelectionTick=sample.gameTick();ArenaKeyboardFixture.tapSlot(3);
                    }
                    if(specialSelectionTick>=0&&specialInputTick<0&&owner.getWeaponSlot()==3&&sample.state()==AttackState.IDLE) {
                        require(sample.contacts()==0,"old missile contacted before the real special input opportunity");
                        specialInputTick=sample.gameTick();ArenaRuntimeTests.pressPrimaryAttack(1);
                    }
                    if(specialInputTick>=0&&specialAdmittedTick<0&&dev.capsulearena.combat.AttackFSM.isSpecialState(sample.state()))specialAdmittedTick=sample.gameTick();
                }
                if(current.transformInFlight()&&transformInputTick<0&&sample.releases()>0&&sample.state()==AttackState.IDLE
                        &&owner.isSourceTransformInputReady()){
                    require(sample.contacts()==0,"missile reached victim before natural R opportunity");
                    transformInputTick=sample.gameTick();int key=dev.capsulearena.client.ClientSetup.TRANSFORM_KEY.getKey().getValue();
                    ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_PRESS);ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                }
                if(current.transformInFlight()&&sample.form().equals("22012"))transformCommitted=true;
                if(current.transformInFlight()&&sample.contacts()>0)require(transformCommitted,"missile contact occurred before server R commit");
                // Re-fire through the same natural input path after recovery.
                // A miss still has a real OBS/muzzle obligation on both releases.
                if (current.expectedContacts() == 0 && secondInputTick < 0 && sample.releases() == 1
                        && sample.state() == AttackState.IDLE && elapsed >= 32) {
                    secondInputTick = sample.gameTick(); ArenaRuntimeTests.pressPrimaryAttack(1); return null;
                }
                if (current.expectedContacts() == 0 && (secondInputTick < 0
                        || sample.releases() < 2 || sample.gameTick() - secondInputTick < 35)) return null;
                // Release in the admitted final action, before its contact.
                // Holding until the fifth damage roundtrip buffers a fresh
                // sixth swing; that is a second combo, not a duplicate sound.
                if (current.slot() == 0 && sample.state() == AttackState.MELEE_ATTACK && sample.combo() == 4)
                    ArenaRuntimeTests.releasePrimaryAttack();
                if (current.expectedContacts() > 0 && sample.contacts() < current.expectedContacts()) {
                    if (elapsed > 150) throw new IllegalStateException("missing natural contacts " + sample.contacts() + "/" + current.expectedContacts());
                    return null;
                }
                if (elapsed < (current.expectedContacts() == 0 ? 45 : current.slot() == 0 ? 80 : 24)) return null;
                if(rejectedOverlap()&&!ArenaHitWordClientChecks.passed()) {
                    if(elapsed>180)throw new IllegalStateException("rejected contact word lacks all actual draw/age windows");
                    return null;
                }
                ArenaRuntimeTests.releasePrimaryAttack();
                if (ticks < 8) return null;
                if(firstEligible()) {
                    require(dev.capsulearena.showcase.ArenaShowcaseRecorder.soundLifecycleFailure().isEmpty(),
                            dev.capsulearena.showcase.ArenaShowcaseRecorder.soundLifecycleFailure());
                    if(!observedVoicesTerminated())return null;
                    closeSoundObservation();
                }
                validate(current, sample);
                phase++; if (phase == cases().size()) { save(true, ""); cleanup(); done = true; return failures; }
                pending = null; next(0);
            }
        } catch (Throwable error) {
            failures++; save(false, error.toString()); cleanup(); done = true;
            CapsuleArena.LOGGER.error("[Arena contact audio] phase={} stage={}", phase, stage, error); return failures;
        }
        return null;
    }
    private static Sample poll(UnitEntity owner) {
        var mc = Minecraft.getInstance();
        if (pending != null) { if (!pending.isDone()) return null; var result = pending.join(); pending = null;
            // Pipeline read-only server sampling; do not waste every alternate
            // client tick submitting the next snapshot before sending input.
            if(rejectedOverlap())schedulePoll(owner);return result; }
        schedulePoll(owner);return null;
    }
    private static void schedulePoll(UnitEntity owner) {
        var mc = Minecraft.getInstance();
        pending = new CompletableFuture<>(); var future = pending; UUID uuid = owner.getUUID(); int victim = targetId;
        mc.getSingleplayerServer().execute(() -> {
            try {
                var source = (UnitEntity) mc.getSingleplayerServer().overworld().getEntity(uuid);
                if (source == null) throw new IllegalStateException("lost server owner");
                var entity = mc.getSingleplayerServer().overworld().getEntity(victim);
                var target = entity instanceof UnitEntity g ? g : null;
                future.complete(new Sample(source.level().getGameTime(), source.getSourceHitConfirmationSoundSequence(),
                        source.getWeaponSoundSequence(), target == null ? 0 : target.getHitReactionSequence(),
                        target == null ? -1 : target.getHealth(), source.getAttackFSM().getCurrentState(),
                        source.getAttackFSM().getComboTracker().getCurrentCombo(),source.getUnitId(),source.getWeaponSlot(),source.getSourceSp()));
            } catch (Throwable error) { future.completeExceptionally(error); }
        });
    }
    private static void validate(Case current, Sample sample) {
        require(sample.contacts() == current.expectedContacts(), "authoritative contact count mismatch: " + sample.contacts());
        var rows = CHANNELS.stream().filter(row -> {
            var event=row.getAsJsonObject("sourceEvent");var contact=event.getAsJsonObject("contact");
            return contact!=null&&contact.get("ownerId").getAsInt()==ownerId
                    &&(!rejectedOverlap()||contact.get("weaponId").getAsInt()==REJECTED_WEAPON);
        }).toList();
        require(rows.size() == current.expectedContacts(), "actual 2D channels/contact mismatch: " + rows.size());
        if (current.expectedContacts() > 0 && !rejectedOverlap()) require(sample.targetHp() < targetHpBefore, "contact did not damage the actual target");
        if(rejectedOverlap()) {
            require(specialInputTick>inputTick&&specialAdmittedTick>=specialInputTick,"natural special input/state was not observed");
            require(ADMISSIONS.size()==current.expectedContacts(),"actual old-missile contact admission count differs");
            for(var admission:ADMISSIONS) {
                require(!admission.get("senderAdmitted").getAsBoolean()&&!admission.get("damageAdmitted").getAsBoolean()
                                &&admission.get("specialState").getAsBoolean(),"old missile did not cross the actual special sender rejection");
                require(admission.get("hpBefore").equals(admission.get("hpAfter"))
                                &&admission.get("reactionBefore").equals(admission.get("reactionAfter"))
                                &&admission.get("stunBefore").equals(admission.get("stunAfter")),"rejected old missile mutated its victim");
                require(admission.get("confirmAfter").getAsLong()==admission.get("confirmBefore").getAsLong()+1
                                &&admission.get("wordAfter").getAsLong()==admission.get("wordBefore").getAsLong()+1,"rejected contact presentation was lost or duplicated");
            }
            require(RECEIVED_WORDS.size()==current.expectedContacts(),"old-missile actual word reception differs");
            require(ArenaHitWordClientChecks.passed(),"old-missile word has no selected-quad framebuffer proof");
            require(WORLD_FRAMES.stream().noneMatch(frame -> frame.get("cinematicActive").getAsBoolean()),
                    "out-of-special-range target caused a caster-only cinematic");
            require(sample.state()==AttackState.IDLE && sample.sp()==20000,
                    "zero-target special did not return to ready without extra SP settlement");
        }
        if(current.transformInFlight())require(transformInputTick>inputTick&&transformCommitted,"natural R did not commit before old missile contact");
        long handle = rows.isEmpty() ? -1 : rows.getFirst().get("handle").getAsLong();
        long sequence = 0; double maxChannelDelayMs = 0, maxContactToChannelMs = 0; long maxDispatchTickDelta = 0;
        for (var row : rows) {
            var source = row.getAsJsonObject("sourceEvent"); var contact = source.getAsJsonObject("contact");
            require(contact.get("targetId").getAsInt() == targetId, "wrong confirmation victim");
            require(contact.get("sequence").getAsLong() == ++sequence, "duplicate/reordered contact channel");
            var key=contact.getAsJsonObject("contactKey");
            require(key!=null&&key.has("shot"),"ordinary confirmation lacks factory/contact identity");
            var shot=key.getAsJsonObject("shot");
            require(shot.get("ownerUuid").equals(contact.get("callerUuid"))
                            &&shot.get("weaponId").equals(contact.get("weaponId")),"birth owner/weapon was replaced at contact");
            require(!shot.get("origin").getAsString().equals("CONTACT_ONLY"),"natural release lost its factory history");
            require(RECEIVED_WORDS.stream().anyMatch(word->key.equals(word.get("contactKey"))),"word did not receive the same contact as its sound");
            require(CONTACT_VISUALS.stream().anyMatch(visual->key.equals(visual.get("contactKey"))),"actual impact did not retain shared contact identity");
            require(row.get("relative").getAsBoolean() && row.get("requestedGain").getAsFloat() == 2,
                    "confirmation is not the native centered gain2 2D producer");
            require(row.get("handle").getAsLong() == handle, "same caller did not retain native handle across combo");
            var start = row.getAsJsonObject("channelStartObservation");
            boolean superseded=(scenario().equals(MATRIX_SCENARIO)||rejectedOverlap())&&start.get("retiredAtCallback").getAsBoolean()
                    &&rows.stream().anyMatch(later->{var c=later.getAsJsonObject("sourceEvent").getAsJsonObject("contact");
                        return later.get("handle").getAsLong()==handle&&c.get("callerUuid").equals(contact.get("callerUuid"))
                                &&c.get("serverTick").equals(contact.get("serverTick"))&&c.get("sequence").getAsLong()==contact.get("sequence").getAsLong()+1;});
            require(!start.get("predecessorPlaying").getAsBoolean()&&(superseded?!start.get("playbackRunningAfterFence").getAsBoolean():
                            !start.get("retiredAtCallback").getAsBoolean()&&start.get("playbackRunningAfterFence").getAsBoolean()),
                    "unattributed retired or overlapping 2D sample started");
            long tickDelta = source.get("dispatchGameTick").getAsLong() - contact.get("serverTick").getAsLong();
            double delayMs = (row.get("channelStartNanos").getAsLong() - source.get("dispatchNanos").getAsLong()) / 1_000_000.0;
            // Both producer and channel are in this integrated-server JVM.
            // ClientLevel gameTime leads ServerLevel gameTime at baseline;
            // their raw tick difference is not elapsed network/audio time.
            double contactDelayMs = (row.get("channelStartNanos").getAsLong()
                    - contact.get("serverDispatchNanos").getAsLong()) / 1_000_000.0;
            maxDispatchTickDelta = Math.max(maxDispatchTickDelta, tickDelta); maxChannelDelayMs = Math.max(maxChannelDelayMs, delayMs);
            maxContactToChannelMs = Math.max(maxContactToChannelMs, contactDelayMs);
            require(contactDelayMs >= delayMs && contactDelayMs < 500,
                    "same-JVM contact-to-channel retains the reported half-second regression");
            require(delayMs < 500, "actual channel retains the reported half-second regression");
        }
        // Rifle miss must still execute its real firing OBS; silence alone is not a pass.
        if(scenario().equals(SCENARIO)&&current.slot()==0){
            var combos=new java.util.HashSet<Integer>();
            for(var frame:WORLD_FRAMES)if(frame.get("owner").getAsInt()==ownerId&&frame.has("singleActionClock")
                    &&!frame.get("singleActionClock").isJsonNull()){
                var draw=frame.getAsJsonObject("actionDraw");if(draw==null||!draw.get("state").getAsString().equals("MELEE_ATTACK"))continue;
                combos.add(frame.get("combo").getAsInt());
            }
            require(combos.equals(Set.of(0,1,2,3,4)),"five melee actions did not all consume actual replicated render clocks");
            var positive=new java.util.HashSet<Integer>();
            for(var row:IMPACT_PIXELS)if(row.get("owner").getAsInt()==ownerId&&row.get("changedPixels").getAsInt()>0)
                positive.add(row.get("effect").getAsInt());
            require(positive.size()==current.expectedContacts(),"each natural melee contact needs an actual impact-emitter pixel contribution: "+positive.size());
        }
        var firing = OBS_CHANNELS.stream().filter(row -> row.getAsJsonObject("sourceEvent").get("entityId").getAsInt() == ownerId
                && row.getAsJsonObject("sourceEvent").get("producer").getAsString().equals("attack-obs")).toList();
        if (scenario().equals(SCENARIO)&&current.slot() == 1) {
            int expectedShots = current.expectedContacts() == 0 ? 2 : 1;
            require(sample.releases() == expectedShots && firing.size() == expectedShots,
                    "natural rifle release/actual firing OBS count differs");
            var retained = dev.capsulearena.client.MechVfx.loadedEffectSnapshot(ownerId);
            require(initialEffects.stream().map(e -> e.id()).collect(java.util.stream.Collectors.toSet())
                            .equals(retained.stream().map(e -> e.id()).collect(java.util.stream.Collectors.toSet())),
                    "natural attacks replaced, destroyed or lazily extended the prepared resource table");
            var frames = WORLD_FRAMES.stream().filter(f -> f.get("owner").getAsInt() == ownerId).toList();
            require(frames.size() >= 6, "natural rifle actual world framebuffer window missing");
            for (int shot = 1; shot <= expectedShots; shot++) {
                final int ordinal = shot;
                require(frames.stream().anyMatch(f -> f.get("forcedRestoreCount").getAsLong() == ordinal
                        && f.getAsJsonArray("actualParticleDrawIds").asList().stream()
                        .anyMatch(id -> id.getAsInt() == muzzleResourceId)),
                        "natural shot has no actual particle submission from the same prepared CEffect: " + shot);
            }
        }
        var result = new JsonObject(); result.addProperty("id", current.id()); result.addProperty("owner", ownerId);
        result.addProperty("birthForm",current.unit());result.addProperty("contactForm",sample.form());result.addProperty("slot",current.slot());
        result.addProperty("birthWeapon",dev.capsulearena.data.UnitRegistry.getUnit(current.unit()).getCombatWeapon(current.slot()).getSourceWeaponId());
        result.addProperty("transformInputServerTick",transformInputTick);result.addProperty("transformCommitted",transformCommitted);
        result.addProperty("target", targetId); result.addProperty("contacts", sample.contacts());
        result.addProperty("actual2dChannels", rows.size()); result.addProperty("actualFiringObsChannels", firing.size());
        result.addProperty("maxChannelDispatchDelayMs", maxChannelDelayMs); result.addProperty("maxDispatchTickDelta", maxDispatchTickDelta);
        result.addProperty("maxSameJvmContactToChannelMs", maxContactToChannelMs);
        result.addProperty("firstEligibleInputLane",firstEligible());
        if(rejectedOverlap()) {
            result.addProperty("specialSelectionServerTick",specialSelectionTick);result.addProperty("specialInputServerTick",specialInputTick);
            result.addProperty("specialAdmittedServerTick",specialAdmittedTick);result.addProperty("naturalSenderRejectedOverlap",true);
            result.add("actualAdmission",new GsonBuilder().create().toJsonTree(ADMISSIONS));result.add("actualReceivedWords",new GsonBuilder().create().toJsonTree(RECEIVED_WORDS));
            result.add("actualWordFrames",ArenaHitWordClientChecks.frames());
        }
        if(firstEligible()){
            result.addProperty("fixtureReadyClientTick",fixtureReadyClientTick);
            result.addProperty("firstInputClientTick",firstInputClientTick);
            result.addProperty("preparationWaitTicks",preparationWaitTicks);
            result.addProperty("bufferReadyAtFirstInput",contactBufferBeforeInput!=null&&contactBufferBeforeInput.ready());
            result.addProperty("forcedDecodeReadinessGate",false);
            result.addProperty("fixedPreparationWaitTicks",0);
        }
        result.add("contactBufferBeforeInput",new GsonBuilder().create().toJsonTree(contactBufferBeforeInput));
        result.add("decodedBuffersBeforeInput",new GsonBuilder().create().toJsonTree(decodedBuffersBeforeInput));
        result.add("initializedEffectResources", new GsonBuilder().create().toJsonTree(initialEffects));
        result.addProperty("preconstructedRifleEffectId", muzzleResourceId);
        result.addProperty("secondNaturalInputServerTick", secondInputTick);
        result.addProperty("passed", true); PHASES.add(result);
    }
    private static void require(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
    private static void closeSoundObservation() {
        if(soundObservation==null)return;
        try { soundObservation.close(); }
        catch(Exception error) { throw new IllegalStateException("contact audio lifecycle close",error); }
        finally { soundObservation=null; }
    }
    private static boolean observedVoicesTerminated() {
        var stops=new java.util.HashSet<Long>();
        for(var row:SOUND_LIFECYCLE)if("stop".equals(row.get("event").getAsString()))stops.add(row.get("id").getAsLong());
        var plays=SOUND_LIFECYCLE.stream().filter(row->isScenarioSoundLifecyclePlay(row,ownerId,targetId)).toList();
        return !plays.isEmpty()&&plays.stream().allMatch(row->stops.contains(row.get("id").getAsLong()));
    }
    /** Fixture ownership, not a filename/category allowlist. Host world music
     * remains in the raw ledger but cannot extend this combat case by minutes. */
    public static boolean isScenarioSoundLifecyclePlay(JsonObject row,int owner,int target){
        if(!row.has("event")||!row.get("event").getAsString().equals("play")
                ||!row.has("sourceEvent")||!row.get("sourceEvent").isJsonObject())return false;
        var source=row.getAsJsonObject("sourceEvent");
        if(source.has("entityId")){
            int entity=source.get("entityId").getAsInt();
            return entity==owner||target>=0&&entity==target;
        }
        return source.has("contact")&&source.get("contact").isJsonObject()
                &&source.getAsJsonObject("contact").has("ownerId")
                &&source.getAsJsonObject("contact").get("ownerId").getAsInt()==owner;
    }
    private static boolean aimAtActualVictim(UnitEntity owner) {
        var mc = Minecraft.getInstance();
        if (!(mc.level.getEntity(targetId) instanceof UnitEntity victim)) return false;
        var profile = victim.getUnitDefinition().getSourceMovementProfile();
        var sphere = dev.capsulearena.combat.SourceMeleeCollision.resolveTargetUnitSphere(victim.position(),
                profile.unitScaleRaw25B(), profile.unitExtentRaw31E(), profile.unitCollisionCenterYRaw322());
        var camera = mc.gameRenderer.getMainCamera(); var delta = sphere.center().subtract(camera.getPosition());
        var forward = new net.minecraft.world.phys.Vec3(camera.getLookVector());
        double along = delta.dot(forward);
        if (along > 0 && delta.subtract(forward.scale(along)).length() < sphere.radiusBlocks() * .25) return true;
        // Zero player pitch is not "aim at the victim": the source orbit is
        // above a nearby mech. Drive the real MouseHandler toward its literal
        // scene sphere instead of asserting a natural hit from an empty ray.
        double desired = -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z)));
        double error = desired - camera.getXRot();
        var mouse = dev.capsulearena.client.camera.SourceMouseProfile.load();
        double denominator = owner.getSourceCameraInputScale() * (mouse.mouseSettingRaw208() * 30.0 + 150.0);
        int dy = (int) Math.round(Math.toRadians(error) * denominator * .75);
        ((dev.capsulearena.client.camera.SourceMouseTestAccess) (Object) mc.mouseHandler)
                .capsulearena$injectMouseMotion(0, dy, 1.0 / 60.0);
        return false;
    }
    private static boolean activeRender() {
        return !done && ownerId >= 0 && stage >= 2 && phase < cases().size()
                && handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""));
    }
    public static void beforeWorldFrame() { if (activeRender()) frameParticleDraws.clear(); }
    private static boolean meleeImpactPixels(){return activeRender()&&scenario().equals(SCENARIO)&&cases().get(phase).slot()==0;}
    public static void prepareImpactFrame(dev.capsulearena.vfx.ArenaParticleDrawPlan plan){
        selectedImpactEffect=selectedImpactEmitter=-1;
        if(!meleeImpactPixels())return;var mc=Minecraft.getInstance();var own=owner();
        Set<Integer> owned=new java.util.HashSet<>();
        for(var entity:mc.level.entitiesForRendering())if(entity instanceof dev.capsulearena.entity.ArenaProjectileEntity p
                &&p.isImpactOnly()&&p.getOwner()==own&&p.getImpactTargetId()==targetId&&p.getClientImpactEffectId()>=0)owned.add(p.getClientImpactEffectId());
        for(var batch:plan.batches())if(owned.contains(batch.effect().effectId)
                &&IMPACT_PIXEL_ATTEMPTS.getOrDefault(batch.effect().effectId,0)<8
                &&IMPACT_PIXELS.stream().noneMatch(r->r.get("effect").getAsInt()==batch.effect().effectId&&r.get("changedPixels").getAsInt()>0)){
            selectedImpactEffect=batch.effect().effectId;selectedImpactEmitter=batch.emitterIndex();break;
        }
    }
    public static void beforeImpactEmitter(dev.capsulearena.vfx.ArenaEffect effect,int emitter){
        if(!meleeImpactPixels()||beforeImpact!=null||effect.effectId!=selectedImpactEffect||emitter!=selectedImpactEmitter)return;
        pendingImpact=new JsonObject();pendingImpact.addProperty("effect",effect.effectId);pendingImpact.addProperty("emitter",emitter);
        pendingImpact.addProperty("owner",ownerId);pendingImpact.addProperty("target",targetId);
        pendingImpact.addProperty("clientTick",Minecraft.getInstance().level.getGameTime());
        beforeImpact=impactFramebuffer();
    }
    public static void afterImpactEmitter(){
        if(beforeImpact==null)return;
        try(var after=impactFramebuffer()){
            int changed=0;for(int y=0;y<beforeImpact.getHeight();y++)for(int x=0;x<beforeImpact.getWidth();x++)
                if(beforeImpact.getPixelRGBA(x,y)!=after.getPixelRGBA(x,y))changed++;
            pendingImpact.addProperty("changedPixels",changed);
            var dir=output.getParent().resolve(output.getFileName().toString().replace(".json", ""));Files.createDirectories(dir);
            int index=IMPACT_PIXELS.size();
            var beforePath=dir.resolve("impact-"+index+"-before.png");var afterPath=dir.resolve("impact-"+index+"-after.png");
            beforeImpact.writeToFile(beforePath);after.writeToFile(afterPath);
            pendingImpact.addProperty("before",root().relativize(beforePath).toString().replace('\\','/'));
            pendingImpact.addProperty("after",root().relativize(afterPath).toString().replace('\\','/'));
            for(var path:List.of(beforePath,afterPath)){var a=new JsonObject();a.addProperty("path",root().relativize(path).toString().replace('\\','/'));
                a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));a.addProperty("kind","natural-melee-impact-emitter-frame");ARTIFACTS.add(a);}
            IMPACT_PIXEL_ATTEMPTS.merge(pendingImpact.get("effect").getAsInt(),1,Integer::sum);IMPACT_PIXELS.add(pendingImpact);
        }catch(Exception e){renderFailure="natural melee impact framebuffer: "+e;}
        finally{beforeImpact.close();beforeImpact=null;pendingImpact=null;}
    }
    private static com.mojang.blaze3d.platform.NativeImage impactFramebuffer(){
        int active=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE);
        int texture=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        int read=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER_BINDING);
        int draw=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int pack=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_PACK_ALIGNMENT);
        try{return net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());}
        finally{com.mojang.blaze3d.systems.RenderSystem.activeTexture(active);com.mojang.blaze3d.systems.RenderSystem.bindTexture(texture);
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER,read);
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER,draw);org.lwjgl.opengl.GL11.glPixelStorei(org.lwjgl.opengl.GL11.GL_PACK_ALIGNMENT,pack);}
    }
    public static void observeParticleDraw(dev.capsulearena.vfx.ArenaEffect effect) {
        if (activeRender()) frameParticleDraws.add(effect.effectId);
    }
    /** Actual completed world render; no forced draw, restore, creation or direct damage. */
    public static void afterWorldFrame(net.minecraft.client.Camera camera, org.joml.Matrix4f view,
                                       org.joml.Matrix4f projection) {
        if (!activeRender() || WORLD_FRAMES.size() >= 480) return;
        if(scenario().equals(SCENARIO)&&cases().get(phase).slot()==1 && muzzleResourceId<0)return; // original rifle capture begins after resource readiness
        var owner = owner(); if (owner == null) return;
        var effect = muzzleResourceId<0?null:dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(muzzleResourceId);
        if (muzzleResourceId>=0 && effect == null) { renderFailure = "preconstructed natural rifle resource vanished"; return; }
        var mc = Minecraft.getInstance();
        try (var image = net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            var dir = output.getParent().resolve(output.getFileName().toString().replace(".json", ""));
            Files.createDirectories(dir); var path = dir.resolve(String.format(java.util.Locale.ROOT,
                    "world-%04d.png", WORLD_FRAMES.size())); image.writeToFile(path);
            var gson = new GsonBuilder().create(); var row = new JsonObject();
            row.addProperty("frame", WORLD_FRAMES.size()); row.addProperty("phase", cases().get(phase).id());
            row.add("obsQuery",gson.toJsonTree(dev.capsulearena.client.renderer.UnitMeshRenderer.lastObsFrameQuery(owner)));
            row.addProperty("owner", ownerId); row.addProperty("clientTick", mc.level.getGameTime());
            for(var entity:mc.level.entitiesForRendering())if(entity instanceof dev.capsulearena.entity.ArenaProjectileEntity p
                    &&p.getOwner()==owner&&p.getOrdinaryContactKey()!=null&&p.getClientImpactEffectId()>=0){
                var key=gson.toJsonTree(p.getOrdinaryContactKey());
                if(CONTACT_VISUALS.stream().noneMatch(r->key.equals(r.get("contactKey")))){
                    var visual=new JsonObject();visual.add("contactKey",key);visual.addProperty("entity",p.getId());
                    visual.addProperty("effect",p.getClientImpactEffectId());visual.addProperty("frame",WORLD_FRAMES.size());
                    visual.addProperty("phase",cases().get(phase).id());CONTACT_VISUALS.add(visual);
                }
            }
            // Read-only evidence from the actual victim renderer in this same
            // completed world frame. Channel counts alone miss a sound deferred
            // until the HURT -> IDLE handoff (the historical showcase failure).
            if (firstEligible() && mc.level.getEntity(targetId) instanceof UnitEntity victim) {
                var reaction = new JsonObject();
                reaction.addProperty("entity", victim.getId());
                reaction.addProperty("observedNanos", System.nanoTime());
                reaction.addProperty("hitSequence", victim.getHitReactionSequence());
                reaction.addProperty("sourceSequence", victim.getSourceReactionSequence());
                reaction.addProperty("sourceAction", victim.getSourceReactionAction());
                reaction.addProperty("sourceStage", victim.getSourceReactionStage().name());
                reaction.addProperty("state", victim.getSyncedAttackFsmState().name());
                reaction.add("ordinaryContact",gson.toJsonTree(victim.getOrdinaryReactionContact()));
                reaction.add("draw", gson.toJsonTree(UnitMeshRenderer.lastActionDraw(victim)));
                reaction.add("obsQuery", gson.toJsonTree(UnitMeshRenderer.lastObsFrameQuery(victim)));
                row.add("victimReaction", reaction);
            }
            row.add("actionDraw",gson.toJsonTree(UnitMeshRenderer.lastActionDraw(owner)));
            row.add("singleActionClock",gson.toJsonTree(UnitMeshRenderer.singleActionClock(owner)));
            row.addProperty("actionSequence",owner.getCombatActionSequence());row.addProperty("combo",owner.getCombatComboIndex());
            row.addProperty("sourceUpdates",owner.getReplicatedCombatAnimationSourceUpdates());
            row.addProperty("actualTransitionWeight",UnitMeshRenderer.lastRenderedTransitionWeight(ownerId));
            row.addProperty("muzzleResourceId", muzzleResourceId);
            if(effect!=null){row.addProperty("forcedRestoreCount", effect.getSourceForcedRestoreCount());
                row.addProperty("sourceModelResourceOwned", effect.isSourceModelResourceOwned());
                row.addProperty("logicalActive", effect.isSourceLogicalActive());
                row.addProperty("particles", effect.activeParticleCount()); row.addProperty("elapsed", effect.getElapsedTime());}
            row.add("actualParticleDrawIds", gson.toJsonTree(frameParticleDraws));
            var impacts=new JsonArray();
            for(var entity:mc.level.entitiesForRendering()) if(entity instanceof dev.capsulearena.entity.ArenaProjectileEntity p
                    &&p.isImpactOnly()&&p.getOwner()==owner&&p.getImpactTargetId()==targetId){
                var impact=new JsonObject();int id=p.getClientImpactEffectId();
                impact.addProperty("entity",p.getId());impact.addProperty("uuid",p.getUUID().toString());
                impact.addProperty("target",p.getImpactTargetId());impact.addProperty("weapon",p.getSourceWeaponId());
                impact.addProperty("effect",id);impact.addProperty("path",p.getImpactEffectPath());
                impact.addProperty("scale",p.getImpactScaleRaw());impact.add("position",gson.toJsonTree(p.position()));
                var live=dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(id);
                impact.addProperty("activeParticles",live==null?0:live.activeParticleCount());
                impact.addProperty("actualSubmission",frameParticleDraws.contains(id));impacts.add(impact);
            }
            row.add("contactImpacts",impacts);
            row.add("attachments", gson.toJsonTree(dev.capsulearena.client.MechVfx.obsEffectSnapshot(ownerId)));
            row.add("camera", gson.toJsonTree(camera.getPosition())); row.add("view", gson.toJsonTree(view.get(new float[16])));
            if(rejectedOverlap()) {
                row.addProperty("cinematicActive",dev.capsulearena.client.camera.ArenaSpecialCameraController.active());
                row.add("cinematicParticipants",gson.toJsonTree(dev.capsulearena.client.camera.ArenaSpecialCameraController.cinematicParticipants()));
                row.add("actualWordDraws",gson.toJsonTree(dev.capsulearena.client.hud.ArenaHitWordRenderer.lastDraws()));
                row.add("wordStates",gson.toJsonTree(dev.capsulearena.client.hud.ArenaHitWordRenderer.stateSnapshot()));
            }
            row.add("projection", gson.toJsonTree(projection.get(new float[16])));
            row.addProperty("framebuffer", root().relativize(path).toString().replace('\\', '/')); WORLD_FRAMES.add(row);
            var artifact = new JsonObject(); artifact.addProperty("kind", "natural-weapon-world-frame");
            artifact.addProperty("path", row.get("framebuffer").getAsString());
            artifact.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            ARTIFACTS.add(artifact);
        } catch (Exception error) { renderFailure = "natural weapon framebuffer failed: " + error; }
    }
    private static Path root() { return Path.of(System.getProperty("capsulearena.tests.projectRoot", ".")).toAbsolutePath(); }
    private static void save(boolean passed, String error) {
        try {
            var gson = new GsonBuilder().setPrettyPrinting().create(); var receipt = new JsonObject();
            receipt.addProperty("scenario", scenario()); receipt.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("capturedAtUtc", Instant.now().toString()); receipt.addProperty("passed", passed); receipt.addProperty("error", error);
            receipt.add("phases", PHASES); receipt.add("samples", SAMPLES); receipt.add("actual2dChannels", gson.toJsonTree(CHANNELS));
            receipt.add("actualObsChannels", gson.toJsonTree(OBS_CHANNELS));
            if(firstEligible()){
                receipt.add("soundLifecycle",gson.toJsonTree(SOUND_LIFECYCLE));
                var scope=new JsonObject();scope.addProperty("rule","fixture-source-event-owner-v1");
                scope.addProperty("ownerId",ownerId);scope.addProperty("targetId",targetId);
                receipt.add("soundLifecycleOwnership",scope);
            }
            receipt.add("actualMeleeImpactPixels",gson.toJsonTree(IMPACT_PIXELS));
            receipt.add("actualIntegerPackets",gson.toJsonTree(INTEGER_PACKETS));
            receipt.add("ordinaryContactVisuals",gson.toJsonTree(CONTACT_VISUALS));
            receipt.add("ordinaryContactWords",gson.toJsonTree(RECEIVED_WORDS));
            if(rejectedOverlap()) {
                receipt.addProperty("ordinaryInputServerTick",inputTick);receipt.addProperty("specialSelectionServerTick",specialSelectionTick);
                receipt.addProperty("specialInputServerTick",specialInputTick);receipt.addProperty("specialAdmittedServerTick",specialAdmittedTick);
                receipt.add("actualAdmission",gson.toJsonTree(ADMISSIONS));receipt.add("actualReceivedWords",gson.toJsonTree(RECEIVED_WORDS));
                receipt.add("wordLifecycle",gson.toJsonTree(WORD_LIFECYCLE));
                receipt.add("actualWordFrames",ArenaHitWordClientChecks.frames());
                for(var frame:ArenaHitWordClientChecks.frames())for(String key:List.of("before","after")) {
                    var a=frame.getAsJsonObject().getAsJsonObject(key).deepCopy();a.addProperty("kind","natural-rejected-contact-selected-word-frame");ARTIFACTS.add(a);
                }
            }
            receipt.add("naturalWeaponWorldFrames", gson.toJsonTree(WORLD_FRAMES));
            receipt.addProperty("renderFailure", renderFailure);
            receipt.add("final2dPool", gson.toJsonTree(SourceHitConfirmationSoundInstance.samplePoolSnapshot()));
            receipt.addProperty("timingClock", "integrated-server-and-client-same-JVM-System.nanoTime");
            receipt.addProperty("claimScope", "natural MC contacts + actual 2D and OBS channels; not native prediction, original PCM or pixel parity");
            Files.createDirectories(output.getParent()); Files.writeString(output, gson.toJson(receipt) + "\n");
            var artifact = new JsonObject(); artifact.addProperty("path", root().relativize(output).toString().replace('\\', '/'));
            artifact.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output))));
            artifact.addProperty("kind", "natural-contact-actual-2d-and-obs-channel-trace"); ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena contact audio] passed={} phases={} channels={} receipt={}", passed, PHASES.size(), CHANNELS.size(), output);
        } catch (Exception errorWriting) { throw new IllegalStateException("contact audio evidence failed", errorWriting); }
    }
    public static void observeIntegerPacket(UnitEntity owner,net.minecraft.world.entity.LivingEntity target,
            dev.capsulearena.combat.WeaponSlot slot,dev.capsulearena.combat.SourceNormalDamagePacket.Delivery packet,
            float hpBefore,float hpAfter,float shieldBefore,float shieldAfter){
        if(done||owner.getId()!=ownerId||!handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var gson=new GsonBuilder().create();var row=new JsonObject();row.addProperty("owner",owner.getId());row.addProperty("target",target.getId());
        row.addProperty("weapon",slot.getSourceWeaponId());row.addProperty("combo",owner.getAttackFSM().getComboTracker().getCurrentCombo());
        row.addProperty("serverTick",owner.level().getGameTime());row.addProperty("nanoTime",System.nanoTime());row.add("packet",gson.toJsonTree(packet));
        row.addProperty("hpBefore",hpBefore);row.addProperty("hpAfter",hpAfter);row.addProperty("shieldBefore",shieldBefore);row.addProperty("shieldAfter",shieldAfter);
        INTEGER_PACKETS.add(row);
    }
    public static void observeAdmission(UnitEntity owner,net.minecraft.world.entity.LivingEntity target,
            dev.capsulearena.combat.WeaponSlot slot,boolean senderAdmitted,boolean damageAdmitted,boolean specialState,
            float hpBefore,int reactionBefore,int stunBefore,long confirmBefore,long wordBefore) {
        if(done||!rejectedOverlap()||owner.getId()!=ownerId||target.getId()!=targetId||slot==null||slot.getSourceWeaponId()!=REJECTED_WEAPON)return;
        var row=new JsonObject();row.addProperty("owner",ownerId);row.addProperty("target",targetId);row.addProperty("weapon",REJECTED_WEAPON);
        row.addProperty("serverTick",owner.level().getGameTime());row.addProperty("nanoTime",System.nanoTime());
        row.addProperty("senderAdmitted",senderAdmitted);row.addProperty("damageAdmitted",damageAdmitted);row.addProperty("specialState",specialState);
        row.addProperty("hpBefore",hpBefore);row.addProperty("hpAfter",target.getHealth());row.addProperty("reactionBefore",reactionBefore);
        row.addProperty("reactionAfter",target instanceof UnitEntity g?g.getHitReactionSequence():-1);row.addProperty("stunBefore",stunBefore);
        row.addProperty("stunAfter",target instanceof UnitEntity g?g.getSourceMeleeStunAccumulatedRaw():-1);
        row.addProperty("confirmBefore",confirmBefore);row.addProperty("confirmAfter",owner.getSourceHitConfirmationSoundSequence());
        row.addProperty("wordBefore",wordBefore);row.addProperty("wordAfter",owner.getSourceHitWordSequence());ADMISSIONS.add(row);
    }
    public static void observeReceivedWord(dev.capsulearena.network.HitWordPayload payload) {
        if(done||!handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))||payload.ownerId()!=ownerId||payload.targetId()!=targetId
                ||rejectedOverlap()&&payload.weaponPowerRaw()!=REJECTED_POWER)return;
        var row=new GsonBuilder().create().toJsonTree(payload).getAsJsonObject();row.addProperty("receivedNanos",System.nanoTime());
        row.addProperty("clientTick",Minecraft.getInstance().level.getGameTime());RECEIVED_WORDS.add(row);
    }
    public static void observeWordLifecycle(dev.capsulearena.client.hud.ArenaHitWordRenderer.WordState state) {
        if(done||!rejectedOverlap()||state.ownerId()!=ownerId||state.targetId()!=targetId||state.weaponPowerRaw()!=REJECTED_POWER)return;
        var row=new GsonBuilder().create().toJsonTree(state).getAsJsonObject();
        var participants=dev.capsulearena.client.camera.ArenaSpecialCameraController.cinematicParticipants();
        boolean cinematic=dev.capsulearena.client.camera.ArenaSpecialCameraController.active();
        row.addProperty("clientTick",Minecraft.getInstance().level.getGameTime());row.addProperty("cinematicActive",cinematic);
        row.add("participants",new GsonBuilder().create().toJsonTree(participants));
        row.addProperty("currentVisibilityGate",!cinematic||dev.capsulearena.combat.SourceHitWord.cinematicEligible(participants,state.ownerId(),state.targetId()));
        WORD_LIFECYCLE.add(row);
    }
}
