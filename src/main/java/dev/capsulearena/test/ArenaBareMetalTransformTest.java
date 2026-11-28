package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.BareMetalTestControlPayload;

/**
 * Multi-tick integrated-client transform trace.
 *
 * <p>This drives the registered R {@link KeyMapping}, the real client-to-server
 * payload, server form commit, entity-data replication, and target-form weapon
 * definitions for reciprocal and one-way examples.</p>
 */
public final class ArenaBareMetalTransformTest {
    private static final int STAGE_TIMEOUT_TICKS = 200;
    private static Stage stage = Stage.PREPARE_BIDIRECTIONAL;
    private static int stageTicks;
    private static int failures;
    /** HP and shield of the server unit just before the interrupt hit. */
    private static volatile float interruptHealthBefore;
    private static volatile float interruptShieldBefore;
    /** Server ticks of the delayed 10083 -> 10082 transform before the interrupt hit lands. */
    private static final int INTERRUPT_HIT_PENDING_TICKS = 3;
    private static volatile java.util.UUID interruptHitUnit;
    private static volatile int interruptHitPendingTicks;
    private static volatile boolean interruptHitApplied;
    private static volatile String interruptHitFailure = "";
    private static boolean interruptHitListening;
    /** The interrupt hit lands on the server unit while its delayed transform is still pending.
     * Sending it from the client after a network round trip raced the 16-frame change_ms action. */
    private static final java.util.function.Consumer<net.neoforged.neoforge.event.tick.ServerTickEvent.Post>
            INTERRUPT_HIT = event -> {
        var uuid = interruptHitUnit;
        if (uuid == null || !(event.getServer().overworld().getEntity(uuid) instanceof UnitEntity machine)) return;
        if (!"10083".equals(machine.getUnitId()) || !"10082".equals(machine.getPendingTransformUnitId())) {
            if (interruptHitPendingTicks > 0) {
                interruptHitFailure = "delayed transform committed before the interrupt hit: unit=" + machine.getUnitId();
                interruptHitUnit = null;
            }
            return;
        }
        if (++interruptHitPendingTicks < INTERRUPT_HIT_PENDING_TICKS) return;
        interruptHealthBefore = machine.getHealth();
        interruptShieldBefore = machine.getSyncedSourceShieldCurrent();
        // UNKNOWN keeps this synthetic hit out of the source shield direction/material gate, so
        // the asserted HP change proves the interruption reached the unit.
        machine.getAttackFSM().handleHit(5.0f, new net.minecraft.world.phys.Vec3(0.0, 0.0, 1.0), 0.0f,
                dev.capsulearena.combat.WeaponHitType.UNKNOWN, dev.capsulearena.combat.SourceShieldHitResolver.CLASS_1);
        interruptHitApplied = true;
        interruptHitUnit = null;
    };
    private static boolean initialEarlyRequestSent;
    private static boolean initialFixtureRetried;
    private static boolean initialReadyRejectionObserved;
    private static int fixtureGeneration;
    private static int initialEarlyRejectionsBefore;
    private static int resetEarlyRejectionsBefore;
    private static int standardAmmoBefore, alternateAmmoBefore;
    private static boolean weaponBankRoundTripVerified;
    private static com.google.gson.JsonArray trace=new com.google.gson.JsonArray();
    private static final java.util.List<com.google.gson.JsonObject> artifacts=new java.util.ArrayList<>();
    private static boolean receiptWritten;
    private static final java.util.Map<String,java.util.Set<Integer>> transformRenderFrames=new java.util.LinkedHashMap<>();
    private static com.google.gson.JsonArray renderedTransforms=new com.google.gson.JsonArray();
    private static com.google.gson.JsonObject pendingWorldFrame;
    private static long worldFrameIndex;
    private static int recoveryRenderFrames;
    /** World frame index when the current stage began. */
    private static long stageWorldFrame;
    private static java.util.UUID recoveryEntity;
    private static int framebufferFrames;
    private static int transformWorldFrames;
    private static int missingProductionFrames;
    private static boolean transformDrawRequired;
    private static java.nio.file.Path framebufferDirectory;
    private static final int MAX_FRAMEBUFFER_FRAMES=2048;
    /** Server read of a commit-after release, taken when the client sees the committed form. */
    private static java.util.concurrent.CompletableFuture<Boolean> serverReleaseCheck;
    /** The committed form's transform commits before its animation, so it releases afterwards. */
    private static boolean releaseFollowsAnimation;
    /** Server sample of the short transform: {released, local ready ticks}. */
    private static java.util.concurrent.CompletableFuture<int[]> serverReadySample;

    private ArenaBareMetalTransformTest() {}

    public static void resetForBatch() {
        stage=Stage.PREPARE_BIDIRECTIONAL;stageTicks=failures=0;interruptHealthBefore=0;
        stopInterruptHit();interruptHitPendingTicks=0;interruptHitApplied=false;interruptHitFailure="";
        initialEarlyRequestSent=weaponBankRoundTripVerified=false;resetEarlyRejectionsBefore=0;
        initialFixtureRetried=initialReadyRejectionObserved=false;fixtureGeneration=initialEarlyRejectionsBefore=0;
        standardAmmoBefore=alternateAmmoBefore=0;
        trace=new com.google.gson.JsonArray();artifacts.clear();receiptWritten=false;
        transformRenderFrames.clear();renderedTransforms=new com.google.gson.JsonArray();
        pendingWorldFrame=null;worldFrameIndex=0;stageWorldFrame=0;recoveryRenderFrames=framebufferFrames=0;framebufferDirectory=null;
        recoveryEntity=null;serverReleaseCheck=null;releaseFollowsAnimation=false;serverReadySample=null;
        transformWorldFrames=missingProductionFrames=0;transformDrawRequired=false;
    }
    public static java.util.List<com.google.gson.JsonObject> artifacts(){return java.util.List.copyOf(artifacts);}

