package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.combat.WeaponHitType;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.client.hud.ArenaWeaponCursorRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.data.SourceSwordLightProfile;
import dev.capsulearena.vfx.ArenaSwordLightRuntime;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

/** Physical key-3 unit 14004 source attack-budget/mission-completion trace. */
public final class ArenaBareMetalFunnelTest {
    public static final String SCENARIO = "runtime_input_funnel";
    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int previousVehicleId = -1;
    private static int failures;
    private static int targetId = -1;
    private static float targetHealthBefore;
    private static final java.util.Map<Integer, Integer> observedAttackCounts = new java.util.HashMap<>();
    private static final java.util.Set<Integer> completedActors = new java.util.HashSet<>();
    private static boolean impactVfxObserved;
    private static boolean actorSpObserved;
    private static int maximumConstructedTailLights;
    private static int maximumRenderableTailLights;
    private static long observedTailDraws;
    private static final java.util.Map<Integer, Long> lastTailDraws = new java.util.HashMap<>();
    private static SourceSwordLightProfile sourceTailProfile = SourceSwordLightProfile.NONE;
    private static boolean evidenceWritten;
    private static java.util.concurrent.CompletableFuture<Void> seedFence;
    private static final JsonArray trajectory = new JsonArray();
    private static final java.util.Map<Integer, List<Shot>> shots = new java.util.TreeMap<>();
    private static final java.util.Map<Integer, Vec3> previousPositions = new java.util.HashMap<>();
    private static final java.util.Map<Integer, Double> travel = new java.util.HashMap<>();
    private static final java.util.Map<Integer, Integer> previousShotSequence = new java.util.HashMap<>();
    private static int traceTick;
    private static int ammoBeforeRejectedRequest, requestSequenceBefore, aimStableTicks;
    private static int sourceRenderReadyTicks;
    private static boolean rejectedRequestVerified;
    private static SourceMouseProfile mouseProfile;
    private static int weaponFrameSlot;
    private static int renderedWeaponSlot = -1;
    private static List<String> renderedWeaponNodes = List.of();
    private static final JsonArray weaponFrames = new JsonArray();
    private static final JsonArray deployments = new JsonArray();
    private static final JsonArray selectionFrames = new JsonArray();
    private static boolean sawSwap, sawFunnelOut;
    private static final java.util.Set<Integer> deployedActors = new java.util.HashSet<>();
    private static final java.util.Set<Integer> tailConstructedActors = new java.util.HashSet<>();
    private static final java.util.Set<Integer> tailRenderedActors = new java.util.HashSet<>();
    private static int deployedCount, requestAmmo, rifleAmmoBefore;
    private static Vec3 movementStart;
    private static double independentMovement;
    private static boolean independentRifle, emptyFallback, reloadVerified;
    private static boolean reloadSelectionRequested;
    private static JsonObject reloadObservation = new JsonObject();
    private static final JsonArray selectionMovement = new JsonArray();
    private static boolean selectionMovementReleased;
    private static Vec3 selectionReleasePosition;
    private static final JsonArray selectionJump = new JsonArray();
    private static boolean selectionJumpReleased;
    private static int selectionJumpReleaseFrames;
    private static double selectionJumpReleaseY;
    private static dev.capsulearena.combat.SourceHardpointSnapshot requestSnapshot;
    private record Shot(int tick, Vec3 origin, Vec3 target) {}

