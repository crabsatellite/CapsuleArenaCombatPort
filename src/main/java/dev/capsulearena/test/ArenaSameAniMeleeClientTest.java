package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Actual source-selected weapon key/attack coverage for all nine packaged
 * shared-ANI-file melee bindings, reset between cases in one world.
 *
 * <p>Unit 11037 weapon 41172 requests five logical actions. stay2/stay3/stay4
 * share ANI10993,but BF0EA0 gives their distinct action names different raw
 * indices. BF27B0 therefore starts their own frame/handle/OBS program rather
 * than retaining stay2 merely because its animation file is the same.</p> */
public final class ArenaSameAniMeleeClientTest {
    public static final String SCENARIO =
            "runtime_render_same_ani_melee_continuation";
    public static final String U10020 = SCENARIO + "_10020";
    public static final String U10051 = SCENARIO + "_10051";
    public static final String U10118 = SCENARIO + "_10118";
    public static final String U10233 = SCENARIO + "_10233";
    public static final String U10241 = SCENARIO + "_10241";
    public static final String U11007 = SCENARIO + "_11007";
    public static final String U11044 = SCENARIO + "_11044";
    public static final String U15022 = SCENARIO + "_15022";
    private record Case(String unit, String model, int slot, int weapon) {}
    private static final java.util.Map<String, Case> CASES = java.util.Map.of(
            SCENARIO, new Case("11037", "1954", 2, 41172),
            U10020, new Case("10020", "1171", 1, 41104),
            U10051, new Case("10051", "2793", 2, 42252),
            U10118, new Case("10118", "2793", 1, 28521),
            U10233, new Case("10233", "6744", 1, 29007),
            U10241, new Case("10241", "6744", 1, 29007),
            U11007, new Case("11007", "0492", 0, 40013),
            U11044, new Case("11044", "2432", 0, 40013),
            U15022, new Case("15022", "2015", 2, 42126));
    private static String scenario = SCENARIO;
    private static Case fixture = CASES.get(SCENARIO);
    private static final String[] LOGICAL_TOKENS =
            {"stay1", "stay2", "stay3", "stay4", "stay5"};
    private static final String[] LOGICAL_ANIMATIONS = new String[5];
    private static final String[] RAW_TOKENS = new String[5];
    private static final String[] RAW_ACTIONS = new String[5];
    private static final boolean[] EXPECTED_DAMAGE = new boolean[5];
    private static int expectedRawGenerations;
    // 60 FPS / 20 client ticks. Each source action also gets one admission
    // and one resolution observation tick. This bounds capture storage only;
    // it never extends a source animation, contact or continuation window.
    private static final int CAPTURE_FRAMES_PER_CLIENT_TICK = 3;
    private static final int OBSERVATION_FENCE_TICKS_PER_ACTION = 2;
    private static final long MAXIMUM_PENDING_FRAME_BYTES = 32L * 1024 * 1024;
    private static final int[] SOURCE_TERMINAL_UPDATES = new int[5];
    private static int captureFrameLimit;
    private static int archivePendingFrameLimit;
    private static long captureRawFrameBytes;
    private static long archivePendingByteLimit;
    private static int observedOwnerId = -1, lastJournalSequence = -1, dataBatchSerial;
    private static int pendingAdmissionsAtFinish;
    private static final java.util.ArrayDeque<JsonObject> PENDING_ADMISSIONS = new java.util.ArrayDeque<>();
    private static final JsonArray ADMISSION_JOURNAL = new JsonArray();
    private static final JsonArray INPUT_REQUESTS = new JsonArray();

    public static boolean handles(String value) { return CASES.containsKey(value); }

    private static int stage;
    private static int ticks;
    private static int generation;
    private static int combo;
    private static int failures;
    private static int previousActionSequence;
    private static int admittedActionSequence;
    private static int retainedPlaybackSequence = -1;
    private static int previousWriterSerial = -1;
    private static float previousRetainedAuthoritativeFrame = -1.0f;
    private static final java.util.Map<Integer, Float> DRAW_FRAMES = new java.util.HashMap<>();
    private static final java.util.Map<Integer, Long> DRAW_EPOCHS = new java.util.HashMap<>();
    private static float healthBeforeAction;
    private static int targetId = -1;
    private static boolean done;
    private static String failure = "";
    private static Path output;
    private static BoundedFrameArchive<com.mojang.blaze3d.platform.NativeImage> archive;
    private static java.util.concurrent.CompletableFuture<Integer> archiveDrain;
    private static final java.util.Map<String, BoundedFrameArchive.Frame> ENCODED_FRAMES =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final JsonArray ADMISSIONS = new JsonArray();
    private static final JsonArray RESOLUTIONS = new JsonArray();
    private static final JsonArray CAPTURE_FAILURES = new JsonArray();
    private static final List<JsonObject> FRAMES = new ArrayList<>();
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>();
    private static final Set<Integer> ACTION_SEQUENCES = new HashSet<>();
    private static final Set<Integer> PLAYBACK_SEQUENCES = new HashSet<>();