    /** @return null while running, otherwise the final failure count. */
    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.getSingleplayerServer() == null) {
            return null;
        }
        stageTicks++;
        var observed=currentMachine();
        if(observed!=null){
            var row=new com.google.gson.JsonObject();row.addProperty("stage",stage.name());row.addProperty("tick",minecraft.level.getGameTime());
            row.addProperty("unit",observed.getUnitId());row.addProperty("slot",observed.getWeaponSlot());
            row.addProperty("hp",observed.getHealth());row.addProperty("state",observed.getSyncedAttackFsmState().name());
            row.addProperty("transformAction",observed.getTransformAnimationAction());
            row.addProperty("transformDuration",observed.getTransformDurationTicks());
            row.addProperty("transformInitialRate",observed.getTransformSourceInitialRate());
            row.addProperty("transformReady",observed.isSourceTransformInputReady());
            row.addProperty("movementState",observed.getMovementState());
            for(int slot=0;slot<4;slot++){row.addProperty("weapon"+slot,observed.getSyncedWeaponHudSourceWeaponId(slot));row.addProperty("ammo"+slot,observed.getSyncedWeaponHudAmmoCurrent(slot));}
            row.addProperty("actualRendererObserved",dev.capsulearena.client.renderer.UnitMeshRenderer.lastActionDraw(observed)!=null);
            trace.add(row);
        }
        if (stageTicks > STAGE_TIMEOUT_TICKS) {
            fail("stage timed out: " + stage);
            return finish();
        }

        return switch (stage) {
            case PREPARE_BIDIRECTIONAL -> prepare("10082", Stage.WAIT_BIDIRECTIONAL_SOURCE);
            case WAIT_BIDIRECTIONAL_SOURCE -> waitForInitialLocalReadyGate();
            case WAIT_BANK_RIFLE_SELECTED -> {
                var entity = currentMachine();
                if (entity != null && entity.getWeaponSlot() == 1
                        && entity.getSyncedWeaponHudSourceWeaponId(1) == 42644
                        && entity.getSyncedAttackFsmState() == dev.capsulearena.combat.AttackState.IDLE) {
                    standardAmmoBefore = entity.getSyncedWeaponHudAmmoCurrent(1);
                    ArenaRuntimeTests.pressPrimaryAttack(2);
                    advance(Stage.WAIT_BANK_RIFLE_FIRED);
                }
                yield null;
            }
            case WAIT_BANK_RIFLE_FIRED -> waitForBankShot(1, standardAmmoBefore,
                    Stage.WAIT_BIDIRECTIONAL_TARGET);
            case WAIT_BIDIRECTIONAL_TARGET -> waitForForm("10083", () -> {
                verifyWeaponSet("10083", 42646, 43480, 2);
                verifyTransformEnvelope("change_ma", 10, 0, "10083");
                // Source TransformUpdate does not poll R. A second physical
                // edge must neither restart nor reverse the active animation.
                pressOriginalTransformKey();
                advance(Stage.WAIT_BIDIRECTIONAL_RECOVERY);
            });
            case WAIT_BIDIRECTIONAL_RECOVERY -> waitForIdleThen(() -> {
                verifyCurrentForm("10083", "repeated R changed active transform target");
                if (stageTicks > 15) {
                    fail("transform did not release directly after the 10-tick source animation");
                }
                var entity = currentMachine();
                alternateAmmoBefore = entity.getSyncedWeaponHudAmmoCurrent(0);
                ArenaRuntimeTests.pressPrimaryAttack(2);
                advance(Stage.WAIT_BANK_ALT_FIRED);
            });
            case WAIT_BANK_ALT_FIRED -> waitForBankShot(0, alternateAmmoBefore,
                    Stage.WAIT_BIDIRECTIONAL_RETURN);
            case WAIT_BIDIRECTIONAL_RETURN -> waitForForm("10082", () -> {
                verifyWeaponSet("10082", 42643, 43479, 4);
                checkTransformRelease("10082");
                advance(Stage.WAIT_BIDIRECTIONAL_RETURN_RELEASE);
            });
            case WAIT_BIDIRECTIONAL_RETURN_RELEASE -> waitForCommitAfterRelease(Stage.WAIT_BANK_RETURN_HUD);
            case WAIT_BANK_RETURN_HUD -> {
                var entity = currentMachine();
                if (entity != null && entity.getSyncedWeaponHudSourceWeaponId(1) == 42644
                        &&entity.isSourceTransformInputReady()) {
                    if (entity.getSyncedWeaponHudAmmoCurrent(1) != standardAmmoBefore - 1)
                        fail("MS rifle ammo refilled or changed across source transform round trip");
                    pressOriginalTransformKey();
                    advance(Stage.WAIT_BANK_ALT_RETURN);
                }
                yield null;
            }
            case WAIT_BANK_ALT_RETURN -> waitForForm("10083", () -> {
                var entity = currentMachine();
                if (entity.getSyncedWeaponHudSourceWeaponId(0) != 42646) return;
                if (entity.getSyncedWeaponHudAmmoCurrent(0) != alternateAmmoBefore - 1)
                    fail("MA rifle ammo refilled or changed across source transform round trip");
                weaponBankRoundTripVerified = failures == 0;
                CapsuleArena.LOGGER.info("[Arena weapon bank client] physical fire/R roundtrip MS={}->{} MA={}->{} passed={}",
                        standardAmmoBefore, standardAmmoBefore - 1, alternateAmmoBefore,
                        entity.getSyncedWeaponHudAmmoCurrent(0), weaponBankRoundTripVerified);
                advance(Stage.PREPARE_INTERRUPT);
            });
            // A prepared 10083 starts in its constructor bank, whose change_ma the model lacks. The
            // alternate-bank 10083 that plays change_ms is reached from 10082 through R.
            case PREPARE_INTERRUPT -> prepare("10082", Stage.WAIT_INTERRUPT_ENTRY);
            case WAIT_INTERRUPT_ENTRY -> waitForReadyForm("10082", () -> {
                pressOriginalTransformKey();
                advance(Stage.WAIT_INTERRUPT_SOURCE);
            });
            case WAIT_INTERRUPT_SOURCE -> waitForReadyForm("10083", () -> {
                armInterruptHit(currentMachine());
                pressOriginalTransformKey();
                advance(Stage.WAIT_INTERRUPT_HIT);
            });
            case WAIT_INTERRUPT_HIT -> waitForInterruptHit(() -> advance(Stage.WAIT_INTERRUPT_RELEASE));
            case WAIT_INTERRUPT_RELEASE -> waitForInterruptedRelease(() ->
                    advance(Stage.PREPARE_NO_RESET));
            case PREPARE_NO_RESET -> prepare("10106", Stage.WAIT_NO_RESET_SOURCE);
            case WAIT_NO_RESET_SOURCE -> waitForReadyForm("10106", () -> {
                pressOriginalTransformKey();
                advance(Stage.WAIT_NO_RESET_TARGET);
            });
            case WAIT_NO_RESET_TARGET -> waitForForm("10107", () ->
                    advance(Stage.WAIT_NO_RESET_RELEASE));
            case WAIT_NO_RESET_RELEASE -> waitForIdleThen(() -> {
                UnitEntity entity = currentMachine();
                if (entity == null || entity.getSourceTransformLocalReadyTicks() != 9) {
                    fail("condition-3 target reset the local ready latch");
                }
                pressOriginalTransformKey();
                advance(Stage.WAIT_NO_RESET_RETURN);
            });
            case WAIT_NO_RESET_RETURN -> waitForForm("10106", () ->
                    advance(Stage.PREPARE_RESET_COOLDOWN));
            case PREPARE_RESET_COOLDOWN -> prepare(
                    "16050", Stage.WAIT_RESET_COOLDOWN_SOURCE);
            case WAIT_RESET_COOLDOWN_SOURCE -> waitForReadyForm("16050", () -> {
                pressOriginalTransformKey();
                advance(Stage.WAIT_RESET_COOLDOWN_TARGET);
            });
            case WAIT_RESET_COOLDOWN_TARGET -> waitForForm("16051", () ->
                    advance(Stage.WAIT_RESET_COOLDOWN_RELEASE));
            case WAIT_RESET_COOLDOWN_RELEASE -> waitForServerRelease(ready -> {
                // 7-tick transform, latch reset on accept, 9-tick latch: still counting at release.
                if (ready >= 9) fail("short condition-0 transform did not expose its post-release ready wait: ready=" + ready);
                resetEarlyRejectionsBefore = ClientSetup.getRejectedLocalTransformInputs();
                pressOriginalTransformKey();
                advance(Stage.VERIFY_RESET_COOLDOWN_REJECTION);
            });
            case VERIFY_RESET_COOLDOWN_REJECTION -> afterTicks(1, () -> {
                UnitEntity entity = currentMachine();
                // A locally refused R sends no request; the previous transform's presentation may
                // still be drawing its last frame here, so its action name is not checked.
                if (entity == null || !"16051".equals(entity.getUnitId())
                        || ClientSetup.getRejectedLocalTransformInputs() <= resetEarlyRejectionsBefore) {
                    fail("condition-0 short transform ignored its local ready-latch reset");
                }
                advance(Stage.WAIT_RESET_COOLDOWN_READY);
            });
            case WAIT_RESET_COOLDOWN_READY -> waitForReadyForm("16051", () -> {
                    pressOriginalTransformKey();
                    advance(Stage.WAIT_RESET_COOLDOWN_RETURN);
                });
            case WAIT_RESET_COOLDOWN_RETURN -> waitForForm("16050", () ->
                    advance(Stage.PREPARE_ONE_WAY));
            case PREPARE_ONE_WAY -> prepare("10055", Stage.WAIT_ONE_WAY_SOURCE);
            case WAIT_ONE_WAY_SOURCE -> waitForReadyForm("10055", () -> {
                pressOriginalTransformKey();
                advance(Stage.WAIT_ONE_WAY_TARGET);
            });
            case WAIT_ONE_WAY_TARGET -> waitForForm("10054", () -> {
                verifyWeaponSet("10054", 45119, 43314, 4);
                verifyTransformEnvelope("change_ma", 27, 0, "10054");
                advance(Stage.WAIT_ONE_WAY_RECOVERY);
            });
            case WAIT_ONE_WAY_RECOVERY -> waitForIdleThen(() -> {
                pressOriginalTransformKey();
                advance(Stage.VERIFY_ONE_WAY_REJECTION);
            });
            case VERIFY_ONE_WAY_REJECTION -> afterTicks(25, () -> {
                UnitEntity entity = currentMachine();
                if (entity == null || !"10054".equals(entity.getUnitId())) {
                    fail("one-way target changed after a second R input");
                }
                advance(Stage.PREPARE_RECOVERED_CARRIER);
            });
            case PREPARE_RECOVERED_CARRIER -> prepare(
                    "20017", Stage.WAIT_RECOVERED_CARRIER_SOURCE);
            case WAIT_RECOVERED_CARRIER_SOURCE -> waitForReadyForm("20017", () -> {
                verifyRecoveredCarrier("20017", "3193", "change_ms");
                pressOriginalTransformKey();
                advance(Stage.WAIT_RECOVERED_CARRIER_TARGET);
            });
            case WAIT_RECOVERED_CARRIER_TARGET -> waitForForm("20018", () -> {
                verifyRecoveredCarrier("20018", "3199", "change_ms");
                verifyWeaponSet("20018", 45167, 43365, 4);
                checkTransformRelease("20018");
                advance(Stage.WAIT_RECOVERED_CARRIER_RELEASE);
            });
            case WAIT_RECOVERED_CARRIER_RELEASE -> waitForCommitAfterRelease(Stage.PREPARE_UNIT_20019);
            case PREPARE_UNIT_20019 -> prepare("20019", Stage.WAIT_UNIT_20019_SOURCE);
            case WAIT_UNIT_20019_SOURCE -> waitForReadyForm("20019", () -> {
                verifyRecoveredCarrier("20019", "3233", "change_ms");
                pressOriginalTransformKey();
                advance(Stage.WAIT_UNIT_20019_TARGET);
            });
            case WAIT_UNIT_20019_TARGET -> waitForForm("20020", () -> {
                verifyRecoveredCarrier("20020", "3273", "change_ms");
                verifyWeaponSet("20020", 45180, 43369, 4);
                checkTransformRelease("20020");
                advance(Stage.WAIT_UNIT_20019_RELEASE);
            });
            case WAIT_UNIT_20019_RELEASE -> waitForCommitAfterRelease(Stage.PREPARE_UNIT_12027);
            case PREPARE_UNIT_12027 -> prepare("12027", Stage.WAIT_UNIT_12027_SOURCE);
            case WAIT_UNIT_12027_SOURCE -> waitForReadyForm("12027", () -> {
                verifyRecoveredCarrier("12027", "tw20120113_3173", "");
                verifyLiveTransformCarrier("12027",false);
                pressOriginalTransformKey();
                advance(Stage.WAIT_UNIT_12027_TARGET);
            });
            case WAIT_UNIT_12027_TARGET -> waitForForm("12028", () -> {
                verifyRecoveredCarrier("12028", "tw20120113_3177", "");
                verifyLiveTransformCarrier("12028",true);
                verifyWeaponSet("12028", 45150, 43355, 3);
                verifyTransformEnvelope("change_ma", 10, 0, "12028");
                advance(Stage.WAIT_UNIT_12027_RELEASE);
            });
            case WAIT_UNIT_12027_RELEASE -> waitForIdleThen(() -> {
                verifyTransformReleased(); advance(Stage.PREPARE_UNIT_21006);
            });
            case PREPARE_UNIT_21006 -> prepare("21006", Stage.WAIT_UNIT_21006_SOURCE);
            case WAIT_UNIT_21006_SOURCE -> waitForReadyForm("21006", () -> {
                verifyRecoveredCarrier("21006", "2962", "change_ma");
                pressOriginalTransformKey();
                advance(Stage.WAIT_UNIT_21006_TARGET);
            });
            case WAIT_UNIT_21006_TARGET -> waitForForm("21007", () -> {
                verifyRecoveredCarrier("21007", "2971", "change_ms");
                verifyWeaponSet("21007", 45116, 43313, 4);
                verifyTransformEnvelope("change_ma", 10, 0, "21007");
                advance(Stage.WAIT_UNIT_21006_RELEASE);
            });
            case WAIT_UNIT_21006_RELEASE -> waitForIdleThen(() -> {
                verifyTransformReleased(); advance(Stage.COMPLETE);
            });
            case COMPLETE -> finish();
        };
    }

    private static boolean activeRenderTest() {
        return Boolean.getBoolean("capsulearena.tests.enabled")&&!receiptWritten
                &&"runtime_input_transform".equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));
    }
    public static boolean observesProductionDraw(UnitEntity entity) {
        return activeRenderTest()&&Minecraft.getInstance().player!=null
                &&Minecraft.getInstance().player.getVehicle()==entity;
    }
    /** Called before the one real world renderer; prevents stale last-draw receipts. */
    public static void beforeWorldFrame() {
        if(!activeRenderTest())return;
        pendingWorldFrame=null;worldFrameIndex++;
        var entity=currentMachine();
        transformDrawRequired=entity!=null && entity.getMovementState()==UnitEntity.STATE_TRANSFORM
                &&!entity.getTransformAnimationAction().isBlank();
        if(transformDrawRequired)transformWorldFrames++;
    }
    /** Called by production render() after actual mesh submissions in this world frame. */
    public static void observeProductionDraw(UnitEntity entity,UnitDefinition body,
            ResourceLocation model,ResourceLocation animation,String sourceAction,float sourceFrame,
            boolean finite,int displayedSlot,java.util.List<String> nodes,boolean attachmentModelMatches) {
        if(!observesProductionDraw(entity))return;
        String action=entity.getTransformAnimationAction();
        boolean transforming=entity.getMovementState()==UnitEntity.STATE_TRANSFORM&&!action.isBlank();
        if(transforming){recoveryRenderFrames=4;recoveryEntity=entity.getUUID();}
        else if(recoveryRenderFrames<=0)return;
        else if(!entity.getUUID().equals(recoveryEntity)){
            fail("fixture replaced the transform owner before its recovery world frames completed");return;
        }
        var row=new com.google.gson.JsonObject();
        String carrier=transforming?entity.getTransformVisualUnitId()+":"+action:"recovery:"+body.getUnitId();
        row.addProperty("worldFrame",worldFrameIndex);row.addProperty("carrier",carrier);
        row.addProperty("entity",entity.getId());row.addProperty("bodyUnit",entity.getUnitId());
        row.addProperty("resolvedBodyUnit",body.getUnitId());row.addProperty("renderedModel",model.toString());
        row.addProperty("ani",animation==null?"":animation.toString());row.addProperty("sourceAction",sourceAction);
        row.addProperty("frame",sourceFrame);row.addProperty("renderTick",entity.level().getGameTime());
        row.addProperty("transformSource",entity.getTransformSourceUnitId());
        row.addProperty("transformTarget",entity.getTransformTargetUnitId());
        row.addProperty("transformVisual",entity.getTransformVisualUnitId());
        row.addProperty("movementState",entity.getMovementState());row.addProperty("finitePose",finite);
        row.addProperty("attachmentModelMatches",attachmentModelMatches);row.addProperty("displayedWeaponSlot",displayedSlot);
        var weapon=body.getCombatWeapon(displayedSlot);
        row.addProperty("displayedWeapon",weapon==null?-1:weapon.getSourceWeaponId());
        row.add("visibleMeshNodes",new com.google.gson.GsonBuilder().create().toJsonTree(nodes));
        if(!finite||!attachmentModelMatches||!model.equals(body.getModelLocation()))
            fail("actual transform draw pose/model/attachment mismatch: "+row);
        if(transforming) {
            var carrierDef=dev.capsulearena.data.UnitRegistry.getUnit(entity.getTransformVisualUnitId());
            var expectedAni=carrierDef==null?null:carrierDef.getRuntimeResource("animation."+action);
            // Commit-before plays the action on the target body; commit-after plays all of it,
            // its last frame included, on the source body and swaps when it completes.
            String expectedBody=entity.getTransformCommitTick()==0
                    ?entity.getTransformTargetUnitId():entity.getTransformSourceUnitId();
            row.addProperty("expectedBodyUnit",expectedBody);
            if(!body.getUnitId().equals(expectedBody)||expectedAni==null
                    ||!expectedAni.equals(animation)||!action.equals(sourceAction))
                fail("actual transform frame body/ANI/OBS identity mismatch: "+row);
            transformRenderFrames.computeIfAbsent(carrier,ignored->new java.util.HashSet<>()).add((int)Math.floor(sourceFrame));
        }
        pendingWorldFrame=row;
    }
    /** Framebuffer and draw metadata are sampled at the same completed world-render fence. */
    public static void afterWorldFrame(net.minecraft.client.Camera camera,
            org.joml.Matrix4f view,org.joml.Matrix4f projection) {
        if(!activeRenderTest())return;
        if(pendingWorldFrame==null) {
            if(transformDrawRequired){missingProductionFrames++;fail("transform world frame omitted production body draw: "+worldFrameIndex);}
            return;
        }
        var row=pendingWorldFrame;pendingWorldFrame=null;
        if(framebufferFrames>=MAX_FRAMEBUFFER_FRAMES){fail("bounded full-window framebuffer capture exceeded 2048 frames");return;}
        try(var pixels=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            var root=java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();
            if(framebufferDirectory==null) {
                framebufferDirectory=root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests/transform-window-")+java.util.UUID.randomUUID());
                java.nio.file.Files.createDirectories(framebufferDirectory);
            }
            var path=framebufferDirectory.resolve(String.format(java.util.Locale.ROOT,"frame-%04d.png",framebufferFrames++));
            pixels.writeToFile(path);
            var gson=new com.google.gson.GsonBuilder().create();
            row.add("viewMatrix",gson.toJsonTree(view.get(new float[16])));
            row.add("projectionMatrix",gson.toJsonTree(projection.get(new float[16])));
            row.add("cameraPosition",gson.toJsonTree(camera.getPosition()));
            row.add("attachedObsEffects",gson.toJsonTree(dev.capsulearena.client.MechVfx.obsEffectSnapshot(row.get("entity").getAsInt())));
            row.addProperty("framebuffer",root.relativize(path).toString().replace('\\','/'));
            row.addProperty("width",pixels.getWidth());row.addProperty("height",pixels.getHeight());
            var artifact=new com.google.gson.JsonObject();artifact.addProperty("kind","actual-client-transform-frame");
            artifact.addProperty("path",root.relativize(path).toString().replace('\\','/'));
            artifact.addProperty("sha256",java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(java.nio.file.Files.readAllBytes(path))));
            artifact.addProperty("worldFrame",worldFrameIndex);artifact.addProperty("carrier",row.get("carrier").getAsString());
            artifact.addProperty("ani",row.get("ani").getAsString());artifact.addProperty("frame",row.get("frame").getAsFloat());
            artifacts.add(artifact);renderedTransforms.add(row);
            if(row.get("carrier").getAsString().startsWith("recovery:"))recoveryRenderFrames--;
        }catch(Exception error){fail("same-world-frame transform framebuffer capture failed: "+error);}
    }

    private static Integer prepare(String unitId, Stage next) {
        // Scene ownership is part of the window. Do not replace the mech while
        // its four post-transform renderer/framebuffer fences are outstanding.
        // Stages advance on server state; let two world frames pass first so a transform the
        // previous stage started has been drawn and its fences counted.
        if(recoveryRenderFrames>0||worldFrameIndex<stageWorldFrame+2)return null;
        var request = new BareMetalTestControlPayload(unitId);
        fixtureGeneration = request.generation();
        PacketDistributor.sendToServer(request);
        advance(next);
        return null;
    }

    private static Integer waitForForm(String unitId, Runnable onReady) {
        UnitEntity entity = currentMachine();
        if (entity != null && unitId.equals(entity.getUnitId())) {
            onReady.run();
        }
        return null;
    }

    private static Integer waitForReadyForm(String unitId, Runnable onReady) {
        UnitEntity entity = currentMachine();
        if (entity != null && unitId.equals(entity.getUnitId())
                && entity.getSourceTransformLocalReadyTicks() >= 9
                && entity.getSyncedAttackFsmState() == dev.capsulearena.combat.AttackState.IDLE
                && entity.getTransformAnimationAction().isBlank()
                && Minecraft.getInstance().player.getInventory().selected == entity.getWeaponSlot()
                && entity.getMovementFSM().getCurrentState().canTransitionTo(
                        dev.capsulearena.movement.MovementState.TRANSFORM)) {
            // A replacement fixture may first accept the previous carried slot
            // and play its source selection clip. The local-ready latch alone
            // is not the separate neutral attack/movement admission condition.
            onReady.run();
        }
        return null;
    }

    private static Integer waitForInitialLocalReadyGate() {
        UnitEntity entity = currentMachine();
        if (entity == null || !"10082".equals(entity.getUnitId())
                || entity.getTestFixtureGeneration() != fixtureGeneration) return null;
        if (!initialEarlyRequestSent && entity.getSourceTransformLocalReadyTicks() < 9) {
            initialEarlyRejectionsBefore = ClientSetup.getRejectedLocalTransformInputs();
            pressOriginalTransformKey();
            initialEarlyRequestSent = true;
            return null;
        }
        if (entity.getSourceTransformLocalReadyTicks() < 9) {
            if (!"10082".equals(entity.getUnitId())
                    || !entity.getTransformAnimationAction().isBlank()) {
                fail("new local-player transform bypassed the source 26-update ready latch");
            }
            return null;
        }
        if (!initialEarlyRequestSent) {
            // Cold rendering can take longer than the server's ready window. Use another
            // normally spawned fixture once the first has warmed the production assets.
            if (!initialFixtureRetried) {
                initialFixtureRetried = true;
                CapsuleArena.LOGGER.info("[ArenaBareMetalTransformTest] initial ready window elapsed during fixture loading; preparing a fresh fixture");
                advance(Stage.PREPARE_BIDIRECTIONAL);
                return null;
            }
            fail("client did not observe the source local-ready latch before it opened");
        } else {
            initialReadyRejectionObserved = ClientSetup.getRejectedLocalTransformInputs() > initialEarlyRejectionsBefore;
            if (!initialReadyRejectionObserved) fail("the initial R request did not reach the local ready-latch rejection");
        }
        if (!"10082".equals(entity.getUnitId())
                || !entity.getTransformAnimationAction().isBlank()) {
            fail("new local-player transform bypassed the source 26-update ready latch");
        }
        KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[1].getKey());
        advance(Stage.WAIT_BANK_RIFLE_SELECTED);
        return null;
    }

    private static Integer waitForBankShot(int slot, int before, Stage afterTransform) {
        var entity = currentMachine();
        if (entity != null && before > 0
                && entity.getSyncedWeaponHudAmmoCurrent(slot) == before - 1
                && entity.getSyncedAttackFsmState() == dev.capsulearena.combat.AttackState.IDLE) {
            ArenaRuntimeTests.releasePrimaryAttack();
            pressOriginalTransformKey();
            advance(afterTransform);
        }
        return null;
    }

    private static Integer afterTicks(int ticks, Runnable action) {
        if (stageTicks >= ticks) {
            action.run();
        }
        return null;
    }

    private static Integer waitForIdleThen(Runnable action) {
        UnitEntity entity = currentMachine();
        if (entity != null && stageTicks % 40 == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalTransformTest] recovery sample unit={} movement={} action={} duration={} commit={}",
                    entity.getUnitId(), entity.getMovementState(),
                    entity.getTransformAnimationAction(), entity.getTransformDurationTicks(),
                    entity.getTransformCommitTick());
        }
        if (entity != null && entity.getMovementState() == UnitEntity.STATE_IDLE
                && entity.getTransformAnimationAction().isBlank()) {
            action.run();
        }
        return null;
    }

    private static void armInterruptHit(UnitEntity entity) {
        interruptHitPendingTicks = 0;interruptHitApplied = false;interruptHitFailure = "";
        if (!interruptHitListening) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(INTERRUPT_HIT);
            interruptHitListening = true;
        }
        interruptHitUnit = entity == null ? null : entity.getUUID();
    }

    private static void stopInterruptHit() {
        interruptHitUnit = null;
        if (interruptHitListening) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(INTERRUPT_HIT);
            interruptHitListening = false;
        }
    }

    private static Integer waitForInterruptHit(Runnable action) {
        if (!interruptHitFailure.isEmpty()) {
            fail(interruptHitFailure);
            stopInterruptHit();
            action.run();
        } else if (interruptHitApplied) {
            stopInterruptHit();
            action.run();
        }
        return null;
    }

    private static Integer waitForInterruptedRelease(Runnable action) {
        UnitEntity entity = currentMachine();
        if (entity == null || !"10082".equals(entity.getUnitId())
                || !entity.getTransformAnimationAction().isBlank()) {
            return null;
        }
        if (!(entity.getHealth() < interruptHealthBefore)) {
            fail("early transform release did not synchronize source hit damage: health="
                    + interruptHealthBefore + "->" + entity.getHealth() + " shield="
                    + interruptShieldBefore + "->" + entity.getSyncedSourceShieldCurrent()
                    + " reactions=" + entity.getHitReactionSequence());
        }
        verifyWeaponSet("10082", 42643, 43479, 4);
        action.run();
        return null;
    }

    /** Commit-after: the server commits the target and clears the envelope in the same update
     * (commitTransformTarget, then finishTransformVisual). The client keeps its presentation
     * envelope until the last frame is drawn, so read the server entity on its own thread. */
    /** The live bank decides the commit order: commit-before plays the action on the committed
     * form and releases at its end; commit-after releases with the commit. */
    private static void checkTransformRelease(String unitId) {
        UnitEntity entity = currentMachine();
        releaseFollowsAnimation = entity != null && entity.getTransformCommitTick() == 0
                && !entity.getTransformAnimationAction().isBlank();
        if (!releaseFollowsAnimation) checkServerReleasedWithCommit(unitId);
    }

    private static void checkServerReleasedWithCommit(String unitId) {
        UnitEntity entity = currentMachine();
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (entity == null || server == null) {
            fail("no integrated server entity for the committed form " + unitId);
            return;
        }
        int entityId = entity.getId();
        var dimension = entity.level().dimension();
        serverReleaseCheck = server.submit(() -> {
            var level = server.getLevel(dimension);
            return level != null && level.getEntity(entityId) instanceof UnitEntity committed
                    && unitId.equals(committed.getUnitId())
                    && committed.getTransformAnimationAction().isBlank()
                    && committed.getTransformVisualUnitId().isBlank()
                    && committed.getTransformDurationTicks() == 0
                    && committed.getTransformCommitTick() == 0;
        });
    }

    /** The client draws the transform until its last frame, so its state shows the release late.
     * Sample the server entity once per tick; at the first released sample, hand over its ready
     * latch ticks. */
    private static Integer waitForServerRelease(java.util.function.IntConsumer onRelease) {
        UnitEntity entity = currentMachine();
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (entity == null || server == null) return null;
        if (serverReadySample == null) {
            int entityId = entity.getId();
            var dimension = entity.level().dimension();
            serverReadySample = server.submit(() -> {
                var level = server.getLevel(dimension);
                if (!(level != null && level.getEntity(entityId) instanceof UnitEntity unit)) return new int[]{0, 0};
                return new int[]{unit.getTransformAnimationAction().isBlank() ? 1 : 0,
                        unit.getSourceTransformLocalReadyTicks()};
            });
            return null;
        }
        if (!serverReadySample.isDone()) return null;
        int[] sample = serverReadySample.join();
        serverReadySample = null;
        if (sample[0] == 1) onRelease.accept(sample[1]);
        return null;
    }

    /** The server check has answered and the client presentation has drawn its last frame. */
    private static Integer waitForCommitAfterRelease(Stage next) {
        if (releaseFollowsAnimation) return waitForIdleThen(() -> {
            releaseFollowsAnimation = false;
            verifyTransformReleased();
            advance(next);
        });
        UnitEntity entity = currentMachine();
        if (serverReleaseCheck == null || !serverReleaseCheck.isDone() || entity == null
                || !entity.getTransformAnimationAction().isBlank()) return null;
        if (!serverReleaseCheck.join())
            fail("delayed transform did not clear its envelope on same-update release");
        serverReleaseCheck = null;
        verifyTransformReleased();
        advance(next);
        return null;
    }

    private static void verifyTransformReleased() {
        UnitEntity entity = currentMachine();
        if (entity == null || !entity.getTransformAnimationAction().isBlank()
                || !entity.getTransformVisualUnitId().isBlank()
                || entity.getTransformDurationTicks() != 0
                || entity.getTransformCommitTick() != 0) {
            fail("delayed transform did not clear its envelope on same-update release");
        }
    }

    private static void verifyCurrentForm(String expectedUnitId, String message) {
        UnitEntity entity = currentMachine();
        if (entity == null || !expectedUnitId.equals(entity.getUnitId())) {
            fail(message);
        }
    }

    private static void pressOriginalTransformKey() {
        if (ClientSetup.TRANSFORM_KEY.getKey().getValue() != 82) {
            fail("registered transform key is not physical R(82)");
            return;
        }
        var entity = currentMachine();
        if (entity != null) CapsuleArena.LOGGER.info(
                "[Arena transform client request] unit={} ready={} selected={} carried={} attack={} move={} action={}",
                entity.getUnitId(), entity.getSourceTransformLocalReadyTicks(), entity.getWeaponSlot(),
                Minecraft.getInstance().player.getInventory().selected, entity.getSyncedAttackFsmState(),
                entity.getMovementFSM().getCurrentState(), entity.getTransformAnimationAction());
        KeyMapping.click(ClientSetup.TRANSFORM_KEY.getKey());
    }

    private static void verifyWeaponSet(String unitId, int expectedFirstWeapon,
                                        int expectedSpecialWeapon, int expectedSlots) {
        UnitEntity entity = currentMachine();
        UnitDefinition definition = entity != null ? entity.getUnitDefinition() : null;
        if (definition == null || !unitId.equals(definition.getUnitId())) {
            fail("client did not resolve synchronized form definition " + unitId);
            return;
        }
        if (definition.getCombatWeapons().size() != expectedSlots
                || definition.getCombatWeapon(0) == null
                || definition.getCombatWeapon(0).getSourceWeaponId() != expectedFirstWeapon
                || definition.getCombatWeapon(3) == null
                || definition.getCombatWeapon(3).getSourceWeaponId() != expectedSpecialWeapon) {
            fail("wrong synchronized weapon set for form " + unitId);
        }
    }

    private static void verifyTransformEnvelope(String action, int durationTicks,
                                                int commitTick, String visualUnitId) {
        UnitEntity entity = currentMachine();
        var source=entity==null?null:dev.capsulearena.data.UnitRegistry.getUnit(entity.getTransformSourceUnitId());
        var transform=source==null?null:source.getTransformation();
        var clock=entity==null?null:dev.capsulearena.combat.SourceTransformActionTimeline.get(
                entity.getTransformSourceUnitId(),entity.getTransformAnimationAction());
        int resolvedDuration=clock==null?-1:clock.durationTicks20(entity.getTransformSourceInitialRate());
        if (entity == null
                || !action.equals(entity.getTransformAnimationAction())
                || transform==null || clock==null
                || entity.getTransformDurationTicks() != resolvedDuration
                || entity.getTransformCommitTick() != commitTick
                || !visualUnitId.equals(entity.getTransformVisualUnitId())) {
            fail("wrong synchronized source transform envelope: action=" + action
                    + " nominal=" + durationTicks + " nativeClock="+resolvedDuration
                    +" actual="+(entity==null?-1:entity.getTransformDurationTicks())+ " commit=" + commitTick
                    + " visual=" + visualUnitId);
        }
    }

    private static void verifyRecoveredCarrier(String unitId, String modelId,
                                               String requiredObsAction) {
        UnitEntity entity = currentMachine();
        UnitDefinition definition = entity != null ? entity.getUnitDefinition() : null;
        if (definition == null || !unitId.equals(definition.getUnitId())
                || !modelId.equals(definition.getModelId())) {
            fail("recovered form did not resolve model " + modelId + ": " + unitId);
            return;
        }
        BakedArenaModel visualModel = ArenaModelManager.getModel(definition.getModelLocation());
        if (visualModel == null) {
            fail("recovered visual model " + modelId + " did not bake: " + unitId);
            return;
        }
        if(requiredObsAction.isBlank())return; // Explicit body-only check, not a fabricated transform action.
        UnitDefinition.Transformation transformation = definition.getTransformation();
        String animationCarrierModelId = transformation != null
                && !transformation.getAnimationCarrierModelId().isBlank()
                ? transformation.getAnimationCarrierModelId()
                : modelId;
        ResourceLocation animationCarrierLocation = ResourceLocation.fromNamespaceAndPath(
                ContentIdentity.namespace(),
                (ContentIdentity.root()+"/models/") + animationCarrierModelId + ".mod");
        BakedArenaModel animationCarrier = ArenaModelManager.getModel(animationCarrierLocation);
        if (animationCarrier == null
                || animationCarrier.getObsDataStore().getAnimation(requiredObsAction) == null) {
            fail("recovered animation carrier " + animationCarrierModelId
                    + " did not bake with " + requiredObsAction + " OBS: " + unitId);
        }
    }

    private static void verifyLiveTransformCarrier(String source,boolean bank){
        var profile=dev.capsulearena.combat.SourceTransformActionTimeline.get(source,bank);
        if(profile==null){fail("missing exact live-bank carrier "+source+"#"+(bank?1:0));return;}
        var location=ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/models/")+profile.model()+".mod");
        var carrier=ArenaModelManager.getModel(location);
        if(carrier==null||carrier.getObsDataStore().getAnimation(profile.action())==null)
            fail("missing exact live-bank OBS "+source+":"+profile.model()+":"+profile.action());
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        stageWorldFrame = worldFrameIndex;
        CapsuleArena.LOGGER.info("[ArenaBareMetalTransformTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalTransformTest] {}", message);
    }

    private static Integer finish() {
        if(failures==0&&recoveryRenderFrames>0)return null;
        ArenaRuntimeTests.releasePrimaryAttack();
        if (failures == 0 && !weaponBankRoundTripVerified)
            fail("actual fire/transform/weapon-bank HUD roundtrip was not observed");
        if(!receiptWritten) {
            for(String action:java.util.List.of("change_ma","change_ms"))
                if(transformRenderFrames.entrySet().stream().noneMatch(e->e.getKey().endsWith(":"+action)&&e.getValue().size()>=2))
                    fail("actual client did not render advancing native transform ANI/OBS frames for "+action);
        }
        if (failures == 0) {
            CapsuleArena.LOGGER.info("[ArenaBareMetalTransformTest] PASS representative R key paths from 276 static source joins + recovered 3193/3199, 3233/3273, unit 12027/3177, and 2962/2971 carriers; repeat-R rejection + direct release + early-hit target commit + local-ready reset/no-reset gates verified");
        }
        if(!receiptWritten){receiptWritten=true;try{
            var root=java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();
            var file=root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests/transform-control-")+java.util.UUID.randomUUID()+".json");java.nio.file.Files.createDirectories(file.getParent());
            var value=new com.google.gson.JsonObject();value.addProperty("schemaVersion",1);value.addProperty("scenario","runtime_input_transform");
            value.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));value.addProperty("passed",failures==0);
            value.addProperty("weaponBankRoundTripVerified",weaponBankRoundTripVerified);value.add("trace",trace);
            value.addProperty("initialFixtureRetried", initialFixtureRetried);
            value.addProperty("initialReadyRejectionObserved", initialReadyRejectionObserved);
            value.add("actualRenderedTransforms",renderedTransforms);
            value.addProperty("framebufferFrames",framebufferFrames);
            value.addProperty("transformWorldFrames",transformWorldFrames);
            value.addProperty("missingProductionFrames",missingProductionFrames);
            value.addProperty("framebufferGate","each-production-world-frame-through-transform-and-four-recovery-frames; same-frame body-ANI-OBS-weapons-attachment-owner; original-pixels-open");
            value.addProperty("scope","representative synthetic-KeyMapping R/C2S/S2C bank roundtrip; fixture interrupt hit; static 276 joins are not 276 executed edges; no pixel parity");
            java.nio.file.Files.writeString(file,new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(value)+"\n",java.nio.charset.StandardCharsets.UTF_8);
            var artifact=new com.google.gson.JsonObject();artifact.addProperty("path",root.relativize(file).toString().replace('\\','/'));
            artifact.addProperty("sha256",java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(file))));artifacts.add(artifact);
        }catch(Exception error){failures++;CapsuleArena.LOGGER.error("transform control receipt failed",error);}}
        return failures;
    }

    private enum Stage {
        PREPARE_BIDIRECTIONAL,
        WAIT_BIDIRECTIONAL_SOURCE,
        WAIT_BANK_RIFLE_SELECTED,
        WAIT_BANK_RIFLE_FIRED,
        WAIT_BANK_ALT_FIRED,
        WAIT_BANK_RETURN_HUD,
        WAIT_BANK_ALT_RETURN,
        WAIT_BIDIRECTIONAL_TARGET,
        WAIT_BIDIRECTIONAL_RECOVERY,
        WAIT_BIDIRECTIONAL_RETURN,
        WAIT_BIDIRECTIONAL_RETURN_RELEASE,
        PREPARE_INTERRUPT,
        WAIT_INTERRUPT_ENTRY,
        WAIT_INTERRUPT_SOURCE,
        WAIT_INTERRUPT_HIT,
        WAIT_INTERRUPT_RELEASE,
        PREPARE_NO_RESET,
        WAIT_NO_RESET_SOURCE,
        WAIT_NO_RESET_TARGET,
        WAIT_NO_RESET_RELEASE,
        WAIT_NO_RESET_RETURN,
        PREPARE_RESET_COOLDOWN,
        WAIT_RESET_COOLDOWN_SOURCE,
        WAIT_RESET_COOLDOWN_TARGET,
        WAIT_RESET_COOLDOWN_RELEASE,
        VERIFY_RESET_COOLDOWN_REJECTION,
        WAIT_RESET_COOLDOWN_READY,
        WAIT_RESET_COOLDOWN_RETURN,
        PREPARE_ONE_WAY,
        WAIT_ONE_WAY_SOURCE,
        WAIT_ONE_WAY_TARGET,
        WAIT_ONE_WAY_RECOVERY,
        VERIFY_ONE_WAY_REJECTION,
        PREPARE_RECOVERED_CARRIER,
        WAIT_RECOVERED_CARRIER_SOURCE,
        WAIT_RECOVERED_CARRIER_TARGET,
        WAIT_RECOVERED_CARRIER_RELEASE,
        PREPARE_UNIT_20019,
        WAIT_UNIT_20019_SOURCE,
        WAIT_UNIT_20019_TARGET,
        WAIT_UNIT_20019_RELEASE,
        PREPARE_UNIT_12027,
        WAIT_UNIT_12027_SOURCE,
        WAIT_UNIT_12027_TARGET,
        WAIT_UNIT_12027_RELEASE,
        PREPARE_UNIT_21006,
        WAIT_UNIT_21006_SOURCE,
        WAIT_UNIT_21006_TARGET,
        WAIT_UNIT_21006_RELEASE,
        COMPLETE
    }
}