    private ArenaBareMetalFunnelTest() {}

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;
        traceTick++;
        observeMission();
        if (stageTicks > 20 && stageTicks % 40 == 0) {
            var current = currentMachine();
            CapsuleArena.LOGGER.info("[ArenaBareMetalFunnelTest] wait probe stage={} expectedSlot={} hotbar={} selected={} state={} pilot={} owner={} position={} ammo={} cooldown={} attackHeld={} seq={} nodes={} actors={}",
                    stage, weaponFrameSlot, minecraft.player.getInventory().selected,
                    current == null ? -1 : current.getWeaponSlot(),
                    current == null ? null : current.getSyncedAttackFsmState(),
                    minecraft.player.position(), current == null ? -1 : current.getId(),
                    current == null ? null : current.position(),
                    current == null ? -1 : current.getSyncedWeaponHudAmmoCurrent(2),
                    current == null ? -1 : current.getSyncedWeaponHudCooldownCurrent(2),
                    current != null && current.isOriginalPrimaryAttackInputHeld(),
                    current == null ? -1 : current.getSourceFunnelRequestSequence(), renderedWeaponNodes,
                    current == null ? List.of() : actors(current).stream().map(a -> a.getId()).toList());
        }
        if (stageTicks > 320 && stage != Stage.LINK_CHECKS && stage != Stage.ACTIVE_MAIN_VARIANTS) {
            fail("stage timed out: " + stage);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                mouseProfile = SourceMouseProfile.load();
                ArenaMouseInputController.beginDeterministicTest(mouseProfile);
                UnitEntity previous = currentMachine();
                previousVehicleId = previous == null ? -1 : previous.getId();
                PacketDistributor.sendToServer(
                        new BareMetalCombatFixturePayload("14004", "funnel"));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> waitForSource();
            case WAIT_SLOT -> waitForSlot();
            case BUILD_SELECTION_MOMENTUM -> buildSelectionMomentum();
            case WAIT_SWAP, WAIT_SELECTION_READY -> waitForSelection();
            case WAIT_SELECTION_MOVE_RELEASE -> waitForSelectionMoveRelease();
            case WAIT_AIR_SWAP, BUILD_SELECTION_JUMP, WAIT_AIR_SELECTION,
                    WAIT_JUMP_RELEASE, WAIT_LANDING -> selectionJump();
            case REJECT_INPUT -> rejectInput();
            case WAIT_REJECT -> waitForReject();
            case ARM_INPUT -> armInput();
            case WAIT_DEPLOY -> waitForDeploy();
            case INDEPENDENT_CONTROLS -> independentControls();
            case WAIT_IMPACT_RETURN -> waitForImpactReturn();
            case WAIT_RECALL -> waitForRecall();
            case WAIT_RELOAD -> waitForReload();
            case LINK_CHECKS -> {
                Integer result = ArenaFunnelLinkClientChecks.tick();
                if (result != null) {
                    if (result != 0) fail("inactive/alternate funnel link render checks failed");
                    advance(result == 0 ? Stage.OBS_VISIBILITY : Stage.COMPLETE);
                }
                yield null;
            }
            case OBS_VISIBILITY -> {
                Integer result = ArenaObsVisibilityClientChecks.tick();
                if (result != null) {
                    if (result != 0) fail("chronological OBS visibility renderer checks failed");
                    advance(result == 0 ? Stage.ACTIVE_MAIN_VARIANTS : Stage.COMPLETE);
                }
                yield null;
            }
            case ACTIVE_MAIN_VARIANTS -> {
                Integer result = ArenaActiveActorClientChecks.tick();
                if (result != null) {
                    if (result != 0) fail("active-main actor input/render/audio checks failed");
                    advance(Stage.COMPLETE);
                }
                yield null;
            }
            case COMPLETE -> finish();
        };
    }

    private static Integer waitForSource() {
        UnitEntity owner = currentMachine();
        if (owner == null || owner.getId() == previousVehicleId
                || !owner.hasAppliedUnitDefinition() || !"14004".equals(owner.getUnitId())) return null;
        LivingEntity target = owner.level().getEntitiesOfClass(
                        LivingEntity.class, owner.getBoundingBox().inflate(128.0),
                        entity -> entity instanceof UnitEntity && entity != owner && entity.isAlive())
                .stream().findFirst().orElse(null);
        if (!(target instanceof UnitEntity targetMachine) || !targetMachine.hasAppliedUnitDefinition()) return null;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player.getInventory().selected != 0 || owner.getWeaponSlot() != 0
                || owner.getSyncedAttackFsmState() != AttackState.IDLE
                || renderedWeaponSlot != 0) return null;
        // Mount, camera, opacity and first mesh submission settle independently.
        // Require actual drawable observations; a persistently empty model still
        // fails the bounded WAIT_SOURCE stage rather than passing a node check.
        float opacity = dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedModelOpacity(owner.getId());
        if (!Float.isFinite(opacity) || opacity <= .01f || renderedWeaponNodes.isEmpty()) {
            sourceRenderReadyTicks = 0;
            if (stageTicks % 20 == 0)
                CapsuleArena.LOGGER.info("[Arena funnel] waiting first drawable model: rootOpacity={} distanceOpacity={} hurtOpacity={} nodes={}",
                        opacity,
                        dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedDistanceOpacityEc(owner.getId()),
                        dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedHurtOpacity368(owner.getId()),
                        renderedWeaponNodes);
            return null;
        }
        if (++sourceRenderReadyTicks < 3) return null;
        minecraft.player.setYRot(90.0f);
        minecraft.player.setXRot(0.0f);
        owner.setYRot(90.0f);
        owner.setXRot(0.0f);
        targetId = target.getId();
        targetHealthBefore = target.getHealth();
        KeyMapping key3 = minecraft.options.keyHotbarSlots[2];
        if (key3.getKey().getValue() != GLFW.GLFW_KEY_3) {
            fail("source funnel slot lost physical key 3");
            return finish();
        }
        // Three key changes share this fixture, camera and loaded world.
        // Observe actual production vertex submission, not just a pure mask.
        KeyMapping.click(minecraft.options.keyHotbarSlots[0].getKey());
        advance(Stage.WAIT_SLOT);
        return null;
    }

    private static Integer waitForSlot() {
        UnitEntity owner = currentMachine();
        if (owner == null || owner.getWeaponSlot() != weaponFrameSlot
                || Minecraft.getInstance().player.getInventory().selected != weaponFrameSlot
                || owner.getSyncedAttackFsmState() != AttackState.IDLE
                || renderedWeaponSlot != weaponFrameSlot) return null;
        boolean correct = renderedWeaponNodes.contains("BS_R03") == (weaponFrameSlot == 0)
                && renderedWeaponNodes.contains("R03-hand") == (weaponFrameSlot != 0)
                && renderedWeaponNodes.containsAll(List.of("d1", "d2", "d3"));
        for (int n = 1; n <= 6; n++)
            correct &= renderedWeaponNodes.contains("FUNNEL" + n) == (weaponFrameSlot == 2);
        if (!correct) {
            fail("actual renderer weapon-node submission disagrees with literal unit 14004 display group: slot="
                    + weaponFrameSlot + " nodes=" + renderedWeaponNodes
                    + " rootOpacity=" + dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedModelOpacity(owner.getId())
                    + " distanceOpacity=" + dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedDistanceOpacityEc(owner.getId())
                    + " hurtOpacity=" + dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedHurtOpacity368(owner.getId()));
            return finish();
        }
        captureWeaponFrame(owner);
        if (failures != 0) return finish();
        if (++weaponFrameSlot < 3) {
            KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[weaponFrameSlot].getKey());
            renderedWeaponSlot = -1;
            stageTicks = 0;
        } else {
            KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[0].getKey());
            advance(Stage.WAIT_SWAP);
        }
        return null;
    }

    private static Integer waitForSelection() {
        var owner = currentMachine();
        if (owner == null) return null;
        if (owner.getSyncedWeaponHudAmmoCurrent(2) != 6 || !actors(owner).isEmpty()) {
            fail("weapon selection spent ammo or created an actor before any attack input");
            return finish();
        }
        observeSelectionMovement(owner);
        if (failures != 0) return finish();
        if (owner.getSyncedAttackFsmState() != AttackState.IDLE) return null;
        if (stage == Stage.WAIT_SWAP && sawSwap && owner.getWeaponSlot() == 0) {
            sawFunnelOut = false;
            Minecraft.getInstance().options.keyUp.setDown(true);
            advance(Stage.BUILD_SELECTION_MOMENTUM);
        } else if (stage == Stage.WAIT_SELECTION_READY && sawFunnelOut && owner.getWeaponSlot() == 2) {
            selectionReleasePosition = owner.position();
            advance(Stage.WAIT_SELECTION_MOVE_RELEASE);
        }
        return null;
    }

    private static Integer buildSelectionMomentum() {
        var owner = currentMachine();
        if (owner == null || stageTicks < 6 || owner.getMovementFSM().velocityMagnitude() <= .05)
            return null;
        KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[2].getKey());
        advance(Stage.WAIT_SELECTION_READY);
        return null;
    }

    private static Integer waitForSelectionMoveRelease() {
        var owner = currentMachine();
        if (owner == null || owner.isSourceSelectionMoveStopped()
                || owner.getMovementFSM().getCurrentState().getStateId() != 2
                || owner.getMovementFSM().velocityMagnitude() <= .05
                || owner.position().distanceTo(selectionReleasePosition) <= .1) return null;
        selectionMovementReleased = true;
        Minecraft.getInstance().options.keyUp.setDown(false);
        KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[0].getKey());
        advance(Stage.WAIT_AIR_SWAP);
        return null;
    }

    /** Second selection reuses the same owner/world; real held Space, not a forced velocity. */
    private static Integer selectionJump() {
        var owner = currentMachine();
        if (owner == null) return null;
        var minecraft = Minecraft.getInstance();
        if (stage == Stage.WAIT_AIR_SWAP) {
            if (owner.getWeaponSlot() == 0 && owner.getSyncedAttackFsmState() == AttackState.IDLE
                    && owner.onGround() && owner.getMovementFSM().velocityMagnitude() < .01) {
                minecraft.options.keyJump.setDown(true);
                advance(Stage.BUILD_SELECTION_JUMP);
            }
        } else if (stage == Stage.BUILD_SELECTION_JUMP) {
            if (stageTicks >= 6 && !owner.onGround() && owner.getClientSourceVerticalStep() > 2) {
                KeyMapping.click(minecraft.options.keyHotbarSlots[2].getKey());
                advance(Stage.WAIT_AIR_SELECTION);
            }
        } else if (stage == Stage.WAIT_AIR_SELECTION) {
            if (owner.getSyncedAttackFsmState() == AttackState.FUNNEL_DEPLOY) {
                JsonObject row = new JsonObject();
                row.addProperty("tick", traceTick);
                row.addProperty("spaceHeld", minecraft.options.keyJump.isDown());
                row.addProperty("stopped", owner.isClientJumpStateHeld());
                row.addProperty("sourceFrames", owner.getClientSourceJumpFrames());
                row.addProperty("sourceVerticalStep", owner.getClientSourceVerticalStep());
                row.addProperty("grounded", owner.onGround());
                row.addProperty("gravityScale", owner.getSourceGravityScale());
                row.addProperty("deltaY", owner.getDeltaMovement().y);
                row.addProperty("y", owner.getY());
                selectionJump.add(row);
            } else if (selectionJump.size() >= 3 && owner.getWeaponSlot() == 2
                    && owner.getSyncedAttackFsmState() == AttackState.IDLE) {
                selectionJumpReleaseFrames = owner.getClientSourceJumpFrames();
                selectionJumpReleaseY = owner.getY();
                advance(Stage.WAIT_JUMP_RELEASE);
            }
        } else if (stage == Stage.WAIT_JUMP_RELEASE) {
            if (!owner.isClientJumpStateHeld()
                    && owner.getClientSourceJumpFrames() > selectionJumpReleaseFrames
                    && owner.getY() > selectionJumpReleaseY + .02) {
                selectionJumpReleased = true;
                minecraft.options.keyJump.setDown(false);
                advance(Stage.WAIT_LANDING);
            }
        } else if (owner.onGround() && stageTicks > 3) {
            advance(Stage.REJECT_INPUT);
        }
        return null;
    }

    private static void observeSelectionMovement(UnitEntity owner) {
        if (stage != Stage.WAIT_SELECTION_READY
                || owner.getSyncedAttackFsmState() != AttackState.FUNNEL_DEPLOY) return;
        JsonObject row = new JsonObject();
        row.addProperty("tick", traceTick);
        row.addProperty("forwardHeld", Minecraft.getInstance().options.keyUp.isDown());
        row.addProperty("stopRequested", owner.isSourceSelectionMoveStopped());
        row.addProperty("moveState", owner.getMovementFSM().getCurrentState().getStateId());
        row.addProperty("speed", owner.getMovementFSM().velocityMagnitude());
        row.add("position", vector(owner.position()));
        selectionMovement.add(row);
        // One entity-data/tick boundary may precede local MOVE dispatch.
        if (selectionMovement.size() >= 2 && (!owner.isSourceSelectionMoveStopped()
                || !owner.getMovementFSM().isSourceActionStopped()))
            fail("shooting-out did not retain horizontal STOP while physical forward was held");
    }

    public static boolean observesWeaponDraw(UnitEntity owner) {
        return Boolean.getBoolean("capsulearena.tests.enabled")
                && SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))
                && "14004".equals(owner.getUnitId()) && owner == currentMachine();
    }

    public static void observeWeaponDraw(UnitEntity owner, int slot, List<String> nodes) {
        if (!observesWeaponDraw(owner)) return;
        renderedWeaponSlot = slot;
        renderedWeaponNodes = List.copyOf(nodes);
        if (stage == Stage.WAIT_SWAP || stage == Stage.WAIT_SELECTION_READY) {
            var state = owner.getSyncedAttackFsmState();
            boolean swap = state == AttackState.WEAPON_CHANGE;
            if (!swap && state != AttackState.FUNNEL_DEPLOY) return;
            var animation = dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedAnimation(owner.getId());
            float rate = dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedAnimationRate(owner.getId());
            String expected = swap ? "13916" : "8756";
            float frame = dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedAnimationFrame(owner.getId());
            if (animation == null || !animation.getPath().equals((ContentIdentity.root()+"/animations/") + expected + ".ani")
                    || (swap ? rate != 3.0f : !literalFunnelOutRate(owner, frame, rate))) {
                fail("actual renderer weapon-selection carrier or playback rate is wrong: state=" + state
                        + " expected=" + expected + " animation=" + animation + " rate=" + rate
                        + " slot=" + dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedAnimationSlot(owner.getId())
                        + " sourceRate=" + owner.getSourceCombatAnimationPlaybackRate()
                        + " frame=" + frame
                        + " playbackSequence=" + owner.getCombatPlaybackSequence()
                        + " actionDraw=" + dev.capsulearena.client.renderer.UnitMeshRenderer.lastActionDraw(owner)
                        + " move=" + owner.getMovementFSM().getCurrentState()
                        + " forward=" + Minecraft.getInstance().options.keyUp.isDown()
                        + " traceTick=" + traceTick);
                return;
            }
            if (owner.getWeaponSlot() != 2) fail("source selected slot changed at the wrong selection phase");
            if (swap) sawSwap = true; else sawFunnelOut = true;
            JsonObject row = new JsonObject();
            row.addProperty("tick", traceTick);
            row.addProperty("state", state.name());
            row.addProperty("selected", owner.getWeaponSlot());
            row.addProperty("animation", animation.toString());
            row.addProperty("rate", rate);
            row.addProperty("frame", frame);
            selectionFrames.add(row);
        }
    }

    /** funnel_out starts at rate 1; its OBS action then writes absolute rates from their frames on
     * (unit 14004's atk03_stay writes PLAYRATE 4.0 at frame 0, consumed from the next advance). */
    private static boolean literalFunnelOutRate(UnitEntity owner, float frame, float rate) {
        if (rate == 1.0f) return true;
        var weapon = owner.getAttackFSM().getWeaponSlot(2);
        var plan = weapon == null ? null : weapon.getSourceActionTiming("funnel_out", 1.0f);
        if (plan == null) return false;
        for (var write : plan.rates())
            if (write.frame() <= frame + 1e-3f && Math.abs(rate - write.value()) <= 1e-6f) return true;
        return false;
    }

    private static void captureWeaponFrame(UnitEntity owner) {
        var minecraft = Minecraft.getInstance();
        JsonObject frame = new JsonObject();
        frame.addProperty("slot", weaponFrameSlot);
        frame.addProperty("tick", traceTick);
        frame.add("submittedMeshNodes", new GsonBuilder().create().toJsonTree(renderedWeaponNodes));
        JsonArray effects = new JsonArray();
        var manager = dev.capsulearena.vfx.ArenaEffectManager.getInstance();
        for (var entity : minecraft.level.getEntitiesOfClass(UnitEntity.class,
                owner.getBoundingBox().inflate(128))) {
            for (int effectId : manager.getEffectsForEntity(entity.getId())) {
                var effect = manager.getEffect(effectId);
                if (effect == null) continue;
                JsonObject row = new JsonObject();
                row.addProperty("entity", entity.getId());
                row.addProperty("unit", entity.getUnitId());
                row.addProperty("effect", effect.def.sourcePath);
                row.addProperty("node", effect.getBoneName());
                row.addProperty("renderEnabled", effect.isRenderEnabled());
                effects.add(row);
            }
        }
        frame.add("sceneOwnedEffects", effects);
        // Last completed world frame; renderer observation crosses the key/slot fence.
        // This is review material, not an original-client pixel-parity assertion.
        try (var image = net.minecraft.client.Screenshot.takeScreenshot(minecraft.getMainRenderTarget())) {
            var directory = minecraft.gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests"));
            Files.createDirectories(directory);
            var path = directory.resolve("unit14004-weapon-key-" + (weaponFrameSlot + 1)
                    + "-" + java.util.UUID.randomUUID() + ".png");
            image.writeToFile(path);
            frame.addProperty("framebuffer", path.toAbsolutePath().toString());
            frame.addProperty("sha256", java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            weaponFrames.add(frame);
            CapsuleArena.LOGGER.info("[ArenaBareMetalFunnelTest] source weapon visibility key={} submittedNodes={} framebuffer={}",
                    weaponFrameSlot + 1, renderedWeaponNodes, path);
        } catch (Exception error) {
            fail("weapon visibility framebuffer: " + error.getMessage());
        }
    }

    private static Integer rejectInput() {
        UnitEntity owner = currentMachine();
        var cursor = ArenaWeaponCursorRenderer.lastDraw();
        if (owner == null || cursor == null || cursor.type() != 8
                || ArenaWeaponCursorRenderer.lastAcquired() || stageTicks < 3) return null;
        // 0x6B8DE0 returns before AttackBranch for range type 4 while the jump is in its Start
        // or landing state, so a press there sends no request at all. Press after landing ends.
        int jump = owner.getSourceJumpActionState();
        if (jump == dev.capsulearena.movement.SourceJumpActionRuntime.START
                || jump == dev.capsulearena.movement.SourceJumpActionRuntime.LANDING) return null;
        ammoBeforeRejectedRequest = owner.getSyncedWeaponHudAmmoCurrent(2);
        requestSequenceBefore = owner.getSourceFunnelRequestSequence();
        ArenaRuntimeTests.pressPrimaryAttack();
        advance(Stage.WAIT_REJECT);
        return null;
    }

    private static Integer waitForReject() {
        UnitEntity owner = currentMachine();
        if (owner == null || owner.getSourceFunnelRequestSequence() == requestSequenceBefore) return null;
        ArenaRuntimeTests.releasePrimaryAttack();
        if (owner.wasSourceFunnelRequestAccepted()
                || owner.getSyncedWeaponHudAmmoCurrent(2) != ammoBeforeRejectedRequest
                || owner.getSyncedAttackFsmState() != AttackState.IDLE || !actors(owner).isEmpty()) {
            fail("invalid funnel target committed ammo/state/actors");
            return finish();
        }
        if (!ArenaBareMetalCursorFeedbackCapture.captured("funnel-request-warning")) return null;
        rejectedRequestVerified = true;
        CapsuleArena.LOGGER.info("[ArenaBareMetalFunnelTest] no-target request rejected without ammo/state commit; native warning rendered");
        advance(Stage.ARM_INPUT);
        return null;
    }

    private static Integer armInput() {
        Minecraft minecraft = Minecraft.getInstance();
        if (seedFence == null) {
            var pilot = minecraft.player.getUUID();
            int ownerId = currentMachine().getId();
            seedFence = new java.util.concurrent.CompletableFuture<>();
            minecraft.getSingleplayerServer().execute(() -> {
                try {
                    var player = minecraft.getSingleplayerServer().getPlayerList().getPlayer(pilot);
                    if (player == null || !(player.getVehicle() instanceof UnitEntity owner)
                            || owner.getId() != ownerId || !owner.setSourceAttackRandomSeedForTest(1)) {
                        throw new IllegalStateException("funnel seed fixture changed");
                    }
                    seedFence.complete(null);
                } catch (Throwable error) {
                    seedFence.completeExceptionally(error);
                }
            });
            return null;
        }
        if (!seedFence.isDone()) return null;
        if (seedFence.isCompletedExceptionally()) {
            fail("funnel deterministic seed fence failed");
            return finish();
        }
        if (!(minecraft.level.getEntity(targetId) instanceof LivingEntity target)) return null;
        UnitEntity owner = currentMachine();
        // Reuse the actual camera/MouseHandler input path. A wide-angle auto
        // target fallback would hide an invalid native RequestCreateFunnel.
        var camera = minecraft.gameRenderer.getMainCamera();
        Vec3 delta = target.getBoundingBox().getCenter().subtract(camera.getPosition());
        double yaw = Math.toDegrees(Math.atan2(-delta.x, delta.z));
        double pitch = -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z)));
        double denominator = owner.getSourceCameraInputScale()
                * (mouseProfile.mouseSettingRaw208() * 30.0 + 150.0);
        int dx = (int) Math.round(Math.toRadians(Mth.wrapDegrees(yaw - camera.getYRot())) * denominator * .75);
        int dy = (int) Math.round(Math.toRadians(pitch - camera.getXRot()) * denominator * .75);
        ((SourceMouseTestAccess) (Object) minecraft.mouseHandler)
                .capsulearena$injectMouseMotion(dx, mouseProfile.invertMouseY() ? -dy : dy, 1.0f / 60.0f);
        aimStableTicks = ArenaWeaponCursorRenderer.lastAcquired() ? aimStableTicks + 1 : 0;
        if (aimStableTicks < 3) return null; // camera snapshot must cross the server tick fence
        if (owner.getWeaponSlot() != 2 || owner.getSyncedAttackFsmState() != AttackState.IDLE
                || owner.getSyncedWeaponHudCooldownCurrent(2) > 0) return null;
        requestAmmo = owner.getSyncedWeaponHudAmmoCurrent(2);
        requestSnapshot = dev.capsulearena.client.MechVfx.getWeaponSnapshot(owner, 2);
        if (requestSnapshot == null) return null;
        requestSequenceBefore = owner.getSourceFunnelRequestSequence();
        ArenaRuntimeTests.pressPrimaryAttack(2);
        advance(Stage.WAIT_DEPLOY);
        return null;
    }

    private static Integer waitForDeploy() {
        UnitEntity owner = currentMachine();
        if (owner == null) return null;
        if (owner.getSourceFunnelRequestSequence() == requestSequenceBefore) return null;
        ArenaRuntimeTests.releasePrimaryAttack();
        if (!owner.wasSourceFunnelRequestAccepted()) {
            fail("valid individual funnel request rejected");
            return finish();
        }
        var fresh = actors(owner).stream().filter(a -> !deployedActors.contains(a.getId())).toList();
        if (fresh.isEmpty() || stageTicks < 3) return null;
        if (fresh.size() != 1 || fresh.getFirst().getSourceFunnelId() != deployedCount
                || owner.getSyncedWeaponHudAmmoCurrent(2) != requestAmmo - 1
                || owner.getSyncedAttackFsmState() != AttackState.IDLE) {
            fail("single request must create one sequential actor, consume one round and leave owner neutral");
            return finish();
        }
        int remaining = requestAmmo - 1;
        if (remaining == 0 && (owner.getWeaponSlot()
                != dev.capsulearena.combat.SourceFunnelDeployment.defaultSlot("14004")
                || Minecraft.getInstance().player.getInventory().selected != owner.getWeaponSlot())) return null;
        if (remaining > 0) {
            if (renderedWeaponSlot != 2) return null;
            for (int n = 1; n <= 6; n++)
                if (renderedWeaponNodes.contains("FUNNEL" + n) != (n <= remaining)) return null;
        }
        var actor = fresh.getFirst();
        deployedActors.add(actor.getId());
        JsonObject row = new JsonObject();
        row.addProperty("tick", traceTick);
        row.addProperty("actor", actor.getId());
        row.addProperty("index", actor.getSourceFunnelId());
        row.addProperty("ammoBefore", requestAmmo);
        row.addProperty("ammoAfter", remaining);
        row.addProperty("sourceNode", dev.capsulearena.combat.SourceFunnelDeployment.node("14004", 2, requestAmmo));
        row.addProperty("ownerState", owner.getSyncedAttackFsmState().name());
        row.add("requestSnapshot", new GsonBuilder().create().toJsonTree(requestSnapshot));
        row.add("submittedMeshNodes", new GsonBuilder().create().toJsonTree(renderedWeaponNodes));
        deployments.add(row);
        deployedCount++;
        CapsuleArena.LOGGER.info("[ArenaBareMetalFunnelTest] individual deployment index={} ammo={}->{} ownerState={} active={}",
                actor.getSourceFunnelId(), requestAmmo, remaining, owner.getSyncedAttackFsmState(), actors(owner).size());
        aimStableTicks = 0;
        if (deployedCount == 1) {
            movementStart = owner.position();
            rifleAmmoBefore = owner.getSyncedWeaponHudAmmoCurrent(1);
            KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[1].getKey());
            Minecraft.getInstance().options.keyUp.setDown(true);
            advance(Stage.INDEPENDENT_CONTROLS);
        } else if (deployedCount == 6) {
            emptyFallback = owner.getWeaponSlot()
                    == dev.capsulearena.combat.SourceFunnelDeployment.defaultSlot("14004");
            if (!emptyFallback) { fail("empty funnel magazine did not select source default weapon"); return finish(); }
            advance(Stage.WAIT_IMPACT_RETURN);
        } else advance(Stage.ARM_INPUT);
        return null;
    }

    private static Integer independentControls() {
        var minecraft = Minecraft.getInstance();
        UnitEntity owner = currentMachine();
        if (owner == null) return null;
        independentMovement = Math.max(independentMovement, owner.position().distanceTo(movementStart));
        if (stageTicks >= 8) minecraft.options.keyUp.setDown(false);
        if (owner.getWeaponSlot() == 1 && stageTicks == 5) ArenaRuntimeTests.pressPrimaryAttack(2);
        independentRifle |= owner.getSyncedWeaponHudAmmoCurrent(1) == rifleAmmoBefore - 1
                && !actors(owner).isEmpty();
        if (stageTicks >= 12 && independentMovement > 1 && independentRifle
                && owner.getSyncedAttackFsmState() == AttackState.IDLE) {
            ArenaRuntimeTests.releasePrimaryAttack();
            KeyMapping.click(minecraft.options.keyHotbarSlots[2].getKey());
            advance(Stage.ARM_INPUT);
        }
        return null;
    }

    private static void observeMission() {
        var minecraft = Minecraft.getInstance();
        UnitEntity owner = currentMachine();
        if (owner == null || targetId < 0) return;
        var active = actors(owner);
        observeTrajectory(active);
        observeTailTelemetry(active);
        for (var actor : active) {
            observedAttackCounts.merge(actor.getId(), actor.getSourceFunnelAttackCount(), Math::max);
            if (actor.hasVisitedSourceFunnelState(dev.capsulearena.combat.SourceFunnelState.MISSION_COMPLETE))
                completedActors.add(actor.getId());
            sourceTailProfile = actor.getSourceFunnelSwordLightProfile();
            if (actor.getDeliveryKind() != WeaponDeliveryKind.FUNNEL || !sourceTailProfile.enabled())
                fail("funnel identity or source tail profile lost");
        }
        var target = minecraft.level.getEntity(targetId);
        if (target == null) return;
        if (!actorSpObserved && target instanceof UnitEntity victim
                && victim.getLastHitWeaponId() == 42072
                && victim.getSourceSpReceivedDamageRaw() > 0 && victim.getSourceSp() > 0
                && owner.getSourceSpReportedDamageRaw() > 0
                && owner.getSourceSpReportedGainRaw() == owner.getSourceSpReportedDamageRaw() * 1100 / 1000
                && owner.getSourceSp() > 0) {
            actorSpObserved = true;
            CapsuleArena.LOGGER.info("[Arena actor SP client] family=funnel casterReport={} casterGain={} casterSp={} victimActual={} victimGain={} victimSp={}",
                    owner.getSourceSpReportedDamageRaw(), owner.getSourceSpReportedGainRaw(), owner.getSourceSp(),
                    victim.getSourceSpReceivedDamageRaw(), victim.getSourceSpReceivedGainRaw(), victim.getSourceSp());
        }
        for (var impact : minecraft.level.getEntitiesOfClass(ArenaProjectileEntity.class,
                target.getBoundingBox().inflate(8), value -> value.isImpactOnly()
                        && value.getOwner() == owner && value.getSourceWeaponId() == 42072
                        && value.getImpactTargetId() == targetId)) {
            var effect = dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(impact.getClientImpactEffectId());
            impactVfxObserved |= effect != null && effect.def.sourcePath.endsWith("0248.zfx");
        }
    }

    private static Integer waitForImpactReturn() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity owner = currentMachine();
        LivingEntity target = minecraft.level.getEntity(targetId) instanceof LivingEntity living
                ? living : null;
        if (owner == null || target == null) return null;
        if (target.getHealth() < targetHealthBefore
                && target instanceof UnitEntity targetMachine
                && targetMachine.getLastHitWeaponId() == 42072
                && targetMachine.getLastHitType() == WeaponHitType.BEAM_ENERGY
                && targetMachine.getLastHurtTypeRaw() == 0
                && targetMachine.getLastStunBaseRaw() == 0
                && targetMachine.getLastStunFinalRaw() == 0
                && targetMachine.getLastImpactEffectPath().equals("Fxrs\\0248.zfx")
                && completedActors.size() == 6 && observedAttackCounts.size() == 6
                && observedAttackCounts.values().stream().allMatch(count -> count == 3)
                && impactVfxObserved) {
            CapsuleArena.LOGGER.info("[ArenaBareMetalFunnelTest] all six source actors completed exactly three attacks and MissionComplete");
            advance(Stage.WAIT_RECALL);
        }
        if (stageTicks % 40 == 0) {
            CapsuleArena.LOGGER.info("[ArenaBareMetalFunnelTest] mission probe health={}/{} attacks={} completed={} impact={} hitWeapon={} stun={}/{}",
                    target.getHealth(), targetHealthBefore, observedAttackCounts, completedActors.size(), impactVfxObserved,
                    ((UnitEntity) target).getLastHitWeaponId(), ((UnitEntity) target).getLastStunBaseRaw(), ((UnitEntity) target).getLastStunFinalRaw());
        }
        return null;
    }

    private static Integer waitForRecall() {
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getActiveFunnelCount() == 0
                && owner.getSyncedAttackFsmState() == AttackState.IDLE
                && actors(owner).isEmpty()) {
            advance(Stage.WAIT_RELOAD);
        }
        return null;
    }

    private static Integer waitForReload() {
        UnitEntity owner = currentMachine();
        if (owner == null || owner.getSyncedWeaponHudAmmoCurrent(2) == 0) return null;
        int ammo = owner.getSyncedWeaponHudAmmoCurrent(2);
        int capacity = owner.getSyncedWeaponHudAmmoMax(2);
        if (capacity != 6 || ammo != capacity) {
            fail("source byte7B=1 funnel must restore all six, not a single round: "
                    + ammo + "/" + capacity);
            return finish();
        }
        // Empty funnels are not selectable (6B8A50). A click before whole-
        // magazine completion is correctly rejected, not queued for later.
        if (!reloadSelectionRequested) {
            reloadSelectionRequested = true;
            KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[2].getKey());
            return null;
        }
        if (owner.getWeaponSlot() != 2 || renderedWeaponSlot != 2
                || owner.getSyncedAttackFsmState() != AttackState.IDLE) return null;
        for (int n = 1; n <= 6; n++)
            if (!renderedWeaponNodes.contains("FUNNEL" + n)) return null;
        reloadObservation.addProperty("sourceWeaponId", 42072);
        reloadObservation.addProperty("modeRaw",
                dev.capsulearena.combat.SourceWeaponReload.definition(42072).modeRaw());
        reloadObservation.addProperty("ammo", ammo);
        reloadObservation.addProperty("capacity", capacity);
        reloadObservation.addProperty("selectedSlot", owner.getWeaponSlot());
        reloadObservation.addProperty("tick", traceTick);
        JsonArray nodes = new JsonArray();
        for (String node : renderedWeaponNodes) nodes.add(node);
        reloadObservation.add("submittedMeshNodes", nodes);
        reloadVerified = true;
        CapsuleArena.LOGGER.info("[Arena funnel reload] whole-magazine ammo={}/{} six renderer nodes restored",
                ammo, capacity);
        advance(Stage.LINK_CHECKS);
        return null;
    }

    private static List<ArenaProjectileEntity> actors(UnitEntity owner) {
        return owner.level().getEntitiesOfClass(
                ArenaProjectileEntity.class, owner.getBoundingBox().inflate(128.0),
                actor -> !actor.isImpactOnly() && actor.getOwner() == owner && actor.getSourceWeaponId() == 42072);
    }

    private static void observeTailTelemetry(List<ArenaProjectileEntity> actors) {
        int constructed = 0;
        int renderable = 0;
        for (ArenaProjectileEntity actor : actors) {
            int actorId = actor.getId();
            if (ArenaSwordLightRuntime.constructedTrailCount(actorId) == 2
                    && ArenaSwordLightRuntime.hasConstructedTrail(actorId, 0, "tale_01")
                    && ArenaSwordLightRuntime.hasConstructedTrail(actorId, 1, "tale_02"))
                tailConstructedActors.add(actorId);
            if (ArenaSwordLightRuntime.renderableTrailCount(actorId) == 2
                    && ArenaSwordLightRuntime.renderedDrawCount(actorId) > 0)
                tailRenderedActors.add(actorId);
            constructed += ArenaSwordLightRuntime.constructedTrailCount(actorId);
            renderable += ArenaSwordLightRuntime.renderableTrailCount(actorId);
            long draws = ArenaSwordLightRuntime.renderedDrawCount(actorId);
            long previous = lastTailDraws.getOrDefault(actorId, 0L);
            if (draws > previous) observedTailDraws += draws - previous;
            lastTailDraws.put(actorId, draws);
        }
        maximumConstructedTailLights = Math.max(maximumConstructedTailLights, constructed);
        maximumRenderableTailLights = Math.max(maximumRenderableTailLights, renderable);
    }

    private static void observeTrajectory(List<ArenaProjectileEntity> actors) {
        for (ArenaProjectileEntity actor : actors) {
            int id = actor.getId();
            Vec3 position = actor.position();
            Vec3 previous = previousPositions.put(id, position);
            if (previous != null) travel.merge(id, position.distanceTo(previous), Double::sum);
            int sequence = actor.getSourceTraceSequence();
            int lastSequence = previousShotSequence.getOrDefault(id, 0);
            if (sequence > lastSequence) {
                if (sequence != lastSequence + 1) fail("missed a synchronized funnel shot");
                shots.computeIfAbsent(id, ignored -> new java.util.ArrayList<>())
                        .add(new Shot(traceTick, actor.getSourceTraceStart(), actor.getSourceTraceEnd()));
                previousShotSequence.put(id, sequence);
            }
            JsonObject row = new JsonObject();
            row.addProperty("tick", traceTick);
            row.addProperty("actor", id);
            row.addProperty("state", actor.getSourceFunnelRuntimeState().name());
            row.addProperty("attackCount", actor.getSourceFunnelAttackCount());
            row.addProperty("shotSequence", sequence);
            row.addProperty("shootingElapsed", actor.getSyncedFunnelShootingElapsedSourceUpdates());
            row.addProperty("entityTick", actor.tickCount);
            row.addProperty("modelDrawTick", dev.capsulearena.client.renderer.ArenaProjectileRenderer.sourceActorModelDrawTick(id));
            row.addProperty("drawnAction", dev.capsulearena.client.renderer.ArenaProjectileRenderer.sourceActorDrawnAction(id));
            row.addProperty("drawnSourceFrame", dev.capsulearena.client.renderer.ArenaProjectileRenderer.sourceActorDrawnFrame(id));
            row.add("position", vector(position));
            trajectory.add(row);
        }
    }

    private static JsonArray vector(Vec3 value) {
        JsonArray result = new JsonArray();
        result.add(value.x); result.add(value.y); result.add(value.z);
        return result;
    }

    private static void validateFlight() {
        if (shots.size() != 6) {
            fail("funnel shot origin trace must cover all six actors");
            return;
        }
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        for (var entry : shots.entrySet()) {
            List<Shot> actorShots = entry.getValue();
            if (actorShots.size() != 3) {
                fail("funnel shot origin trace must contain exactly three shots per actor");
                continue;
            }
            if (travel.getOrDefault(entry.getKey(), 0.0) < 5.0) fail("funnel actor did not fly");
            long heldDraws = java.util.stream.StreamSupport.stream(trajectory.spliterator(), false)
                    .map(value -> value.getAsJsonObject())
                    .filter(row -> row.get("actor").getAsInt() == entry.getKey()
                            && row.get("state").getAsString().equals("SHOOTING")
                            && row.get("shootingElapsed").getAsInt() >= 43
                            && row.get("shootingElapsed").getAsInt() <= 58
                            && row.get("modelDrawTick").getAsInt() >= row.get("entityTick").getAsInt() - 1
                            && row.get("drawnAction").getAsString().equals("funnel_atk")
                            && row.get("drawnSourceFrame").getAsFloat() == 20.0f).count();
            if (heldDraws < 6) fail("funnel actual renderer did not retain terminal frame while timer waited: "
                    + entry.getKey() + " samples=" + heldDraws);
            for (int index = 0; index < actorShots.size(); index++) {
                Shot shot = actorShots.get(index);
                double x = shot.origin.x - shot.target.x;
                minX = Math.min(minX, x); maxX = Math.max(maxX, x);
                if (index == 0) continue;
                Shot before = actorShots.get(index - 1);
                // Independent source derivation: Shooting entry writes 60,
                // Moving's tail makes 61; Shooting tests before decrement and
                // returns on step62. Its tail leaves Moving's shared counter -1,
                // so strict >60 re-entry takes63 steps: 125 source updates.
                // MC samples floor/ceil(125/3) =41/42, with +/-1 observation tick.
                int elapsed = shot.tick - before.tick;
                if (elapsed < 40 || elapsed > 43) fail("funnel full-flight shot interval: " + elapsed);
                if (shot.origin.distanceTo(before.origin) < .25)
                    fail("funnel repeated fire from the same position");
            }
        }
        // Seed=1 fixture must put shots on both sides of the target. Old
        // straight-segment code cannot pass simply by completing 18 attacks.
        if (minX >= -.5 || maxX <= .5) fail("funnel attack angles never surround target: " + minX + "/" + maxX);
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalFunnelTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalFunnelTest] {}", message);
    }

    private static Integer finish() {
        ArenaRuntimeTests.releasePrimaryAttack();
        Minecraft.getInstance().options.keyUp.setDown(false);
        Minecraft.getInstance().options.keyJump.setDown(false);
        ArenaMouseInputController.endDeterministicTest();
        if (failures == 0 && !actorSpObserved) fail("missing synchronized A2A caster/victim SP after live funnel hit");
        if (failures == 0 && (!rejectedRequestVerified || ArenaBareMetalCursorFeedbackCapture.failures() != 0))
            fail("missing valid no-target rejection and cursor framebuffer");
        if (failures == 0 && weaponFrames.size() != 3)
            fail("missing actual key1/key2/key3 weapon node submissions and framebuffers");
        if (failures == 0 && (!sawSwap || !sawFunnelOut))
            fail("missing real renderer swap01 and shooting-out selection windows");
        if (failures == 0 && (selectionMovement.size() < 3 || !selectionMovementReleased))
            fail("missing held-forward shooting-out STOP and subsequent movement release");
        if (failures == 0 && (selectionJump.size() < 3 || !selectionJumpReleased))
            fail("missing held-Space airborne STOP and resumed curve");
        if (failures == 0) validateFlight();
        if (failures == 0 && (deployments.size() != 6 || independentMovement <= 1
                || !independentRifle || !emptyFallback || !reloadVerified))
            fail("individual deployment/independent controls/empty fallback/reload coverage incomplete");
        if (failures == 0 && (tailConstructedActors.size() != 6
                || tailRenderedActors.size() != 6 || observedTailDraws <= 0)) {
            fail("source funnel tale CSwordLight renderer coverage incomplete: constructed="
                    + maximumConstructedTailLights + " renderable="
                    + maximumRenderableTailLights + " draws=" + observedTailDraws);
        }
        writeEvidence();
        if (failures == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalFunnelTest] PASS key 3 source funnel deploy/three-attacks/mission-complete/cleanup and target VFX tailConstructed={} tailRenderable={} tailDraws={}",
                    tailConstructedActors.size() * 2, tailRenderedActors.size() * 2,
                    observedTailDraws);
        }
        return failures;
    }

    private static void writeEvidence() {
        if (evidenceWritten) return;
        evidenceWritten = true;
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("scenario", SCENARIO);
        root.addProperty("capturedAtUtc", Instant.now().toString());
        root.addProperty("passed", failures == 0);
        root.addProperty("rejectedRequestVerified", rejectedRequestVerified);
        root.addProperty("rejectedRequestAmmo", ammoBeforeRejectedRequest);
        root.addProperty("maximumConstructedTailLights", maximumConstructedTailLights);
        root.addProperty("maximumRenderableTailLights", maximumRenderableTailLights);
        root.addProperty("totalConstructedTailLights", tailConstructedActors.size() * 2);
        root.addProperty("totalRenderedTailLights", tailRenderedActors.size() * 2);
        root.addProperty("independentMovementBlocks", independentMovement);
        root.addProperty("independentRifle", independentRifle);
        root.addProperty("emptyFallback", emptyFallback);
        root.addProperty("reloadVerified", reloadVerified);
        root.add("reloadObservation", reloadObservation);
        root.add("deployments", deployments);
        root.add("selectionAnimationFrames", selectionFrames);
        root.add("selectionMovement", selectionMovement);
        root.addProperty("selectionMovementReleased", selectionMovementReleased);
        root.add("selectionJump", selectionJump);
        root.addProperty("selectionJumpReleased", selectionJumpReleased);
        root.add("funnelLinkFrames", ArenaFunnelLinkClientChecks.frames());
        root.add("obsVisibilityFrames", ArenaObsVisibilityClientChecks.frames());
        root.add("activeMainActorFrames", ArenaActiveActorClientChecks.observations());
        root.add("stolenActorFrame", ArenaActiveActorClientChecks.stolenObservation());
        root.add("stolenStatActorFrame", ArenaActiveActorClientChecks.stolenStatObservation());
        root.addProperty("renderedTailDraws", observedTailDraws);
        root.addProperty("sourceRandomSeed", 1);
        root.addProperty("shootingTailTimerVersion", 1);
        root.add("weaponVisibilityFrames", weaponFrames);
        root.addProperty("motionObservation", "client entity ticks and synchronized authoritative shot segments");
        root.add("trajectory", trajectory);
        JsonArray shotRows = new JsonArray();
        for (var entry : shots.entrySet()) {
            for (Shot shot : entry.getValue()) {
                JsonObject row = new JsonObject();
                row.addProperty("actor", entry.getKey());
                row.addProperty("tick", shot.tick);
                row.add("origin", vector(shot.origin));
                row.add("target", vector(shot.target));
                shotRows.add(row);
            }
        }
        root.add("shots", shotRows);
        JsonObject profile = new JsonObject();
        profile.addProperty("widthRaw", sourceTailProfile.widthRaw());
        profile.addProperty("interpolationDistanceRaw",
                sourceTailProfile.interpolationDistanceRaw());
        profile.addProperty("centerColorArgb", sourceTailProfile.centerColorArgb());
        profile.addProperty("edgeColorArgb", sourceTailProfile.edgeColorArgb());
        profile.addProperty("texturePath", sourceTailProfile.texturePath());
        profile.addProperty("alphaDecayPerRender", sourceTailProfile.alphaDecayPerRender());
        profile.addProperty("blendModeRaw", sourceTailProfile.blendModeRaw());
        root.add("owningUnitProfile", profile);
        try {
            Path projectRoot = Path.of(System.getProperty(
                    ArenaScenarioTests.PROJECT_ROOT_PROP, "."));
            // Preserve every failed or successful raw capture before the next
            // run updates the canonical, independently audited summary.
            String archive = "build/run-client-smoke/archive/funnel-evidence-"
                    + java.util.UUID.randomUUID() + ".json";
            root.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            root.addProperty("rawEvidencePath", archive);
            String encoded = new GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n";
            Files.createDirectories(projectRoot.resolve(archive).getParent());
            Files.writeString(projectRoot.resolve(archive), encoded);
            // Raw producer output is not an independently audited summary.
            // Never overwrite <research>map acceptance fields from a runtime test.
            String summary = ArenaBareMetalBatchSession.requestedScenarios()
                    .contains("runtime_input_remote_melee")
                    ? (ContentIdentity.researchPrefix()+"status/funnel-sword-light-latest-raw.json")
                    : (ContentIdentity.researchPrefix()+"status/funnel-phase-latest-raw.json");
            Files.writeString(projectRoot.resolve(summary), encoded);
        } catch (Exception error) {
            fail("persist funnel sword-light evidence: " + error.getMessage());
        }
    }

    private enum Stage {
        PREPARE, WAIT_SOURCE, WAIT_SLOT, WAIT_SWAP, BUILD_SELECTION_MOMENTUM,
        WAIT_SELECTION_READY, WAIT_SELECTION_MOVE_RELEASE, REJECT_INPUT, WAIT_REJECT, ARM_INPUT,
        WAIT_AIR_SWAP, BUILD_SELECTION_JUMP, WAIT_AIR_SELECTION, WAIT_JUMP_RELEASE, WAIT_LANDING,
        WAIT_DEPLOY, INDEPENDENT_CONTROLS, WAIT_IMPACT_RETURN, WAIT_RECALL, WAIT_RELOAD, LINK_CHECKS, OBS_VISIBILITY, ACTIVE_MAIN_VARIANTS, COMPLETE
    }

    public static void resetForBatch() {
        actorSpObserved = false;
        ArenaFunnelLinkClientChecks.reset();
        ArenaObsVisibilityClientChecks.reset();
        ArenaActiveActorClientChecks.reset();
        stage = Stage.PREPARE;
        stageTicks = traceTick = failures = aimStableTicks = 0;
        sourceRenderReadyTicks = 0;
        previousVehicleId = targetId = -1;
        rejectedRequestVerified = impactVfxObserved = evidenceWritten = false;
        maximumConstructedTailLights = maximumRenderableTailLights = 0;
        observedTailDraws = 0;
        deployedCount = 0;
        requestSnapshot = null;
        sawSwap = sawFunnelOut = false;
        while (!selectionFrames.isEmpty()) selectionFrames.remove(selectionFrames.size() - 1);
        independentMovement = 0;
        independentRifle = emptyFallback = reloadVerified = false;
        reloadSelectionRequested = false;
        reloadObservation = new JsonObject();
        selectionMovementReleased = false;
        selectionReleasePosition = null;
        selectionJumpReleased = false;
        selectionJumpReleaseFrames = 0;
        selectionJumpReleaseY = 0;
        while (!selectionJump.isEmpty()) selectionJump.remove(selectionJump.size() - 1);
        while (!selectionMovement.isEmpty()) selectionMovement.remove(selectionMovement.size() - 1);
        deployedActors.clear(); tailConstructedActors.clear(); tailRenderedActors.clear();
        while (!deployments.isEmpty()) deployments.remove(deployments.size() - 1);
        seedFence = null;
        weaponFrameSlot = 0;
        renderedWeaponSlot = -1;
        renderedWeaponNodes = List.of();
        while (!weaponFrames.isEmpty()) weaponFrames.remove(weaponFrames.size() - 1);
        sourceTailProfile = SourceSwordLightProfile.NONE;
        observedAttackCounts.clear(); completedActors.clear(); lastTailDraws.clear();
        shots.clear(); previousPositions.clear(); travel.clear(); previousShotSequence.clear();
        while (!trajectory.isEmpty()) trajectory.remove(trajectory.size() - 1);
    }
}