    private ArenaSameAniMeleeClientTest() {}

    public static List<JsonObject> artifacts() {
        return List.copyOf(ARTIFACTS);
    }

    public static void resetForBatch() {
        cleanup();
        scenario = System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "");
        fixture = CASES.get(scenario);
        if (fixture == null) throw new IllegalStateException("unknown same-ANI fixture " + scenario);
        expectedRawGenerations = 0;
        captureFrameLimit = 0;
        archivePendingFrameLimit = 0;
        captureRawFrameBytes = 0;
        archivePendingByteLimit = 0;
        observedOwnerId = lastJournalSequence = -1; dataBatchSerial = 0;
        pendingAdmissionsAtFinish = 0;
        PENDING_ADMISSIONS.clear();ADMISSION_JOURNAL.asList().clear();INPUT_REQUESTS.asList().clear();
        stage = ticks = generation = combo = failures = 0;
        previousActionSequence = admittedActionSequence = -1;
        retainedPlaybackSequence = previousWriterSerial = -1;
        previousRetainedAuthoritativeFrame = -1.0f;
        healthBeforeAction = 0.0f;
        targetId = -1;
        done = false;
        failure = "";
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/same-ani-melee-") + UUID.randomUUID());
        ADMISSIONS.asList().clear();
        RESOLUTIONS.asList().clear();
        CAPTURE_FAILURES.asList().clear();
        FRAMES.clear();
        ARTIFACTS.clear();
        ACTION_SEQUENCES.clear();
        PLAYBACK_SEQUENCES.clear();
        DRAW_FRAMES.clear();
        DRAW_EPOCHS.clear();
        archive = null;
        archiveDrain = null;
        ENCODED_FRAMES.clear();
    }

    public static void cleanup() {
        observedOwnerId = -1;
        PENDING_ADMISSIONS.clear();
        ArenaRuntimeTests.releasePrimaryAttack();
        if (archive != null && !archive.snapshot().admissionClosed())
            archiveDrain = archive.finish(() -> 0);
    }

    public static Integer tick() {
        if (archiveDrain != null) {
            if (!archiveDrain.isDone() || !archive.terminated()) return null;
            try { archiveDrain.join(); }
            catch (Throwable error) { failures++; failure = "frame archive drain: " + error; }
            archiveDrain = null;
            return writeReceipt();
        }
        if (done) return failures;
        Minecraft minecraft = Minecraft.getInstance();
        try {
            if (++ticks > 360)
                throw new IllegalStateException(
                        "same-ANI melee timeout stage=" + stage + " combo=" + combo);
            if (!failure.isBlank()) throw new IllegalStateException(failure);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload(
                        fixture.unit(), "same_ani_melee_unit");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                next(1);
                return null;
            }
            UnitEntity owner = owner();
            if (owner == null || owner.getTestFixtureGeneration() != generation
                    || !owner.hasAppliedUnitDefinition()) return null;
            UnitEntity target = target(owner);
            if (target == null) return null;
            if (stage == 1) {
                if (ticks < 16 || UnitMeshRenderer.lastActionDraw(owner) == null)
                    return null;
                targetId = target.getId();
                minecraft.player.setYRot(0.0f);
                minecraft.player.setXRot(0.0f);
                owner.setYRot(0.0f);
                owner.setXRot(0.0f);
                var slot = owner.getAttackFSM().getWeaponSlot(fixture.slot());
                if (slot == null || slot.getSourceWeaponId() != fixture.weapon()
                        || slot.comboMax != 5)
                    throw new IllegalStateException(
                            "literal same-ANI fixture drifted " + fixture);
                int raw = 0;boolean sharedFile=false;
                var catalog=dev.capsulearena.combat.SourceModelActionCatalog.loadPackagedUnitModel(fixture.model());
                int previousRawIndex=-1;
                for (int index = 0; index < 5; index++) {
                    LOGICAL_ANIMATIONS[index] = slot.getAnimationId(LOGICAL_TOKENS[index]);
                    var control=slot.getSourceActionControl(LOGICAL_TOKENS[index]);
                    var source=catalog.action(control.action());
                    if(source==null||!source.animation().equals(LOGICAL_ANIMATIONS[index])
                            ||!control.equals(source.profile())||control.controls().stream().noneMatch(c->c.type()==12&&c.message()==1))
                        throw new IllegalStateException("source action/raw index/contact program differs");
                    if(index>0&&LOGICAL_ANIMATIONS[index].equals(LOGICAL_ANIMATIONS[index-1]))sharedFile=true;
                    EXPECTED_DAMAGE[index] = index == 0 || source.rawIndex()!=previousRawIndex;
                    previousRawIndex=source.rawIndex();
                    if (EXPECTED_DAMAGE[index]) { raw = index; expectedRawGenerations++; }
                    var plan=dev.capsulearena.combat.SourceActionTiming.resolve(control,source.inclusiveFrames(),
                            slot.getSourceAnimationPlaybackRate(LOGICAL_TOKENS[index]),true);
                    if(plan==null)throw new IllegalStateException("source capture window unavailable");
                    SOURCE_TERMINAL_UPDATES[index]=plan.terminalSourceUpdate();
                    int actionCaptureFrames=CAPTURE_FRAMES_PER_CLIENT_TICK
                            *(plan.durationTicks20()+OBSERVATION_FENCE_TICKS_PER_ACTION);
                    captureFrameLimit+=actionCaptureFrames;
                    archivePendingFrameLimit=Math.max(archivePendingFrameLimit,actionCaptureFrames);
                    RAW_TOKENS[index] = LOGICAL_TOKENS[raw];
                    RAW_ACTIONS[index] = slot.getSourceActionControl(RAW_TOKENS[index]).action();
                }
                if (expectedRawGenerations != 5||!sharedFile)
                    throw new IllegalStateException("fixture lost distinct raw actions sharing an ANI file");
                for (String animation : LOGICAL_ANIMATIONS) {
                    var location = net.minecraft.resources.ResourceLocation
                            .fromNamespaceAndPath(ContentIdentity.namespace(),
                                    (ContentIdentity.root()+"/animations/") + animation + ".ani");
                    if (dev.capsulearena.client.animation.ArenaAnimationManager
                            .getClip(location) == null)
                        throw new IllegalStateException(
                                "same-ANI fixture clip failed to load " + animation);
                }
                ArenaKeyboardFixture.tapSlot(fixture.slot());
                next(2);
                return null;
            }
            if (stage == 2) {
                if (owner.getWeaponSlot() != fixture.slot()
                        || owner.getSyncedAttackFsmState() != AttackState.IDLE)
                    return null;
                startAction(owner, target);
                return null;
            }
            if (stage == 3) {
                if (PENDING_ADMISSIONS.isEmpty()) return null;
                var admitted = PENDING_ADMISSIONS.removeFirst();
                if (admitted.get("combo").getAsInt() != combo)
                    throw new IllegalStateException("complete S2C journal skipped logical combo " + combo);
                admittedActionSequence = admitted.get("actionSequence").getAsInt();
                admitted.addProperty("healthBefore", healthBeforeAction);
                admitted.addProperty("consumedClientTick", owner.level().getGameTime());
                admitted.addProperty("consumedAtNanos", System.nanoTime());
                validateAdmission(admitted);
                ADMISSIONS.add(admitted);
                // A finished retained raw handle only has the literal native
                // twenty-update continuation window. Waiting for a second HUD
                // acknowledgement and two extra test ticks consumed that
                // window on fast forms (10020/10118). Send the next real key
                // immediately after the retained admission, without changing
                // source clocks or extending the gameplay continuation window.
                if (!EXPECTED_DAMAGE[combo] && combo < 4) {
                    if (target.getHealth() != healthBeforeAction)
                        throw new IllegalStateException("retained raw contact replayed on admission");
                    RESOLUTIONS.add(snapshot(owner, target, "resolution"));
                    combo++;
                    startAction(owner, target);
                    return null;
                }
                next(4);
                return null;
            }
            if (stage == 4) {
                boolean damaged = target.getHealth() < healthBeforeAction;
                if (EXPECTED_DAMAGE[combo] && !damaged) return null;
                if (combo < 4
                        && owner.getSyncedMeleeContinuationTicks() <= 0)
                    return null;
                if (!EXPECTED_DAMAGE[combo]) {
                    if (target.getHealth() != healthBeforeAction)
                        throw new IllegalStateException(
                                LOGICAL_TOKENS[combo]
                                        + " replayed retained raw contact");
                    if (ticks < 2) return null;
                } else if (target.getHealth() >= healthBeforeAction) {
                    throw new IllegalStateException(
                            LOGICAL_TOKENS[combo] + " did not damage the target");
                }
                if (combo == 4) {
                    if (owner.getSyncedAttackFsmState()
                            == AttackState.MELEE_ATTACK) return null;
                }
                RESOLUTIONS.add(snapshot(owner, target, "resolution"));
                if (combo == 4) {
                    validateCompleteness();
                    return finish();
                }
                combo++;
                startAction(owner, target);
                return null;
            }
            return null;
        } catch (Throwable error) {
            failures++;
            failure = error.toString();
            CapsuleArena.LOGGER.error("[Arena same-ANI melee] failed", error);
            return finish();
        }
    }

    private static void startAction(UnitEntity owner, UnitEntity target) {
        previousActionSequence = owner.getCombatActionSequence();
        healthBeforeAction = target.getHealth();
        observedOwnerId = owner.getId();
        // A real held pulse can legitimately admit another source continuation
        // before the next render/tick poll. Consume its actual S2C row instead
        // of sending an extra key and manufacturing a sixth logical request.
        boolean press = PENDING_ADMISSIONS.isEmpty();
        var input = new JsonObject();input.addProperty("combo",combo);
        input.addProperty("clientTick",owner.level().getGameTime());
        input.addProperty("pressed",press);input.addProperty("alreadyReplicated",PENDING_ADMISSIONS.size());
        INPUT_REQUESTS.add(input);
        if (press) ArenaRuntimeTests.pressPrimaryAttack(1);
        next(3);
    }

    /** Read-only observation of the actual complete native entity-data batch.
     * Called on the client packet executor, not a synthetic FSM entry point. */
    public static void observeReplicatedAdmission(UnitEntity owner,
            List<net.minecraft.network.syncher.SynchedEntityData.DataValue<?>> values) {
        if (done || !active() || observedOwnerId != owner.getId()
                || owner.getTestFixtureGeneration() != generation) return;
        dataBatchSerial++;
        if (owner.getSyncedAttackFsmState() != AttackState.MELEE_ATTACK
                || owner.getCombatActionSequence() == lastJournalSequence) return;
        try {
            if (!Minecraft.getInstance().isSameThread())
                throw new IllegalStateException("replicated admission was not on the client executor");
            if (ADMISSION_JOURNAL.size() >= 5)
                throw new IllegalStateException("bounded admission journal overflow");
            var victim = target(owner);
            if (victim == null) throw new IllegalStateException("replicated admission target absent");
            var row = snapshot(owner,victim,"complete-data-batch");
            row.addProperty("combo",owner.getCombatComboIndex());
            row.addProperty("admittedActionSequence",owner.getCombatActionSequence());
            row.addProperty("capturedAtNanos",System.nanoTime());
            row.addProperty("dataBatchSerial",dataBatchSerial);
            row.add("dataFieldIds",new GsonBuilder().create().toJsonTree(values.stream().map(v -> v.id()).toList()));
            ADMISSION_JOURNAL.add(row);
            PENDING_ADMISSIONS.addLast(row.deepCopy());
            lastJournalSequence = owner.getCombatActionSequence();
        } catch (Throwable error) { failure = "complete S2C admission observer: " + error; }
    }

    private static void validateAdmission(JsonObject observed) {
        String logicalToken = observed.get("logicalToken").getAsString();
        String logicalAnimation = observed.get("logicalAnimation").getAsString();
        String rawToken = observed.get("playbackToken").getAsString();
        String rawAnimation = observed.get("playbackAnimation").getAsString();
        String rawAction = observed.get("playbackSourceAction").getAsString();
        int playbackSequence = observed.get("playbackSequence").getAsInt();
        float rawFrame = observed.get("rawFrame").getAsFloat();
        int writerSerial = observed.get("writerSerial").getAsInt();
        if (!LOGICAL_TOKENS[combo].equals(logicalToken)
                || !LOGICAL_ANIMATIONS[combo].equals(logicalAnimation)
                || !RAW_TOKENS[combo].equals(rawToken)
                || !LOGICAL_ANIMATIONS[combo].equals(rawAnimation)
                || !RAW_ACTIONS[combo].equals(rawAction)
                || !fixture.model().equals(observed.get("playbackSourceModel").getAsString()))
            throw new IllegalStateException(
                    "logical/raw same-ANI identity differs at combo " + combo);
        ACTION_SEQUENCES.add(admittedActionSequence);
        PLAYBACK_SEQUENCES.add(playbackSequence);
        if (EXPECTED_DAMAGE[combo]) {
            if (combo > 0 && playbackSequence == retainedPlaybackSequence)
                throw new IllegalStateException("different raw action failed to create a new generation");
            retainedPlaybackSequence = playbackSequence;
            previousRetainedAuthoritativeFrame = rawFrame;
            previousWriterSerial = writerSerial;
        } else {
            if (playbackSequence != retainedPlaybackSequence
                    || rawFrame + 0.001f < previousRetainedAuthoritativeFrame
                    || writerSerial <= previousWriterSerial)
                throw new IllegalStateException(
                        "control1 same-ANI request restarted or rewound raw slot");
            previousRetainedAuthoritativeFrame = rawFrame;
            previousWriterSerial = writerSerial;
        }
    }

    public static void afterWorldFrame(
            net.minecraft.client.Camera camera,
            org.joml.Matrix4f view,
            org.joml.Matrix4f projection) {
        if (done || !failure.isBlank() || stage < 3 || stage > 4 || !active()) return;
        UnitEntity owner = owner();
        if (owner == null || owner.getTestFixtureGeneration() != generation)
            return;
        var draw = UnitMeshRenderer.lastActionDraw(owner);
        if (draw == null || draw.state() != AttackState.MELEE_ATTACK
                || draw.renderTick() != owner.level().getGameTime()) return;
        try {
            if (FRAMES.size() >= captureFrameLimit)
                throw new IllegalStateException(
                        "bounded same-ANI framebuffer window exceeded");
            var obs = UnitMeshRenderer.lastObsDispatch(owner);
            var query = UnitMeshRenderer.lastObsFrameQuery(owner);
            var advance = UnitMeshRenderer.lastPlaybackAdvance(owner);
            int rawGeneration = owner.getCombatPlaybackSequence();
            if(advance==null)throw new IllegalStateException("actual renderer playback epoch missing");
            Long priorEpoch=DRAW_EPOCHS.putIfAbsent(rawGeneration,advance.epoch());
            if(priorEpoch!=null&&priorEpoch.longValue()!=advance.epoch())
                throw new IllegalStateException("same raw generation changed renderer playback epoch");
            float previousDraw = DRAW_FRAMES.getOrDefault(rawGeneration, -1.0f);
            if (draw.frame() + .001f < previousDraw)
                throw new IllegalStateException("actual non-loop raw generation rewound");
            DRAW_FRAMES.put(rawGeneration, draw.frame());
            if (!EXPECTED_DAMAGE[combo]
                    && owner.getCombatActionSequence() == admittedActionSequence) {
                if (owner.getCombatPlaybackSequence()
                        != retainedPlaybackSequence
                        || !draw.animation().getPath().endsWith(LOGICAL_ANIMATIONS[combo] + ".ani")
                        || !RAW_ACTIONS[combo].equals(draw.sourceAction())
                        || obs == null
                        || !RAW_ACTIONS[combo].equals(obs.action()))
                    throw new IllegalStateException(
                            "actual renderer replayed or swapped retained ANI");
            }
            if (archive == null) {
                captureRawFrameBytes=(long)Minecraft.getInstance().getMainRenderTarget().width
                        *Minecraft.getInstance().getMainRenderTarget().height*4;
                archivePendingByteLimit=Math.min(MAXIMUM_PENDING_FRAME_BYTES,Math.multiplyExact(
                        captureRawFrameBytes,archivePendingFrameLimit));
                if(captureRawFrameBytes>archivePendingByteLimit)
                    throw new IllegalStateException("one actual framebuffer exceeds the unchanged pending memory bound");
                archive = new BoundedFrameArchive<>(output.resolve("frames.zip"),
                        LosslessFastPng.profiledEncoder(com.mojang.blaze3d.platform.NativeImage::getWidth,
                                com.mojang.blaze3d.platform.NativeImage::getHeight,
                                com.mojang.blaze3d.platform.NativeImage::getPixelsRGBA),
                        captureFrameLimit,archivePendingFrameLimit,
                        archivePendingByteLimit,256L * 1024 * 1024);
            }
            String name = String.format(java.util.Locale.ROOT, "%05d.png", FRAMES.size());
            var image = net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
            long rawBytes=(long)image.getWidth()*image.getHeight()*4;
            if(rawBytes!=captureRawFrameBytes) {
                image.close();
                throw new IllegalStateException("same-ANI framebuffer dimensions changed inside one action batch");
            }
            if (!archive.submit(image,rawBytes,
                    frame -> ENCODED_FRAMES.put(frame.file(), frame)))
                throw new IllegalStateException("bounded same-ANI frame archive refused a frame");
            var gson = new GsonBuilder().create();
            var row = new JsonObject();
            row.addProperty("file", name);
            row.addProperty("combo", owner.getCombatComboIndex());
            row.addProperty("clientTick", owner.level().getGameTime());
            row.addProperty("actionSequence", owner.getCombatActionSequence());
            row.addProperty("playbackSequence",
                    owner.getCombatPlaybackSequence());
            row.addProperty("ownerMotionGeneration", owner.getOwnerAxisMotionGeneration());
            row.addProperty("logicalToken", owner.getCombatAnimationToken());
            row.addProperty("logicalAnimation", owner.getCombatAnimationId());
            row.addProperty("playbackToken", owner.getCombatPlaybackToken());
            row.addProperty("playbackAnimation",
                    owner.getCombatPlaybackAnimationId());
            row.addProperty("playbackSourceAction",
                    owner.getCombatPlaybackSourceAction());
            row.addProperty("rawFrame", owner.getSourceCombatPlaybackFrame());
            row.addProperty("writerSerial",
                    owner.getSourceCombatPlaybackWriterSerial());
            row.add("draw", gson.toJsonTree(draw));
            row.add("obs", gson.toJsonTree(obs));
            row.addProperty("obsEventCount", obs == null || obs.data() == null ? -1 : obs.data().getTotalEventCount());
            row.add("frameQuery", gson.toJsonTree(query));
            row.add("rawSnapshot", gson.toJsonTree(owner.getReplicatedSourcePlaybackSnapshot()));
            row.add("drawClock", gson.toJsonTree(UnitMeshRenderer.singleActionClock(owner)));
            row.add("playbackAdvance",gson.toJsonTree(advance));
            row.add("camera", gson.toJsonTree(camera.getPosition()));
            row.add("view", gson.toJsonTree(view.get(new float[16])));
            row.add("projection",
                    gson.toJsonTree(projection.get(new float[16])));
            FRAMES.add(row);
        } catch (Throwable error) {
            failure = "same-ANI framebuffer: " + error;
            var rejected=new JsonObject();var gson=new GsonBuilder().create();
            rejected.addProperty("file",String.format(java.util.Locale.ROOT,"%05d.png",FRAMES.size()));
            rejected.addProperty("clientTick",owner.level().getGameTime());
            rejected.addProperty("combo",owner.getCombatComboIndex());
            rejected.addProperty("error",error.toString());
            rejected.add("draw",gson.toJsonTree(draw));
            rejected.add("rawSnapshot",gson.toJsonTree(owner.getReplicatedSourcePlaybackSnapshot()));
            if(archive!=null)rejected.add("archive",gson.toJsonTree(archive.snapshot()));
            CAPTURE_FAILURES.add(rejected);
        }
    }

    private static JsonObject snapshot(
            UnitEntity owner, UnitEntity target, String phase) {
        var row = new JsonObject();
        row.addProperty("phase", phase);
        row.addProperty("clientTick", owner.level().getGameTime());
        row.addProperty("combo", combo);
        row.addProperty("observedCombo",owner.getCombatComboIndex());
        row.addProperty("observedOwner",owner.getId());
        row.addProperty("admittedActionSequence", admittedActionSequence);
        row.addProperty("healthBefore", healthBeforeAction);
        row.addProperty("healthAfter", target.getHealth());
        row.addProperty("actionSequence", owner.getCombatActionSequence());
        row.addProperty("playbackSequence",
                owner.getCombatPlaybackSequence());
        row.addProperty("logicalToken", owner.getCombatAnimationToken());
        row.addProperty("logicalAnimation", owner.getCombatAnimationId());
        row.addProperty("playbackToken", owner.getCombatPlaybackToken());
        row.addProperty("playbackAnimation",
                owner.getCombatPlaybackAnimationId());
        row.addProperty("playbackSourceModel",
                owner.getCombatPlaybackSourceModel());
        row.addProperty("playbackSourceAction",
                owner.getCombatPlaybackSourceAction());
        row.addProperty("playbackSourceFrames",
                owner.getCombatPlaybackSourceFrames());
        row.addProperty("rawFrame", owner.getSourceCombatPlaybackFrame());
        row.addProperty("playbackRate",
                owner.getSourceCombatPlaybackRate());
        row.addProperty("writerSerial",
                owner.getSourceCombatPlaybackWriterSerial());
        row.add("rawSnapshot",new GsonBuilder().create().toJsonTree(owner.getReplicatedSourcePlaybackSnapshot()));
        row.addProperty("continuationTicks",
                owner.getSyncedMeleeContinuationTicks());
        row.addProperty("state", owner.getSyncedAttackFsmState().name());
        row.addProperty("targetReactionSequence", target.getHitReactionSequence());
        row.addProperty("targetLastWeapon", target.getLastHitWeaponId());
        row.add("ownerPosition", new GsonBuilder().create().toJsonTree(owner.position()));
        row.add("targetPosition", new GsonBuilder().create().toJsonTree(target.position()));
        row.addProperty("ownerMotionEvents", owner.getSourceOwnerAxisMotionEventCount());
        row.addProperty("ownerMotionRequestedRaw", owner.getSourceOwnerAxisMotionRequestedRaw());
        row.addProperty("ownerMotionGeneration", owner.getOwnerAxisMotionGeneration());
        row.addProperty("recoveredMotionEvents", owner.getSourceOwnerAxisRecoveredEventCount());
        return row;
    }

    private static void validateCompleteness() {
        if (ADMISSIONS.size() != 5 || RESOLUTIONS.size() != 5
                || ACTION_SEQUENCES.size() != 5 || PLAYBACK_SEQUENCES.size() != expectedRawGenerations)
            throw new IllegalStateException("five logical actions / literal raw generations were not completed exactly once");
        for (int index = 0; index < 5; index++) {
            if (ADMISSIONS.get(index).getAsJsonObject().get("combo").getAsInt() != index
                    || RESOLUTIONS.get(index).getAsJsonObject().get("combo").getAsInt() != index)
                throw new IllegalStateException("same-ANI logical action evidence was skipped or duplicated");
            final int expectedCombo = index;
            // Distinct raw actions must each traverse the actual renderer,
            // including actions which reuse the preceding ANI file.
            if (EXPECTED_DAMAGE[index] && FRAMES.stream().noneMatch(row -> row.get("combo").getAsInt() == expectedCombo))
                throw new IllegalStateException("an original raw action had no actual completed-world draw");
            if(index>0&&EXPECTED_DAMAGE[index]) {
                int previous=ADMISSIONS.get(index-1).getAsJsonObject().get("playbackSequence").getAsInt();
                int current=ADMISSIONS.get(index).getAsJsonObject().get("playbackSequence").getAsInt();
                if(!DRAW_EPOCHS.containsKey(previous)||!DRAW_EPOCHS.containsKey(current)
                        ||DRAW_EPOCHS.get(current)<=DRAW_EPOCHS.get(previous))
                    throw new IllegalStateException("distinct raw action did not restart actual renderer epoch");
            }
        }
        if (ADMISSION_JOURNAL.size()!=5 || !PENDING_ADMISSIONS.isEmpty())
            throw new IllegalStateException("complete S2C admission journal was truncated or not drained");
        var owner = owner();
        var slot = owner.getAttackFSM().getWeaponSlot(fixture.slot());
        int motions = 0; double requested = 0;
        for (String raw : java.util.Arrays.stream(RAW_TOKENS).distinct().toList())
            for (var control : slot.getSourceActionControl(raw).controls())
                if (control.type() == 15 || control.type() == 16 || control.type() == 27) {
                    motions++; requested += Math.abs(control.value());
                }
        if (owner.getSourceOwnerAxisMotionEventCount() != motions
                || Math.abs(owner.getSourceOwnerAxisMotionRequestedRaw() - requested) > 1e-5)
            throw new IllegalStateException("actual pilot owner-axis stream lost or replayed source writes: actual="
                    + owner.getSourceOwnerAxisMotionEventCount() + "/" + owner.getSourceOwnerAxisMotionRequestedRaw()
                    + " expected=" + motions + "/" + requested);
    }

    private static Integer finish() {
        done = true;
        pendingAdmissionsAtFinish = PENDING_ADMISSIONS.size();
        cleanup();
        return archiveDrain == null ? writeReceipt() : null;
    }

    /** Only after the asynchronous PNG/ZIP worker has drained and terminated. */
    private static Integer writeReceipt() {
        try {
            if (archive != null) {
                var state = archive.snapshot();
                if (!state.failure().isBlank() || state.pending() != 0 || state.written() != FRAMES.size()
                        || state.submitted() != FRAMES.size() || ENCODED_FRAMES.size() != FRAMES.size()) {
                    failures++;
                    if(failure.isBlank())failure = "incomplete same-ANI lossless frame archive: " + state;
                }
            }
            var unarchived=new JsonArray();
            for (var row : FRAMES) {
                var encoded = ENCODED_FRAMES.get(row.get("file").getAsString());
                if (encoded == null) {
                    unarchived.add(row.get("file").getAsString());
                    row.addProperty("archiveStatus","missing");
                } else {
                    row.addProperty("sha256", encoded.sha256());
                    row.addProperty("archiveStatus","written");
                    row.add("archiveTiming",new GsonBuilder().create().toJsonTree(encoded));
                }
            }
            if(!unarchived.isEmpty()){
                failures++;
                if(failure.isBlank())failure="actual world frames were not archived";
            }
            Files.createDirectories(output);
            var receipt = new JsonObject();
            receipt.addProperty("scenario", scenario);
            receipt.addProperty("sessionId",
                    System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("passed", failures == 0);
            receipt.addProperty("failure", failure);
            receipt.addProperty("unit", fixture.unit());
            receipt.addProperty("weapon", fixture.weapon());
            receipt.addProperty("slot", fixture.slot());
            receipt.addProperty("model", fixture.model());
            var actor = owner();
            receipt.addProperty("owner", actor == null ? -1 : actor.getId());
            receipt.addProperty("ownerMotionEvents", actor == null ? -1 : actor.getSourceOwnerAxisMotionEventCount());
            receipt.addProperty("ownerMotionRequestedRaw", actor == null ? -1 : actor.getSourceOwnerAxisMotionRequestedRaw());
            receipt.addProperty("recoveredMotionEvents", actor == null ? -1 : actor.getSourceOwnerAxisRecoveredEventCount());
            if (archive != null) receipt.add("frameArchive", new GsonBuilder().create().toJsonTree(archive.snapshot()));
            receipt.addProperty("target", targetId);
            receipt.addProperty("actionSequenceCount",
                    ACTION_SEQUENCES.size());
            receipt.addProperty("playbackSequenceCount",
                    PLAYBACK_SEQUENCES.size());
            receipt.addProperty("retainedTransitionCount", ADMISSIONS.asList().stream()
                    .map(row -> row.getAsJsonObject().get("combo").getAsInt())
                    .filter(value -> !EXPECTED_DAMAGE[value]).count());
            receipt.addProperty("actualWorldFrames", FRAMES.size());
            receipt.addProperty("captureFrameLimit",captureFrameLimit);
            receipt.add("sourceTerminalUpdates",new GsonBuilder().create().toJsonTree(SOURCE_TERMINAL_UPDATES));
            receipt.addProperty("captureFramesPerClientTick",CAPTURE_FRAMES_PER_CLIENT_TICK);
            receipt.addProperty("observationFenceTicksPerAction",OBSERVATION_FENCE_TICKS_PER_ACTION);
            receipt.addProperty("archivePendingFrameLimit",archivePendingFrameLimit);
            receipt.addProperty("captureRawFrameBytes",captureRawFrameBytes);
            receipt.addProperty("archivePendingByteLimit",archivePendingByteLimit);
            receipt.add("unarchivedFrameFiles",unarchived);
            receipt.add("captureFailures",CAPTURE_FAILURES);
            receipt.add("admissions", ADMISSIONS);
            receipt.addProperty("admissionObservation","complete-client-data-batches");
            receipt.addProperty("pendingAdmissionCountAtFinish",pendingAdmissionsAtFinish);
            receipt.add("admissionJournal",ADMISSION_JOURNAL);
            receipt.add("inputRequests",INPUT_REQUESTS);
            receipt.add("resolutions", RESOLUTIONS);
            receipt.add("frames",
                    new GsonBuilder().create().toJsonTree(FRAMES));
            Path receiptPath = output.resolve("receipt.json");
            Files.writeString(receiptPath,
                    new GsonBuilder().setPrettyPrinting()
                            .create().toJson(receipt) + "\n");
            artifact(receiptPath, "same-ani-melee-receipt");
            Path frames = output.resolve("frames.zip");
            if (Files.isRegularFile(frames))
                artifact(frames, "same-ani-melee-frames");
        } catch (Throwable error) {
            failures++;
            failure = error.toString();
            CapsuleArena.LOGGER.error(
                    "[Arena same-ANI melee] receipt failed", error);
        }
        return failures;
    }

    private static void next(int value) {
        stage = value;
        ticks = 0;
    }

    private static UnitEntity owner() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null
                && minecraft.player.getVehicle() instanceof UnitEntity value
                ? value : null;
    }

    private static UnitEntity target(UnitEntity owner) {
        if (owner == null || owner.level() == null) return null;
        if (targetId >= 0
                && owner.level().getEntity(targetId) instanceof UnitEntity target
                && target.isAlive()) return target;
        return owner.level().getEntitiesOfClass(
                        UnitEntity.class,
                        owner.getBoundingBox().inflate(24.0),
                        value -> value != owner && value.isAlive())
                .stream().findFirst().orElse(null);
    }

    private static boolean active() {
        return scenario.equals(System.getProperty(
                ArenaScenarioTests.SCENARIOS_PROP, "")) && handles(scenario);
    }

    private static Path root() {
        return Path.of(System.getProperty(
                ArenaScenarioTests.PROJECT_ROOT_PROP, "."))
                .toAbsolutePath().normalize();
    }

    private static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static void artifact(Path path, String kind) throws Exception {
        var row = new JsonObject();
        row.addProperty("kind", kind);
        row.addProperty("path", root().relativize(
                path.toAbsolutePath().normalize())
                .toString().replace('\\', '/'));
        row.addProperty("sha256", hash(Files.readAllBytes(path)));
        ARTIFACTS.add(row);
    }
}
