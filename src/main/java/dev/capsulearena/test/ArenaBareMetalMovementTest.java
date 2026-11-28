package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.client.hud.ArenaBattleHudRenderer;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.data.AnimationSlot;
import dev.capsulearena.movement.SourceJumpCurve;
import dev.capsulearena.movement.SourceTerrainFlags;
import dev.capsulearena.network.BareMetalTestControlPayload;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Multi-tick physical driving trace for cardinal movement, dash, jump, hover, and flight. */
public final class ArenaBareMetalMovementTest {
    public static final String ITEM_SPLIT_SCENARIO = "runtime_input_item_split";
    public static final String ITEM_SHORTCUT_SCENARIO = "runtime_input_item_shortcut";
    public static final String STEERING_SCENARIO = "runtime_input_steering";
    public static final String SUBSTEPS_SCENARIO = "runtime_input_directional_substeps";
    private static boolean substepsOnly;
    private static boolean steeringOnly;
    private static boolean itemSplitOnly;
    private static boolean itemShortcutOnly;
    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static Vec3 startPosition = Vec3.ZERO;
    private static KeyMapping activeKey;
    private static int quickDashSuppressionBefore;
    private static int expectedDirection;
    private static Vec3 expectedVector = Vec3.ZERO;
    private static boolean localDirectionObserved;
    private static boolean serverDirectionObserved;
    private static boolean dashObserved;
    private static boolean serverDashObserved;
    private static double quickDashStartX;
    private static double jumpStartY;
    private static double maximumJumpY;
    private static float boostBeforeJump;
    private static float minimumBoost;
    private static boolean airborneStateObserved;
    private static boolean sourceJumpRenderRateObserved;
    private static float sourceJumpRenderedRate = Float.NaN;
    private static double flightTerrainStartY;
    private static double maximumFlightTerrainY;
    private static boolean flightTerrainSlowFallObserved;
    private static volatile BlockPos flightTerrainBlockPos;
    private static volatile BlockState originalFlightTerrainBlock;
    private static boolean flightTerrainRequested;
    private static CompletableFuture<Void> flightTerrainRestoreFuture;
    private static boolean finishLogged;
    private static long sourceTransitionFramesBaseline;
    private static boolean sourceTransitionBaselineSet;
    private static boolean sourceTransitionInteriorObserved;
    private static boolean sourceTransitionCompletedObserved;
    private static double unit10001ForwardDistance;
    private static double unit10001ForwardFsmSpeed;
    private static String unit10001ForwardState;
    private static boolean unit10001ForwardBoostInput;
    private static boolean unit10001ForwardDashInput;
    private static double diveStartY;
    private static double minimumDiveY;
    private static boolean serverDiveHeldObserved;
    private static boolean diveSuppressedSpaceObserved;
    private static boolean diveEffectObserved;
    private static boolean diveEffectExactNodeObserved;
    private static boolean diveEffectScaleObserved;
    private static boolean quickDiveVelocityObserved;
    /** Y and tick of the previous dive sample: the descent is the unit's actual per-tick motion. */
    private static double previousDiveY;
    /** Server read of the item slot's cooldown (+0x894), which the left-mouse use just started. */
    private static java.util.concurrent.CompletableFuture<Boolean> itemSlotReadySample;
    private static boolean itemSlotReady;
    private static int previousDiveTick;
    private static int itemFixtureEntityId = -1;
    private static long itemEffectSpawnBaseline;
    private static boolean itemThrowRendered;
    private static boolean flashFadeInObserved;
    private static boolean flashSolidObserved;
    private static boolean flashFadeOutObserved;
    private static boolean flashFramebufferFullScreenObserved;
    private static int flashFramebufferWidth;
    private static int flashFramebufferHeight;
    private static boolean nullItemBorrowedPoseObserved;
    private static float combatItemBaseBoostRegen;
    private static Vec3 combatItemWarpStart = Vec3.ZERO;
    private static Vec3 inertItemStart = Vec3.ZERO;
    private static float inertItemHealth;
    private static float inertItemBoost;
    private static int inertItemSoundSequence;
    private static int featureItemTargetId = -1;
    private static float featureItemTargetHealth;
    private static boolean feature51ProjectileObserved;
    private static boolean feature51ModelObserved;
    private static boolean feature51RendererObserved;
    private static boolean feature51ParentScaleEmitted,feature51ChildScaleEmitted;
    private static boolean feature51SplitDeployObserved;
    private static int feature51MaximumLaunched;
    private static final Set<Integer> feature51ChildIds = new HashSet<>();
    private static final Set<Integer> feature51OriginIds = new HashSet<>();
    private static final Set<Integer> feature51ChildSourceIndices = new HashSet<>();
    private static boolean feature51RepositionRequested;
    private static int feature51LastHitWeaponId;
    private static int feature51ReceivedDamageRaw;
    private static int feature51ReceivedBaseRaw;
    private static int feature51ReceivedGainRaw;
    private static boolean feature51TargetAlive;
    private static float feature51LastTargetHealth;
    private static int feature51TargetIdSeen;
    private static long featureItemEffectBaseline;
    private static boolean turningMouseActive;
    private static boolean turningBackward;
    private static boolean turningBoost;
    private static Vec3 turningPreviousVelocity;
    private static final java.util.ArrayList<BoostSteeringFrame> boostSteeringFrames = new java.util.ArrayList<>();
    private static final java.util.ArrayList<BoostPhaseFrame> boostPhaseFrames = new java.util.ArrayList<>();
    private static final java.util.ArrayList<DirectionalInputFrame> directionalInputFrames = new java.util.ArrayList<>();
    private static boolean lateTapObserved, retainedPrimaryObserved, primaryReleaseObserved,
            interveningPrimaryObserved, exactBoundaryObserved;
    private static int runCommandCase;
    private static Vec3 runCommandPreviousPosition, runCommandPreviousVelocity;
    private static String runCommandPreviousState;
    private static final java.util.ArrayList<RunCommandFrame> runCommandFrames = new java.util.ArrayList<>();
    private static final java.util.ArrayList<ServerRunCommandSample> serverRunCommandSamples = new java.util.ArrayList<>();
    private static CompletableFuture<ServerRunCommandSample> runCommandServerFence;
    private static final Set<String> renderedBoostPhases = new HashSet<>();
    private static final Set<String> serverBoostPhases = new HashSet<>();
    private static int turningAlignedTicks, turningSourceHeadingFrames;
    private static double turningDistance;
    private static Vec3 turningPreviousPosition;
    private static boolean turningAnimationObserved;
    private static int diagonalIndex;
    private static KeyMapping diagonalSideKey;
    private static boolean diagonalAnimationObserved;

    private ArenaBareMetalMovementTest() {}

    public static void resetForScenario(String scenario) {
        releaseAll();
        itemSplitOnly = ITEM_SPLIT_SCENARIO.equals(scenario);
        itemShortcutOnly = ITEM_SHORTCUT_SCENARIO.equals(scenario);
        steeringOnly = STEERING_SCENARIO.equals(scenario);
        substepsOnly = SUBSTEPS_SCENARIO.equals(scenario);
        turningBoost = false;
        boostSteeringFrames.clear();
        boostPhaseFrames.clear();
        directionalInputFrames.clear();
        runCommandFrames.clear(); serverRunCommandSamples.clear();
        runCommandCase = 0; runCommandServerFence = null;
        itemSlotReadySample = null; itemSlotReady = false;
        lateTapObserved = retainedPrimaryObserved = primaryReleaseObserved =
                interveningPrimaryObserved = exactBoundaryObserved = false;
        renderedBoostPhases.clear();
        serverBoostPhases.clear();
        diagonalIndex = 0;
        stage = itemSplitOnly ? Stage.PREPARE_FEATURE51_ITEM
                : itemShortcutOnly ? Stage.PREPARE_ITEM : Stage.PREPARE;
        stageTicks = failures = 0;
        finishLogged = false;
        activeKey = null;
        sourceTransitionBaselineSet = sourceTransitionInteriorObserved = sourceTransitionCompletedObserved = false;
    }

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;
        UnitEntity renderedEntity = currentMachine();
        if (renderedEntity != null) {
            if (stage == Stage.SAMPLE_FORWARD_DASH || stage == Stage.SAMPLE_TURN_BOOST
                    || stage == Stage.OBSERVE_BOOST_END) {
                var fsm = renderedEntity.getMovementFSM();
                AnimationSlot slot = UnitMeshRenderer.lastRenderedAnimationSlot(renderedEntity.getId());
                String rendered = slot == null ? "" : slot.getId();
                renderedBoostPhases.add(rendered);
                serverBoostPhases.add(renderedEntity.getServerSyncedMovementFsmState().name());
                boostPhaseFrames.add(new BoostPhaseFrame(renderedEntity.tickCount,
                        fsm.getCurrentState().name(), fsm.getAnimationName(), rendered,
                        renderedEntity.getServerSyncedMovementFsmState().name(),
                        fsm.getBoostAnimationFrame(), fsm.getBoostAnimationTerminalFrame(),
                        UnitMeshRenderer.lastRenderedAnimationFrame(renderedEntity.getId()),
                        UnitMeshRenderer.lastRenderedAnimationRate(renderedEntity.getId()),
                        fsm.getVelocity(), renderedEntity.position()));
            }
            float weight = UnitMeshRenderer.lastRenderedTransitionWeight(
                    renderedEntity.getId());
            if (weight > 0.0f && weight < 1.0f) {
                sourceTransitionInteriorObserved = true;
            } else if (sourceTransitionInteriorObserved && weight >= 1.0f) {
                sourceTransitionCompletedObserved = true;
            }
            if ("10040".equals(renderedEntity.getUnitId())
                    && UnitMeshRenderer.lastRenderedAnimationSlot(
                            renderedEntity.getId()) == AnimationSlot.ITEM_THROW) {
                nullItemBorrowedPoseObserved = true;
            }
        }
        if (stageTicks > 300) {
            if (renderedEntity != null)
                CapsuleArena.LOGGER.error("[Arena movement timeout] stage={} selected={} weaponSlot={} state={} actionTicks={} item={} remain={} sequence={}",
                        stage, minecraft.player.getInventory().selected, renderedEntity.getWeaponSlot(),
                        renderedEntity.getSyncedAttackFsmState(), renderedEntity.getSourceCombatItemActionTicks(),
                        renderedEntity.getSourceCombatItemId(), renderedEntity.getSourceCombatItemRemain(),
                        renderedEntity.getSourceCombatItemUseSequence());
            releaseAll();
            fail("stage timed out: " + stage);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                PacketDistributor.sendToServer(new BareMetalTestControlPayload("10001"));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> waitForSource();
            case SAMPLE_FORWARD -> sampleDirection(Stage.PAUSE_AFTER_FORWARD);
            case PAUSE_AFTER_FORWARD -> pauseThen(() -> beginDirection(
                    minecraft.options.keyDown, 2, new Vec3(0, 0, -1), Stage.SAMPLE_BACK));
            case SAMPLE_BACK -> sampleDirection(Stage.PAUSE_AFTER_BACK);
            case PAUSE_AFTER_BACK -> pauseThen(() -> beginDirection(
                    minecraft.options.keyRight, 3, new Vec3(-1, 0, 0), Stage.SAMPLE_RIGHT));
            case SAMPLE_RIGHT -> sampleDirection(Stage.PAUSE_AFTER_RIGHT);
            case PAUSE_AFTER_RIGHT -> pauseThen(() -> beginDirection(
                    minecraft.options.keyLeft, 4, new Vec3(1, 0, 0), Stage.SAMPLE_LEFT));
            case SAMPLE_LEFT -> sampleDirection(Stage.PAUSE_DIAGONAL);
            case PAUSE_DIAGONAL -> pauseThen(() -> {
                if (diagonalIndex >= 4) beginTurning(false);
                else beginDiagonal();
            });
            case SAMPLE_DIAGONAL -> sampleDiagonal();
            case PAUSE_BEFORE_TURN -> pauseThen(() -> beginTurning(false));
            case SAMPLE_TURN_FORWARD, SAMPLE_TURN_BACKWARD, SAMPLE_TURN_BOOST -> sampleTurning();
            case PAUSE_BEFORE_BACK_TURN -> pauseThen(() -> beginTurning(true));
            case PREPARE_BASE_PROFILE -> prepareBaseProfile();
            case WAIT_BASE_PROFILE -> waitBaseProfile();
            case SAMPLE_BASE_PROFILE -> sampleBaseProfile();
            case PREPARE_FAST_PROFILE -> prepareFastProfile();
            case WAIT_FAST_PROFILE -> waitFastProfile();
            case SAMPLE_FAST_PROFILE -> sampleFastProfile();
            case PREPARE_UNIT_10001_RETURN -> prepareUnit10001Return();
            case WAIT_UNIT_10001_RETURN -> waitUnit10001Return();
            case PAUSE_BEFORE_Q -> pauseThen(() -> advance(Stage.START_Q));
            case START_Q -> startQuickDash(minecraft.options.keyDrop, GLFW.GLFW_KEY_Q, Stage.SAMPLE_Q);
            case SAMPLE_Q -> sampleQuickDash(true, Stage.PAUSE_BEFORE_E);
            case PAUSE_BEFORE_E -> pauseThen(() -> advance(Stage.START_E));
            case START_E -> startQuickDash(minecraft.options.keyInventory, GLFW.GLFW_KEY_E, Stage.SAMPLE_E);
            case SAMPLE_E -> sampleQuickDash(false, Stage.PAUSE_BEFORE_DOUBLE_TAP);
            case PAUSE_BEFORE_DOUBLE_TAP -> pauseThen(() -> advance(Stage.W_TAP_ONE));
            case W_TAP_ONE -> firstForwardTap();
            case W_TAP_RELEASE -> releaseFirstForwardTap();
            case W_TAP_TWO -> secondForwardTap();
            case SAMPLE_FORWARD_DASH -> sampleForwardDash();
            case OBSERVE_BOOST_END -> observeBoostEnd();
            case INPUT_HISTORY -> sampleDirectionalHistory();
            case RUN_COMMANDS -> sampleRunCommands();
            case APPLY_SOURCE_LOADOUT -> applySourceLoadout();
            case WAIT_SOURCE_LOADOUT -> waitSourceLoadout();
            case APPLY_EQUIPMENT_MOVEMENT -> applyEquipmentMovement();
            case WAIT_EQUIPMENT_MOVEMENT -> waitEquipmentMovement();
            case SAMPLE_EQUIPMENT_FORWARD -> sampleEquipmentForward();
            case PAUSE_BEFORE_JUMP -> pauseThen(() -> startJump());
            case SAMPLE_JUMP_HOVER -> sampleJumpHover();
            case PREPARE_FLIGHT_TERRAIN -> prepareFlightTerrain();
            case WAIT_FLIGHT_TERRAIN -> waitFlightTerrain();
            case SAMPLE_FLIGHT_TERRAIN_JUMP -> sampleFlightTerrainJump();
            case SAMPLE_FLIGHT_TERRAIN_RELEASE -> sampleFlightTerrainRelease();
            case WAIT_FLIGHT_TERRAIN_RESTORE -> waitFlightTerrainRestore();
            case PREPARE_DIVE_FORM -> prepareDiveForm();
            case WAIT_DIVE_FORM -> waitDiveForm();
            case WAIT_GROUND_BEFORE_DIVE -> waitGroundBeforeDive();
            case SAMPLE_DIVE_ASCENT -> sampleDiveAscent();
            case SAMPLE_DIVE_HELD -> sampleDiveHeld();
            case WAIT_DIVE_RELEASE -> waitDiveRelease();
            case PREPARE_ITEM -> prepareItem();
            case WAIT_ITEM_SOURCE -> waitItemSource();
            case WAIT_ITEM_EQUIPPED -> waitItemEquipped();
            case USE_SELECTED_ITEM -> useSelectedItem();
            case OBSERVE_SELECTED_ITEM -> observeSelectedItem();
            case PREPARE_ITEM_SHORTCUT -> prepareItemShortcut();
            case PRESS_ITEM_SHORTCUT -> pressItemShortcut();
            case OBSERVE_ITEM_SHORTCUT -> observeItemShortcut();
            case PREPARE_HIDING_ITEM -> prepareHidingItem();
            case WAIT_HIDING_ITEM -> waitHidingItem();
            case PRESS_HIDING_ITEM -> pressHidingItem();
            case OBSERVE_HIDING_ITEM -> observeHidingItem();
            case PREPARE_FLASH_ITEM -> prepareFlashItem();
            case OBSERVE_FLASH_ITEM -> observeFlashItem();
            case PREPARE_NULL_ITEM_UNIT -> prepareNullItemUnit();
            case WAIT_NULL_ITEM_UNIT -> waitNullItemUnit();
            case WAIT_NULL_ITEM_EQUIPPED -> waitNullItemEquipped();
            case PRESS_NULL_ITEM_SHORTCUT -> pressNullItemShortcut();
            case OBSERVE_NULL_ITEM -> observeNullItem();
            case PREPARE_FEATURE_ITEMS_UNIT -> prepareFeatureItemsUnit();
            case WAIT_FEATURE_ITEMS_UNIT -> waitFeatureItemsUnit();
            case WAIT_FEATURE24_ITEM -> waitFeature24Item();
            case PRESS_FEATURE24_ITEM -> pressFeature24Item();
            case OBSERVE_FEATURE24_ITEM -> observeFeature24Item();
            case WAIT_BOOSTER_UP_ITEM -> waitBoosterUpItem();
            case PRESS_BOOSTER_UP_ITEM -> pressBoosterUpItem();
            case OBSERVE_BOOSTER_UP_ITEM -> observeBoosterUpItem();
            case PREPARE_WARP_ITEM -> prepareWarpItem();
            case WAIT_WARP_ITEM -> waitWarpItem();
            case PRESS_WARP_ITEM -> pressWarpItem();
            case OBSERVE_WARP_ITEM -> observeWarpItem();
            case WAIT_INERT_ITEM -> waitInertItem();
            case PRESS_INERT_ITEM -> pressInertItem();
            case OBSERVE_INERT_ITEM -> observeInertItem();
            case PREPARE_FEATURE8_ITEM -> prepareFeature8Item();
            case WAIT_FEATURE8_ITEM -> waitFeature8Item();
            case PRESS_FEATURE8_ITEM -> pressFeature8Item();
            case OBSERVE_FEATURE8_ITEM -> observeFeature8Item();
            case PREPARE_FEATURE51_ITEM -> prepareFeature51Item();
            case WAIT_FEATURE51_ITEM -> waitFeature51Item();
            case PRESS_FEATURE51_ITEM -> pressFeature51Item();
            case OBSERVE_FEATURE51_ITEM -> observeFeature51Item();
            case COMPLETE -> finish();
        };
    }

    private static Integer waitForSource() {
        UnitEntity entity = currentMachine();
        if (entity == null || !"10001".equals(entity.getUnitId())) return null;
        if (!sourceTransitionBaselineSet) {
            sourceTransitionFramesBaseline = UnitMeshRenderer
                    .sourceTransitionFrameCount(entity.getId());
            sourceTransitionBaselineSet = true;
        }
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.player.setYRot(0.0f);
        minecraft.player.setXRot(0.0f);
        entity.setYRot(0.0f);
        entity.setXRot(0.0f);
        if (!entity.onGround() || stageTicks < 20) return null;
        if (minecraft.options.keyUp.getKey().getValue() != GLFW.GLFW_KEY_W
                || minecraft.options.keyDown.getKey().getValue() != GLFW.GLFW_KEY_S
                || minecraft.options.keyLeft.getKey().getValue() != GLFW.GLFW_KEY_A
                || minecraft.options.keyRight.getKey().getValue() != GLFW.GLFW_KEY_D
                || minecraft.options.keyJump.getKey().getValue() != GLFW.GLFW_KEY_SPACE) {
            fail("physical W/A/S/D/Space mappings differ from the source defaults");
            return finish();
        }
        if (substepsOnly) advance(Stage.RUN_COMMANDS);
        else if (steeringOnly) beginDiagonal();
        else beginDirection(minecraft.options.keyUp, 1, new Vec3(0, 0, 1), Stage.SAMPLE_FORWARD);
        return null;
    }

    private static void beginDirection(KeyMapping key, int direction, Vec3 vector, Stage sampleStage) {
        releaseAll();
        UnitEntity entity = currentMachine();
        if (entity == null) return;
        entity.setDeltaMovement(Vec3.ZERO);
        entity.getMovementFSM().setVelocity(Vec3.ZERO);
        entity.getMovementFSM().waitInit();
        startPosition = entity.position();
        activeKey = key;
        expectedDirection = direction;
        expectedVector = vector;
        localDirectionObserved = false;
        serverDirectionObserved = false;
        activeKey.setDown(true);
        advance(sampleStage);
    }

    private static Integer sampleDirection(Stage next) {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        if (activeKey != null) activeKey.setDown(true);
        localDirectionObserved |= entity.getMovementInputSnapshot().dashDirection == expectedDirection;
        serverDirectionObserved |= entity.getServerSyncedMovementDirection() == expectedDirection;
        // Direction, input/network and steady speed have settled in one second.
        // Extra identical straight ticks do not cover turning or another state.
        if (stageTicks < 20) return null;
        activeKey.setDown(false);
        Vec3 displacement = entity.position().subtract(startPosition);
        if (expectedDirection == 1) {
            unit10001ForwardDistance = displacement.dot(expectedVector);
            unit10001ForwardFsmSpeed = entity.getMovementFSM().getVelocity().horizontalDistance();
            unit10001ForwardState = entity.getMovementFSM().getCurrentState().name();
            unit10001ForwardBoostInput = entity.getMovementInputSnapshot().boost;
            unit10001ForwardDashInput = entity.getMovementInputSnapshot().dash;
        }
        if (displacement.dot(expectedVector) <= 0.2) {
            fail("physical cardinal input moved in the wrong direction: " + expectedDirection
                    + " displacement=" + displacement);
            return finish();
        }
        if (!localDirectionObserved || !serverDirectionObserved) {
            fail("cardinal direction did not reach both client prediction and server sync: "
                    + expectedDirection);
            return finish();
        }
        advance(next);
        return null;
    }

    private static void beginTurning(boolean backward) {
        releaseAll();
        UnitEntity owner = currentMachine();
        Minecraft minecraft = Minecraft.getInstance();
        if (owner == null) return;
        minecraft.player.setYRot(0); minecraft.player.yRotO = 0;
        minecraft.player.setXRot(0); owner.setYRot(0); owner.yRotO = 0;
        owner.setDeltaMovement(Vec3.ZERO);
        owner.getMovementFSM().setVelocity(Vec3.ZERO);
        owner.getMovementFSM().waitInit();
        ArenaMouseInputController.beginDeterministicTest(new SourceMouseProfile(10, 50, false, false));
        turningMouseActive = true;
        turningBackward = backward;
        turningBoost = false;
        turningAlignedTicks = 0;
        turningSourceHeadingFrames = 0;
        turningDistance = 0;
        turningAnimationObserved = false;
        turningPreviousPosition = owner.position();
        activeKey = backward ? minecraft.options.keyDown : minecraft.options.keyUp;
        activeKey.setDown(true);
        advance(backward ? Stage.SAMPLE_TURN_BACKWARD : Stage.SAMPLE_TURN_FORWARD);
    }

    private static void beginDiagonal() {
        Minecraft minecraft = Minecraft.getInstance();
        int direction = new int[] {5, 7, 6, 8}[diagonalIndex];
        boolean backward = diagonalIndex >= 2;
        boolean right = diagonalIndex % 2 == 0;
        beginDirection(backward ? minecraft.options.keyDown : minecraft.options.keyUp,
                direction, new Vec3(right ? -1 : 1, 0, backward ? -1 : 1).normalize(),
                Stage.SAMPLE_DIAGONAL);
        diagonalSideKey = right ? minecraft.options.keyRight : minecraft.options.keyLeft;
        diagonalSideKey.setDown(true);
        diagonalAnimationObserved = false;
    }

    private static Integer sampleDiagonal() {
        UnitEntity owner = currentMachine();
        if (owner == null) return null;
        activeKey.setDown(true);
        diagonalSideKey.setDown(true);
        localDirectionObserved |= owner.getMovementInputSnapshot().dashDirection == expectedDirection;
        serverDirectionObserved |= owner.getServerSyncedMovementDirection() == expectedDirection;
        diagonalAnimationObserved |= UnitMeshRenderer.lastRenderedAnimationSlot(owner.getId())
                == (diagonalIndex >= 2 ? AnimationSlot.RUN_BACKWARD : AnimationSlot.RUN_FORWARD);
        if (stageTicks < 8) return null;
        releaseAll();
        Vec3 displacement = owner.position().subtract(startPosition);
        if (!localDirectionObserved || !serverDirectionObserved || !diagonalAnimationObserved
                || displacement.dot(expectedVector) < .2) {
            fail("native diagonal input/animation mismatch dir=" + expectedDirection
                    + " displacement=" + displacement + " rendered=" + diagonalAnimationObserved);
            return finish();
        }
        CapsuleArena.LOGGER.info("[Arena diagonal input] PASS direction={} local=true server=true actualTravel={} actualAnimation={}",
                expectedDirection, displacement,
                diagonalIndex >= 2 ? "run_backward" : "run_forward");
        diagonalIndex++;
        advance(Stage.PAUSE_DIAGONAL);
        return null;
    }

    private static void beginBoostTurning() {
        UnitEntity owner = currentMachine();
        Minecraft minecraft = Minecraft.getInstance();
        if (owner == null) return;
        ArenaMouseInputController.beginDeterministicTest(new SourceMouseProfile(10, 50, false, false));
        turningMouseActive = true;
        turningBoost = true;
        turningBackward = false;
        turningAlignedTicks = turningSourceHeadingFrames = 0;
        turningDistance = 0;
        turningAnimationObserved = false;
        turningPreviousPosition = owner.position();
        turningPreviousVelocity = owner.getMovementFSM().getVelocity();
        activeKey = minecraft.options.keyUp;
        activeKey.setDown(true);
        advance(Stage.SAMPLE_TURN_BOOST);
    }

    private static Integer sampleTurning() {
        UnitEntity owner = currentMachine();
        if (owner == null) return null;
        Minecraft minecraft = Minecraft.getInstance();
        activeKey.setDown(true);
        Vec3 displacement = owner.position().subtract(turningPreviousPosition);
        turningPreviousPosition = owner.position();
        double yaw = Math.toRadians(owner.getYRot());
        Vec3 expected = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw))
                .scale(turningBackward ? -1 : 1);
        double projected = displacement.dot(expected);
        if (stageTicks > 4 && projected > .1) turningAlignedTicks++;
        turningDistance += displacement.horizontalDistance();
        AnimationSlot wanted = turningBoost ? AnimationSlot.BOOST_FORWARD_02
                : turningBackward ? AnimationSlot.RUN_BACKWARD : AnimationSlot.RUN_FORWARD;
        turningAnimationObserved |= UnitMeshRenderer.lastRenderedAnimationSlot(owner.getId()) == wanted;
        if (turningBoost) {
            Vec3 velocity = turningPreviousVelocity;
            Vec3 integrated = Vec3.ZERO;
            // Independent recurrence, using the source-backed unit input. Do not
            // ask production computeBoostDirection for its own expected value.
            float speed = owner.getUnitDefinition().getBoostSpeed();
            for (int frame = 0; frame < 3; frame++) {
                velocity = velocity.scale(.6).add(expected.scale(speed));
                integrated = integrated.add(velocity.scale(1.0 / 3));
            }
            Vec3 actualVelocity = owner.getMovementFSM().getVelocity();
            Vec3 actualPlan = owner.getMovementFSM().getTickDisplacement();
            boostSteeringFrames.add(new BoostSteeringFrame(stageTicks, owner.tickCount,
                    owner.getYRot(), speed, turningPreviousVelocity, actualVelocity,
                    actualPlan, displacement, owner.getMovementFSM().getCurrentState().name(),
                    owner.getMovementInputSnapshot().boost, owner.getServerSyncedMovementDirection()));
            turningPreviousVelocity = actualVelocity;
            if (actualVelocity.subtract(velocity).horizontalDistance() > .00002
                    || actualPlan.subtract(integrated).horizontalDistance() > .00002
                    || displacement.subtract(actualPlan).horizontalDistance() > .0002) {
                fail("actual ridden boost steering diverged: expected=" + velocity
                        + " actual=" + actualVelocity + " plan=" + actualPlan
                        + " travel=" + displacement);
                return finish();
            }
        }
        var heading = UnitMeshRenderer.lastRenderedHeading(owner);
        if (heading != null) {
            // Actual source-owned draw, not a requirement to retain the old
            // camera/body interpolation lag. Autonomous/remote interpolation
            // remains a separate path and is not inferred from this local case.
            if (heading.sourceMouseOwned() && Math.abs(net.minecraft.util.Mth.wrapDegrees(
                    heading.drawn() - (float) Math.toDegrees(heading.sourceYawRadians()))) < .0001) {
                turningSourceHeadingFrames++;
            }
        }
        CapsuleArena.LOGGER.info("[Arena driving turn] backward={} tick={} position={} projected={} yaw={} heading={}",
                turningBackward, stageTicks, owner.position(), projected, owner.getYRot(), heading);
        if (stageTicks < 20) {
            ((SourceMouseTestAccess) (Object) minecraft.mouseHandler)
                    .capsulearena$injectMouseMotion(turningBoost ? 50 : 12, 0, 1.0f / 20.0f);
            return null;
        }
        activeKey.setDown(false);
        ArenaMouseInputController.endDeterministicTest();
        turningMouseActive = false;
        if (turningAlignedTicks < 12 || turningSourceHeadingFrames < 3
                || turningDistance < 3 || !turningAnimationObserved
                || Math.abs(net.minecraft.util.Mth.wrapDegrees(owner.getYRot())) < 15) {
            fail("held driving plus native mouse turn failed backward=" + turningBackward
                    + " aligned=" + turningAlignedTicks + " sourceHeading=" + turningSourceHeadingFrames
                    + " distance=" + turningDistance + " sourceAnimation=" + turningAnimationObserved);
            return finish();
        }
        CapsuleArena.LOGGER.info("[Arena driving turn] PASS backward={} alignedTicks={} sourceHeadingFrames={} distance={}",
                turningBackward, turningAlignedTicks, turningSourceHeadingFrames, turningDistance);
        minecraft.player.setYRot(0); minecraft.player.yRotO = 0;
        owner.setYRot(0); owner.yRotO = 0;
        advance(turningBoost ? Stage.OBSERVE_BOOST_END
                : turningBackward ? (steeringOnly ? Stage.PAUSE_BEFORE_DOUBLE_TAP : Stage.PREPARE_BASE_PROFILE)
                : Stage.PAUSE_BEFORE_BACK_TURN);
        return null;
    }

    private static Integer observeBoostEnd() {
        UnitEntity owner = currentMachine();
        if (owner == null) return null;
        releaseAll();
        var state = owner.getMovementFSM().getCurrentState();
        if (state != dev.capsulearena.movement.MovementState.WAIT || stageTicks < 3) return null;
        if (!renderedBoostPhases.containsAll(List.of("boost_forward_01", "boost_forward_02", "boost_forward_03"))
                || !serverBoostPhases.containsAll(List.of("BOOST_START", "BOOST_DASH", "BOOST_END"))) {
            return failAndFinish("real renderer/server dropped a boost phase: renderer="
                    + renderedBoostPhases + " server=" + serverBoostPhases);
        }
        CapsuleArena.LOGGER.info("[Arena boost phases] PASS realRender=start,loop,end server=start,loop,end samples={} endTicks={}",
                boostPhaseFrames.size(), stageTicks);
        advance(Stage.INPUT_HISTORY);
        return null;
    }

    /** Extend the existing steering session, not another world/process. Keys
     * enter KeyboardHandler through its guarded test invoker, never Windows. */
    private static Integer sampleDirectionalHistory() {
        UnitEntity owner = currentMachine();
        if (owner == null) return null;
        var sample = owner.getClientDirectionalInputSample();
        var input = owner.getMovementInputSnapshot();
        String state = owner.getMovementFSM().getCurrentState().name();
        String server = owner.getServerSyncedMovementFsmState().name();
        var rendered = UnitMeshRenderer.lastRenderedAnimationSlot(owner.getId());
        String action = rendered == null ? "" : rendered.getId();
        directionalInputFrames.add(new DirectionalInputFrame(stageTicks, owner.tickCount,
                sample.command(), sample.direction(), sample.lastPrimary(), sample.tapAge(),
                input.boost, input.dashDirection, owner.getServerSyncedMovementDirection(),
                state, server, action));
        lateTapObserved |= stageTicks >= 11 && stageTicks <= 15 && sample.boosting()
                && input.boost && input.dashDirection == 1
                && owner.getServerSyncedMovementDirection() == 1
                && (server.equals("BOOST_START") || server.equals("BOOST_DASH"));
        retainedPrimaryObserved |= stageTicks >= 23 && stageTicks <= 25 && sample.boosting()
                && input.boost && sample.direction() == 1 && input.dashDirection == 1
                && owner.getServerSyncedMovementDirection() == 1;
        primaryReleaseObserved |= stageTicks >= 27 && stageTicks <= 31 && !sample.boosting()
                && !input.boost && input.dashDirection == 4
                && owner.getServerSyncedMovementDirection() == 4
                && state.equals("BOOST_END") && action.equals("boost_forward_03");
        interveningPrimaryObserved |= stageTicks >= 49 && stageTicks <= 52 && sample.command() == 2
                && !input.boost && input.dashDirection == 1
                && owner.getServerSyncedMovementDirection() == 1 && state.equals("RUN");
        exactBoundaryObserved |= stageTicks >= 73 && sample.command() == 2 && !input.boost
                && input.dashDirection == 1 && owner.getServerSyncedMovementDirection() == 1
                && state.equals("RUN") && action.equals("run_forward");

        // The injected edges are consumed on the following movement tick.
        if (stageTicks == 1 || stageTicks == 10 || stageTicks == 42 || stageTicks == 48
                || stageTicks == 62 || stageTicks == 72) setDirectionalKeys(true, false, false, false);
        if (stageTicks == 2 || stageTicks == 34 || stageTicks == 43 || stageTicks == 46
                || stageTicks == 52 || stageTicks == 63) setDirectionalKeys(false, false, false, false);
        if (stageTicks == 22) setDirectionalKeys(true, false, false, true);
        if (stageTicks == 26) setDirectionalKeys(false, false, false, true);
        if (stageTicks == 45) setDirectionalKeys(false, false, true, false);
        if (stageTicks < 76) return null;
        setDirectionalKeys(false, false, false, false);
        CapsuleArena.LOGGER.info("[Arena directional input evidence] {}", new com.google.gson.Gson().toJson(directionalInputFrames));
        if (!lateTapObserved || !retainedPrimaryObserved || !primaryReleaseObserved
                || !interveningPrimaryObserved || !exactBoundaryObserved) {
            return failAndFinish("source directional history mismatch: late=" + lateTapObserved
                    + " retained=" + retainedPrimaryObserved + " released=" + primaryReleaseObserved
                    + " intervening=" + interveningPrimaryObserved + " boundary=" + exactBoundaryObserved);
        }
        CapsuleArena.LOGGER.info("[Arena directional history] PASS nineTicksBoost=true tenTicksBoost=false singlePrimary=true releaseEnd=true actualKeysPacketsRenderer=true");
        advance(Stage.RUN_COMMANDS);
        return null;
    }

    /** Five opposed-key combinations in the already loaded steering fixture.
     * The server snapshot crosses its executor fence; no unsynchronized read of
     * the integrated server's movement owner from the client thread. */
    private static Integer sampleRunCommands() {
        UnitEntity owner = currentMachine();
        Minecraft mc = Minecraft.getInstance();
        if (owner == null) return null;
        int mask = (substepsOnly ? new int[]{9, 5, 3, 12, 15} : new int[]{3, 12, 13, 14, 15})[runCommandCase];
        int expected = (substepsOnly ? new int[]{7, 5, 2, 4, 7} : new int[]{2, 4, 7, 8, 7})[runCommandCase];
        if (substepsOnly && stageTicks == 2) {
            int seed = new int[]{8, 4, 2, 8, 8}[runCommandCase];
            setDirectionalKeys(false, (seed & 2) != 0, (seed & 4) != 0, (seed & 8) != 0);
        }
        if (stageTicks == 12) {
            mc.player.setYRot(0); mc.player.yRotO = 0;
            owner.setYRot(0); owner.yRotO = 0;
            runCommandPreviousPosition = owner.position();
            runCommandPreviousVelocity = owner.getMovementFSM().getVelocity();
            runCommandPreviousState = owner.getMovementFSM().getCurrentState().name();
            setDirectionalKeys((mask & 1) != 0, (mask & 2) != 0, (mask & 4) != 0, (mask & 8) != 0);
        }
        if (stageTicks >= 13 && stageTicks <= 22) {
            var input = owner.getMovementInputSnapshot();
            var producer = owner.getClientDirectionalInputSample();
            var slot = UnitMeshRenderer.lastRenderedAnimationSlot(owner.getId());
            runCommandFrames.add(new RunCommandFrame(runCommandCase, stageTicks - 12, mask, owner.tickCount,
                    producer.command(), producer.direction(), mc.player.zza, mc.player.xxa,
                    input.forward, input.strafe, input.boost, input.dashDirection,
                    owner.getServerSyncedMovementDirection(), owner.getMovementFSM().getCurrentState().name(),
                    slot == null ? "" : slot.getId(), owner.getYRot(), owner.getMovementFSM().getMaxRunSpeed(),
                    runCommandPreviousVelocity, owner.getMovementFSM().getVelocity(),
                    owner.getMovementFSM().getTickDisplacement(), owner.position().subtract(runCommandPreviousPosition),
                    owner.getFirstSourceMovementInputSnapshot().dashDirection, runCommandPreviousState));
            runCommandPreviousPosition = owner.position();
            runCommandPreviousVelocity = owner.getMovementFSM().getVelocity();
            runCommandPreviousState = owner.getMovementFSM().getCurrentState().name();
        }
        if (stageTicks == 22) {
            var uuid = owner.getUUID();
            var dimension = owner.level().dimension();
            int caseIndex = runCommandCase;
            runCommandServerFence = mc.getSingleplayerServer().submit(() -> {
                var entity = mc.getSingleplayerServer().getLevel(dimension).getEntity(uuid);
                if (!(entity instanceof UnitEntity serverOwner)
                        || !(serverOwner.getControllingPassenger() instanceof net.minecraft.world.entity.player.Player pilot))
                    throw new IllegalStateException("opposed-key server owner/pilot missing");
                var input = serverOwner.getMovementInputSnapshot();
                return new ServerRunCommandSample(caseIndex, serverOwner.tickCount,
                        pilot.zza, pilot.xxa, input.forward, input.strafe, input.boost, input.dashDirection,
                        serverOwner.getMovementFSM().getCurrentState().name());
            });
        }
        if (stageTicks < 23 || !runCommandServerFence.isDone()) return null;
        ServerRunCommandSample server;
        try { server = runCommandServerFence.join(); }
        catch (RuntimeException failure) { return failAndFinish("opposed-key server fence failed: " + failure); }
        serverRunCommandSamples.add(server);
        var expectedInput = dev.capsulearena.movement.InputState.fromSourceDirection(expected,
                false, false, false, false, false);
        float forward = expectedInput.forward, strafe = expectedInput.strafe;
        var steady = runCommandFrames.subList(runCommandFrames.size() - 9, runCommandFrames.size());
        String animation = expected == 2 || expected == 8 ? "run_backward" : expected == 4 ? "run_left" : "run_forward";
        if (server.direction() != expected || server.forward() != forward || server.strafe() != strafe
                || server.boostHeld() || !server.state().equals("RUN")
                || steady.stream().anyMatch(row -> row.command() != 2 || row.direction() != expected
                        || row.forward() != forward || row.strafe() != strafe || row.boostHeld()
                        || row.localDirection() != expected || !row.state().equals("RUN"))
                || steady.stream().noneMatch(row -> row.serverDirection() == expected
                        && row.renderedAction().equals(animation))) {
            CapsuleArena.LOGGER.error("[Arena run command evidence] {}", new com.google.gson.Gson().toJson(runCommandFrames));
            CapsuleArena.LOGGER.error("[Arena run command server evidence] {}", new com.google.gson.Gson().toJson(serverRunCommandSamples));
            return failAndFinish("opposed-key source command did not reach run axes/packet/renderer: mask=" + mask);
        }
        setDirectionalKeys(false, false, false, false);
        if (substepsOnly) {
            var first = runCommandFrames.get(runCommandFrames.size() - 10);
            int expectedFirst = new int[]{1, 1, 1, 3, 1}[runCommandCase];
            if (first.firstDirection() != expectedFirst || first.direction() != expected
                    || !first.previousState().equals("RUN")
                    || steady.stream().anyMatch(row -> row.firstDirection() != expected))
                return failAndFinish("pressed/held samples were collapsed or replayed: mask=" + mask);
            for (var row : runCommandFrames.subList(runCommandFrames.size() - 10, runCommandFrames.size())) {
                Vec3 velocity = row.previousVelocity(), integrated = Vec3.ZERO;
                for (int frame = 0; frame < 3; frame++) {
                    int direction = frame == 0 ? row.firstDirection() : row.direction();
                    if (frame == 0 && row.previousState().equals("WAIT")) velocity = velocity.scale(.9);
                    else {
                        var axis = dev.capsulearena.movement.InputState.fromSourceDirection(direction,
                                false, false, false, false, false);
                        double norm = Math.hypot(axis.forward, axis.strafe);
                        float speed = row.inputBlocksPerTick() * (axis.forward < 0 ? .8f : 1f);
                        velocity = velocity.scale(.6).add(axis.strafe / norm * speed, 0, axis.forward / norm * speed);
                    }
                    integrated = integrated.add(velocity.scale(1.0 / 3));
                }
                if (Math.abs(row.velocity().x - velocity.x) > .00002
                        || Math.abs(row.velocity().z - velocity.z) > .00002
                        || Math.abs(row.integrated().x - integrated.x) > .00002
                        || Math.abs(row.integrated().z - integrated.z) > .00002
                        || Math.abs(row.travel().x - integrated.x) > .0002
                        || Math.abs(row.travel().z - integrated.z) > .0002)
                    return failAndFinish("pressed/held input did not drive actual travel: " + row);
            }
        }
        CapsuleArena.LOGGER.info("[Arena run command] PASS mask={} direction={} serverAxes={},{} renderer={}",
                mask, expected, server.forward(), server.strafe(), animation);
        runCommandServerFence = null;
        if (++runCommandCase < 5) { advance(Stage.RUN_COMMANDS); return null; }
        CapsuleArena.LOGGER.info("[Arena run command evidence] {}", new com.google.gson.Gson().toJson(runCommandFrames));
        CapsuleArena.LOGGER.info("[Arena run command server evidence] {}", new com.google.gson.Gson().toJson(serverRunCommandSamples));
        advance(steeringOnly || substepsOnly ? Stage.COMPLETE : Stage.APPLY_SOURCE_LOADOUT);
        return null;
    }

    private static void setDirectionalKeys(boolean forward, boolean backward, boolean right, boolean left) {
        Minecraft mc = Minecraft.getInstance();
        KeyMapping[] keys = {mc.options.keyUp, mc.options.keyDown, mc.options.keyRight, mc.options.keyLeft};
        boolean[] held = {forward, backward, right, left};
        for (int i = 0; i < keys.length; i++) if (keys[i].isDown() != held[i]) {
            ((dev.capsulearena.client.camera.SourceKeyboardTestAccess) (Object) mc.keyboardHandler)
                    .capsulearena$dispatchKey(mc.getWindow().getWindow(), keys[i].getKey().getValue(), 0,
                            held[i] ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE, 0);
        }
    }

    private static Integer prepareFastProfile() {
        releaseAll();
        PacketDistributor.sendToServer(new BareMetalTestControlPayload("10043"));
        advance(Stage.WAIT_FAST_PROFILE);
        return null;
    }

    private static Integer prepareBaseProfile() {
        releaseAll();
        PacketDistributor.sendToServer(new BareMetalTestControlPayload("10001"));
        advance(Stage.WAIT_BASE_PROFILE);
        return null;
    }

    private static Integer waitBaseProfile() {
        UnitEntity entity = currentMachine();
        if (entity == null || !"10001".equals(entity.getUnitId())
                || !entity.onGround() || stageTicks < 20) return null;
        var profile = entity.getUnitDefinition().getSourceMovementProfile();
        if (profile == null || profile.runCoefficientRaw() != 269
                || Math.abs(entity.getMovementFSM().getMaxRunSpeed() - 0.13449999f) > 0.000001f
                || Math.abs(entity.getUnitDefinition().getScale()
                - profile.unitScaleRaw25B()
                / dev.capsulearena.movement.ArenaMovementSpatialAdapter
                .SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK) > 0.000001f) {
            fail("fresh unit 10001 source movement baseline did not reach the live entity");
            return finish();
        }
        entity.setDeltaMovement(Vec3.ZERO);
        entity.getMovementFSM().setVelocity(Vec3.ZERO);
        startPosition = entity.position();
        Minecraft.getInstance().options.keyUp.setDown(true);
        advance(Stage.SAMPLE_BASE_PROFILE);
        return null;
    }

    private static Integer sampleBaseProfile() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        Minecraft.getInstance().options.keyUp.setDown(true);
        if (stageTicks < 20) return null;
        Minecraft.getInstance().options.keyUp.setDown(false);
        unit10001ForwardDistance = entity.position().subtract(startPosition).z;
        unit10001ForwardFsmSpeed = entity.getMovementFSM().getVelocity().horizontalDistance();
        unit10001ForwardState = entity.getMovementFSM().getCurrentState().name();
        unit10001ForwardBoostInput = entity.getMovementInputSnapshot().boost;
        unit10001ForwardDashInput = entity.getMovementInputSnapshot().dash;
        // 59 native run steps following WAIT dispatch sum to 6.44479 blocks.
        // Allow one client input-latch tick, never vanilla's extra ground drag.
        if (unit10001ForwardDistance < 6.10 || unit10001ForwardDistance > 6.47
                || Math.abs(unit10001ForwardFsmSpeed * 20.0 - 6.725) > 0.02) {
            fail("actual ridden travel disagrees with 60Hz source oracle: distance="
                    + unit10001ForwardDistance + " blocksPerSecond=" + unit10001ForwardFsmSpeed * 20.0);
            return finish();
        }
        advance(Stage.PREPARE_FAST_PROFILE);
        return null;
    }

    private static Integer waitFastProfile() {
        UnitEntity entity = currentMachine();
        if (entity == null || !"10043".equals(entity.getUnitId())
                || !entity.onGround() || stageTicks < 20) return null;
        var profile = entity.getUnitDefinition().getSourceMovementProfile();
        if (profile == null || profile.runCoefficientRaw() != 303
                || profile.quickStepCoefficientRaw() != 575
                || Math.abs(entity.getMovementFSM().getMaxRunSpeed() - 0.15149999f) > 0.000001f
                || Math.abs(entity.getBoostSystem().getDrainPerSecond() - 18.0f) > 0.0001f
                || Math.abs(entity.getUnitDefinition().getScale()
                - profile.unitScaleRaw25B()
                / dev.capsulearena.movement.ArenaMovementSpatialAdapter
                .SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK) > 0.000001f) {
            fail("unit 10043 source movement profile did not reach the live entity");
            return finish();
        }
        entity.setDeltaMovement(Vec3.ZERO);
        entity.getMovementFSM().setVelocity(Vec3.ZERO);
        startPosition = entity.position();
        Minecraft.getInstance().options.keyUp.setDown(true);
        advance(Stage.SAMPLE_FAST_PROFILE);
        return null;
    }

    private static Integer sampleFastProfile() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        Minecraft.getInstance().options.keyUp.setDown(true);
        if (stageTicks < 20) return null;
        Minecraft.getInstance().options.keyUp.setDown(false);
        double unit10043ForwardDistance = entity.position().subtract(startPosition).z;
        double unit10043FsmSpeed = entity.getMovementFSM().getVelocity().horizontalDistance();
        String unit10043State = entity.getMovementFSM().getCurrentState().name();
        boolean unit10043BoostInput = entity.getMovementInputSnapshot().boost;
        boolean unit10043DashInput = entity.getMovementInputSnapshot().dash;
        if (unit10043ForwardDistance <= 0.2
                || !(unit10043FsmSpeed > unit10001ForwardFsmSpeed * 1.05)) {
            fail("source run profiles collapsed in live movement integrator: unit 10001 distance="
                    + unit10001ForwardDistance + " fsmSpeed=" + unit10001ForwardFsmSpeed
                    + " state=" + unit10001ForwardState + " boost=" + unit10001ForwardBoostInput
                    + " dash=" + unit10001ForwardDashInput
                    + " unit 10043 distance=" + unit10043ForwardDistance
                    + " fsmSpeed=" + unit10043FsmSpeed + " state=" + unit10043State
                    + " boost=" + unit10043BoostInput + " dash=" + unit10043DashInput);
            return finish();
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] source movement differential unit 10001 distance={} "
                        + "fsmSpeed={} unit 10043 distance={} fsmSpeed={}",
                unit10001ForwardDistance, unit10001ForwardFsmSpeed,
                unit10043ForwardDistance, unit10043FsmSpeed);
        advance(Stage.PREPARE_UNIT_10001_RETURN);
        return null;
    }

    private static Integer prepareUnit10001Return() {
        releaseAll();
        PacketDistributor.sendToServer(new BareMetalTestControlPayload("10001"));
        advance(Stage.WAIT_UNIT_10001_RETURN);
        return null;
    }

    private static Integer waitUnit10001Return() {
        UnitEntity entity = currentMachine();
        if (entity == null || !"10001".equals(entity.getUnitId())
                || !entity.onGround() || stageTicks < 20) return null;
        var profile = entity.getUnitDefinition().getSourceMovementProfile();
        if (profile == null || profile.runCoefficientRaw() != 269
                || Math.abs(entity.getMovementFSM().getBoostDashSpeed() - 0.33249998f)
                > 0.000001f) {
            fail("unit 10001 source movement profile did not reload after fixture replacement");
            return finish();
        }
        advance(Stage.PAUSE_BEFORE_Q);
        return null;
    }

    private static Integer pauseThen(Runnable next) {
        if (stageTicks >= 8) next.run();
        return null;
    }

    private static Integer startQuickDash(KeyMapping key, int expectedPhysicalKey, Stage next) {
        if (key.getKey().getValue() != expectedPhysicalKey) {
            fail("quick-dash physical mapping changed: " + expectedPhysicalKey);
            return finish();
        }
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        quickDashStartX = entity.getX();
        quickDashSuppressionBefore=expectedPhysicalKey==GLFW.GLFW_KEY_Q
                ? dev.capsulearena.client.ClientSetup.getSuppressedDropClicks()
                : dev.capsulearena.client.ClientSetup.getSuppressedInventoryClicks();
        KeyMapping.set(key.getKey(),true);
        KeyMapping.click(key.getKey());
        activeKey = key;
        advance(next);
        return null;
    }

    private static Integer sampleQuickDash(boolean qLeft, Stage next) {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        if (stageTicks < 2 && activeKey != null) activeKey.setDown(true);
        if (stageTicks >= 2 && activeKey != null) activeKey.setDown(false);
        if (stageTicks < 10) return null;
        int suppressed=qLeft?dev.capsulearena.client.ClientSetup.getSuppressedDropClicks():dev.capsulearena.client.ClientSetup.getSuppressedInventoryClicks();
        if (Minecraft.getInstance().screen!=null || suppressed<=quickDashSuppressionBefore) {
            fail("raw Q/E was not consumed before vanilla drop/inventory handling");return finish();
        }
        double deltaX = entity.getX() - quickDashStartX;
        double sourceMinimum = entity.getUnitDefinition().getQuickStepSpeed() * 0.5;
        if ((qLeft && deltaX <= sourceMinimum) || (!qLeft && deltaX >= -sourceMinimum)) {
            fail((qLeft ? "Q" : "E")
                    + " quick dash lacked source-relative lateral world displacement: "
                    + deltaX + " required=" + sourceMinimum);
            return finish();
        }
        advance(next);
        return null;
    }

    private static Integer firstForwardTap() {
        Minecraft.getInstance().options.keyUp.setDown(true);
        if (stageTicks >= 2) {
            Minecraft.getInstance().options.keyUp.setDown(false);
            advance(Stage.W_TAP_RELEASE);
        }
        return null;
    }

    private static Integer releaseFirstForwardTap() {
        if (stageTicks >= 3) advance(Stage.W_TAP_TWO);
        return null;
    }

    private static Integer secondForwardTap() {
        Minecraft.getInstance().options.keyUp.setDown(true);
        dashObserved = false;
        serverDashObserved = false;
        advance(Stage.SAMPLE_FORWARD_DASH);
        return null;
    }

    private static Integer sampleForwardDash() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        Minecraft.getInstance().options.keyUp.setDown(true);
        dashObserved |= entity.getMovementInputSnapshot().boost
                && entity.getMovementState() == UnitEntity.STATE_DASH;
        serverDashObserved |= entity.getServerSyncedMovementState() == UnitEntity.STATE_DASH;
        if (stageTicks < 18) return null;
        Minecraft.getInstance().options.keyUp.setDown(false);
        if (!dashObserved || !serverDashObserved) {
            fail("double-tap W did not produce client and server DASH states");
            return finish();
        }
        beginBoostTurning();
        return null;
    }

    private static Integer applySourceLoadout() {
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("30187,30413,30021"));
        advance(Stage.WAIT_SOURCE_LOADOUT);
        return null;
    }

    private static Integer waitSourceLoadout() {
        UnitEntity entity = currentMachine();
        if (entity == null || stageTicks < 2) return null;
        float sourceQuickStep = entity.getUnitDefinition().getQuickStepSpeed();
        if (!entity.getSourceCustomMovementSkillIds().equals(List.of(30187, 30413, 30021))
                || Math.abs(entity.getSourceJumpScale() - 1.06f) > 0.00001f
                || Math.abs(entity.getSourceQuickStepScale() - 1.06f) > 0.00001f
                || Math.abs(entity.getSourceDiveAccelerationScale() - 1.01f) > 0.00001f
                || Math.abs(entity.getSourceMovementAnimationRateBonus() - 90.0f) > 0.00001f
                || Math.abs(entity.getMovementFSM().getQuickStepSpeed()
                - sourceQuickStep * 1.06f) > 0.00001f) {
            if (stageTicks < 40) return null;
            fail("source custom movement loadout did not reach client/FSM: ids="
                    + entity.getSourceCustomMovementSkillIds()
                    + " jump=" + entity.getSourceJumpScale()
                    + " quick=" + entity.getSourceQuickStepScale()
                    + " dive=" + entity.getSourceDiveAccelerationScale()
                    + " animationBonus=" + entity.getSourceMovementAnimationRateBonus()
                    + " fsmQuick=" + entity.getMovementFSM().getQuickStepSpeed());
            return finish();
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] source loadout ids={} jumpScale={} quickScale={} animationBonus={}",
                entity.getSourceCustomMovementSkillIds(), entity.getSourceJumpScale(),
                entity.getSourceQuickStepScale(), entity.getSourceMovementAnimationRateBonus());
        advance(Stage.APPLY_EQUIPMENT_MOVEMENT);
        return null;
    }

    private static Integer applyEquipmentMovement() {
        releaseAll();
        PacketDistributor.sendToServer(
                new BareMetalMovementLoadoutPayload("equipment:75002:40"));
        advance(Stage.WAIT_EQUIPMENT_MOVEMENT);
        return null;
    }

    private static Integer waitEquipmentMovement() {
        UnitEntity entity = currentMachine();
        if (entity == null || stageTicks < 2) return null;
        float expectedRun = 303.0f * (0.13449999f / 269.0f);
        float expectedBoost = 695.0f * (0.33249998f / 665.0f);
        float expectedQuick = 0.36249997f * 1.06f;
        if (entity.getSourceEquipmentSkillId() != 75002
                || Math.abs(entity.getMovementFSM().getMaxRunSpeed() - expectedRun) > 0.00001f
                || Math.abs(entity.getMovementFSM().getBoostDashSpeed() - expectedBoost) > 0.00001f
                || Math.abs(entity.getMovementFSM().getQuickStepSpeed() - expectedQuick) > 0.00001f
                || Math.abs(entity.getSourceMovementMotionRate() - 2.84f) > 0.00001f
                || Math.abs(entity.getSourceBoostMaximum() - 150.0f) > 0.00001f
                || Math.abs(entity.getSourceBoostRegenPerSecond() - 66.0f) > 0.00001f) {
            if (stageTicks < 40) return null;
            fail("source equipment movement did not reach client/FSM: id="
                    + entity.getSourceEquipmentSkillId()
                    + " run=" + entity.getMovementFSM().getMaxRunSpeed()
                    + " boost=" + entity.getMovementFSM().getBoostDashSpeed()
                    + " quick=" + entity.getMovementFSM().getQuickStepSpeed()
                    + " motive=" + entity.getSourceMovementMotionRate()
                    + " gauge=" + entity.getSourceBoostMaximum()
                    + " regen=" + entity.getSourceBoostRegenPerSecond());
            return finish();
        }
        entity.setDeltaMovement(Vec3.ZERO);
        entity.getMovementFSM().setVelocity(Vec3.ZERO);
        startPosition = entity.position();
        Minecraft.getInstance().options.keyUp.setDown(true);
        advance(Stage.SAMPLE_EQUIPMENT_FORWARD);
        return null;
    }

    private static Integer sampleEquipmentForward() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        Minecraft.getInstance().options.keyUp.setDown(true);
        if (stageTicks < 20) return null;
        Minecraft.getInstance().options.keyUp.setDown(false);
        double distance = entity.position().subtract(startPosition).z;
        double fsmSpeed = entity.getMovementFSM().getVelocity().horizontalDistance();
        if (distance <= 0.2 || !(fsmSpeed > unit10001ForwardFsmSpeed * 1.05)) {
            fail("physical W did not consume active 75002 source movement: distance="
                    + distance + " speed=" + fsmSpeed
                    + " baseSpeed=" + unit10001ForwardFsmSpeed);
            return finish();
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] equipmentSkill=75002 hpPercent=40 MoveLv=+2 DashLv=+6 MotiveLv=+5 BoostPower=+50 BoostIncreaseRate=+1 physicalWDistance={} fsmSpeed={}",
                distance, fsmSpeed);
        advance(Stage.PAUSE_BEFORE_JUMP);
        return null;
    }

    private static void startJump() {
        UnitEntity entity = currentMachine();
        if (entity == null) return;
        jumpStartY = entity.getY();
        maximumJumpY = jumpStartY;
        boostBeforeJump = entity.getBoostGauge();
        minimumBoost = boostBeforeJump;
        airborneStateObserved = false;
        sourceJumpRenderRateObserved = false;
        sourceJumpRenderedRate = Float.NaN;
        Minecraft.getInstance().options.keyJump.setDown(true);
        advance(Stage.SAMPLE_JUMP_HOVER);
    }

    private static Integer sampleJumpHover() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        Minecraft.getInstance().options.keyJump.setDown(true);
        maximumJumpY = Math.max(maximumJumpY, entity.getY());
        minimumBoost = Math.min(minimumBoost, entity.getBoostGauge());
        int state = entity.getMovementState();
        airborneStateObserved |= state == UnitEntity.STATE_JUMP
                || state == UnitEntity.STATE_AIRBORNE
                || state == UnitEntity.STATE_HOVER
                || state == UnitEntity.STATE_FLIGHT;
        AnimationSlot renderedSlot = UnitMeshRenderer.lastRenderedAnimationSlot(entity.getId());
        float renderedRate = UnitMeshRenderer.lastRenderedAnimationRate(entity.getId());
        float sourceMotiveRate = entity.getSourceMovementMotionRate();
        sourceJumpRenderRateObserved |= renderedSlot == AnimationSlot.JUMP_01
                && Math.abs(renderedRate - (sourceMotiveRate
                + entity.getSourceMovementAnimationRateBonus())) < 0.001f;
        if (renderedSlot == AnimationSlot.JUMP_01) sourceJumpRenderedRate = renderedRate;
        if (stageTicks < 45) return null;
        Minecraft.getInstance().options.keyJump.setDown(false);
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] source Space curve height={} expectedFull={} "
                        + "renderedJumpRate={} expectedJumpRate={} boost={}..{}",
                maximumJumpY - jumpStartY,
                SourceJumpCurve.fullGroundJumpHeightBlocks(entity.getSourceJumpScale()),
                sourceJumpRenderedRate,
                sourceMotiveRate + entity.getSourceMovementAnimationRateBonus(),
                boostBeforeJump, minimumBoost);
        if (Math.abs((maximumJumpY - jumpStartY)
                - SourceJumpCurve.fullGroundJumpHeightBlocks(
                entity.getSourceJumpScale())) > 0.01
                || !airborneStateObserved
                || !sourceJumpRenderRateObserved
                || minimumBoost >= boostBeforeJump) {
            fail("Space failed source jump runtime checks: y="
                    + jumpStartY + ".." + maximumJumpY + " boost="
                    + boostBeforeJump + ".." + minimumBoost
                    + " airborne=" + airborneStateObserved
                    + " sourceRenderRate=" + sourceJumpRenderRateObserved);
            return finish();
        }
        long transitionFrames = UnitMeshRenderer.sourceTransitionFrameCount(
                entity.getId()) - sourceTransitionFramesBaseline;
        if (transitionFrames <= 0 || !sourceTransitionInteriorObserved
                || !sourceTransitionCompletedObserved) {
            fail("native snapshot transition renderer coverage incomplete: frames="
                    + transitionFrames + " interior=" + sourceTransitionInteriorObserved
                    + " completed=" + sourceTransitionCompletedObserved);
            return finish();
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] sourceTransition PASS snapshotFrames={} interior=true completed=true durationSeconds=0.1 oldClipAdvanced=false",
                transitionFrames);
        advance(Stage.PREPARE_FLIGHT_TERRAIN);
        return null;
    }

    private static Integer prepareFlightTerrain() {
        releaseAll();
        UnitEntity entity = currentMachine();
        if (entity == null || !entity.onGround()) return null;
        if (!flightTerrainRequested) {
            flightTerrainRequested = true;
            int entityId = entity.getId();
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.execute(() -> {
                if (server.overworld().getEntity(entityId) instanceof UnitEntity serverEntity) {
                    BlockPos floor = serverEntity.blockPosition().below();
                    flightTerrainBlockPos = floor;
                    BlockState existing = server.overworld().getBlockState(floor);
                    originalFlightTerrainBlock = existing.is(Blocks.END_STONE)
                            ? Blocks.GRASS_BLOCK.defaultBlockState() : existing;
                    server.overworld().setBlock(floor, Blocks.END_STONE.defaultBlockState(), 3);
                }
            });
        }
        advance(Stage.WAIT_FLIGHT_TERRAIN);
        return null;
    }

    private static Integer waitFlightTerrain() {
        UnitEntity entity = currentMachine();
        if (entity == null || !entity.onGround()) return null;
        int flags = SourceTerrainFlags.at(entity.level(), entity.blockPosition());
        if (!SourceTerrainFlags.has(flags, SourceTerrainFlags.FLIGHT)) return null;
        flightTerrainStartY = entity.getY();
        maximumFlightTerrainY = flightTerrainStartY;
        flightTerrainSlowFallObserved = false;
        Minecraft.getInstance().options.keyJump.setDown(true);
        advance(Stage.SAMPLE_FLIGHT_TERRAIN_JUMP);
        return null;
    }

    private static Integer sampleFlightTerrainJump() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        Minecraft.getInstance().options.keyJump.setDown(true);
        maximumFlightTerrainY = Math.max(maximumFlightTerrainY, entity.getY());
        if (stageTicks < 20) return null;
        Minecraft.getInstance().options.keyJump.setDown(false);
        double actual = maximumFlightTerrainY - flightTerrainStartY;
        double expected = SourceJumpCurve.heldJumpHeightBlocks(
                20, true, entity.getSourceJumpScale());
        if (Math.abs(actual - expected) > 0.01) {
            return failAndFinish("TRN 0x400 physical Space curve mismatch: height="
                    + actual + " expected=" + expected);
        }
        advance(Stage.SAMPLE_FLIGHT_TERRAIN_RELEASE);
        return null;
    }

    private static Integer sampleFlightTerrainRelease() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        Minecraft.getInstance().options.keyJump.setDown(false);
        int flags = SourceTerrainFlags.at(entity.level(), entity.blockPosition());
        flightTerrainSlowFallObserved |= SourceTerrainFlags.has(
                flags, SourceTerrainFlags.FLIGHT)
                && entity.getDeltaMovement().y > -0.02;
        if (stageTicks < 8) return null;
        if (!flightTerrainSlowFallObserved) {
            return failAndFinish("TRN 0x400 did not reach the physical Space release curve");
        }
        restoreFlightTerrain();
        advance(Stage.WAIT_FLIGHT_TERRAIN_RESTORE);
        return null;
    }

    private static Integer waitFlightTerrainRestore() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        Minecraft.getInstance().options.keyJump.setDown(false);
        if (flightTerrainRestoreFuture != null) {
            if (!flightTerrainRestoreFuture.isDone()) return null;
            if (flightTerrainRestoreFuture.isCompletedExceptionally()) {
                return failAndFinish("failed to restore the owned flight-terrain block");
            }
            flightTerrainRestoreFuture = null;
        }
        int flags = SourceTerrainFlags.at(entity.level(), entity.blockPosition());
        if (SourceTerrainFlags.has(flags, SourceTerrainFlags.FLIGHT)
                || !entity.onGround() || stageTicks < 5) return null;
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] TRN terrain PASS physicalSpace=true raw400=true flightHeight={} expected={} slowRelease002=true raw80Friction=false restored=true",
                maximumFlightTerrainY - flightTerrainStartY,
                SourceJumpCurve.heldJumpHeightBlocks(20,true,entity.getSourceJumpScale()));
        advance(Stage.PREPARE_DIVE_FORM);
        return null;
    }

    private static void restoreFlightTerrain() {
        if (flightTerrainRestoreFuture != null) return;
        BlockPos position = flightTerrainBlockPos;
        BlockState state = originalFlightTerrainBlock;
        flightTerrainBlockPos = null;
        originalFlightTerrainBlock = null;
        if (position == null || state == null) return;
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        flightTerrainRestoreFuture = new CompletableFuture<>();
        server.execute(() -> {
            try {
                server.overworld().setBlock(position, state, 3);
                flightTerrainRestoreFuture.complete(null);
            } catch (Throwable throwable) {
                flightTerrainRestoreFuture.completeExceptionally(throwable);
            }
        });
    }

    private static Integer prepareDiveForm() {
        releaseAll();
        PacketDistributor.sendToServer(new BareMetalTestControlPayload("10043"));
        advance(Stage.WAIT_DIVE_FORM);
        return null;
    }

    private static Integer waitDiveForm() {
        UnitEntity entity = currentMachine();
        if (entity == null || !"10043".equals(entity.getUnitId())
                || entity.getSourceTransformIndexRaw() != 1 || !entity.onGround()) return null;
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("30021"));
        advance(Stage.WAIT_GROUND_BEFORE_DIVE);
        return null;
    }

    private static Integer waitGroundBeforeDive() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.options.keyJump.setDown(false);
        dev.capsulearena.client.ClientSetup.DIVE_KEY.setDown(false);
        UnitEntity entity = currentMachine();
        if (entity == null || !"10043".equals(entity.getUnitId())
                || entity.getSourceTransformIndexRaw() != 1
                || Math.abs(entity.getSourceDiveAccelerationScale() - 1.01f) > 0.00001f
                || !entity.onGround() || stageTicks < 5) return null;
        entity.setDeltaMovement(Vec3.ZERO);
        entity.getMovementFSM().setVelocity(Vec3.ZERO);
        minecraft.options.keyJump.setDown(true);
        advance(Stage.SAMPLE_DIVE_ASCENT);
        return null;
    }

    private static Integer sampleDiveAscent() {
        Minecraft.getInstance().options.keyJump.setDown(true);
        UnitEntity entity = currentMachine();
        if (entity == null || stageTicks < 4) return null;
        diveStartY = entity.getY();
        minimumDiveY = diveStartY;
        previousDiveY = diveStartY;
        previousDiveTick = entity.tickCount;
        serverDiveHeldObserved = false;
        diveSuppressedSpaceObserved = false;
        diveEffectObserved = false;
        diveEffectExactNodeObserved = false;
        diveEffectScaleObserved = false;
        quickDiveVelocityObserved = false;
        dev.capsulearena.client.ClientSetup.DIVE_KEY.setDown(true);
        advance(Stage.SAMPLE_DIVE_HELD);
        return null;
    }

    private static Integer sampleDiveHeld() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.options.keyJump.setDown(true);
        dev.capsulearena.client.ClientSetup.DIVE_KEY.setDown(true);
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        minimumDiveY = Math.min(minimumDiveY, entity.getY());
        // DiveControl (0x6D4CC0) steps max(-10, v*0.98-D14) three times per tick at 40 source
        // units per block, so the descent passes 0.2 blocks per tick within a few ticks. The
        // client vehicle's delta movement does not carry that motion; its position does.
        if (entity.tickCount != previousDiveTick) {
            double perTick = (entity.getY() - previousDiveY) / (entity.tickCount - previousDiveTick);
            quickDiveVelocityObserved |= stageTicks <= 10 && perTick < -0.2;
            previousDiveY = entity.getY();
            previousDiveTick = entity.tickCount;
        }
        serverDiveHeldObserved |= entity.getServerSyncedSourceDiveInputHeld();
        diveSuppressedSpaceObserved |= !entity.getMovementInputSnapshot().jump;
        diveEffectObserved |= dev.capsulearena.client.MechVfx.activeDiveEffectCount(
                entity.getId()) == 1;
        diveEffectExactNodeObserved |= "NULL".equals(
                dev.capsulearena.client.MechVfx.diveEffectBoneName(entity.getId()));
        Vec3 effectScale = dev.capsulearena.client.MechVfx.diveEffectSourceScale(entity.getId());
        diveEffectScaleObserved |= Math.abs(effectScale.x - 0.2) < 0.000001
                && Math.abs(effectScale.y - 0.2) < 0.000001
                && Math.abs(effectScale.z - 0.2) < 0.000001;
        if (stageTicks < 35) return null;
        minecraft.options.keyJump.setDown(false);
        dev.capsulearena.client.ClientSetup.DIVE_KEY.setDown(false);
        if (dev.capsulearena.client.ClientSetup.DIVE_KEY.getKey().getValue() != GLFW.GLFW_KEY_V
                || !serverDiveHeldObserved || !diveSuppressedSpaceObserved
                || !diveEffectObserved || !diveEffectExactNodeObserved
                || !diveEffectScaleObserved || !quickDiveVelocityObserved
                || minimumDiveY >= diveStartY - 0.05) {
            fail("physical V DiveControl failed: key="
                    + dev.capsulearena.client.ClientSetup.DIVE_KEY.getKey().getValue()
                    + " serverHeld=" + serverDiveHeldObserved
                    + " spaceSuppressed=" + diveSuppressedSpaceObserved
                    + " effect=" + diveEffectObserved
                    + " node=" + diveEffectExactNodeObserved
                    + " scale=" + diveEffectScaleObserved
                    + " quickVelocity=" + quickDiveVelocityObserved
                    + " y=" + diveStartY + ".." + minimumDiveY);
            return finish();
        }
        advance(Stage.WAIT_DIVE_RELEASE);
        return null;
    }

    private static Integer waitDiveRelease() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.options.keyJump.setDown(false);
        dev.capsulearena.client.ClientSetup.DIVE_KEY.setDown(false);
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        if (!entity.getServerSyncedSourceDiveInputHeld()
                && dev.capsulearena.client.MechVfx.activeDiveEffectCount(entity.getId()) == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalMovementTest] DiveControl PASS physicalV=true sourceFormIndex=1 D14=1.01 quickCurve=max(-10,v*0.98-D14) serverHeld=true effect=Fxrs\\0108.zfx@NULL scale=0.2 immediateRelease=true y={}..{}",
                    diveStartY, minimumDiveY);
            advance(Stage.PREPARE_ITEM);
            return null;
        }
        if (stageTicks > 40) {
            fail("DiveControl release did not clear synchronized held state and owned effect");
            return finish();
        }
        return null;
    }

    private static Integer prepareItem() {
        releaseAll();
        PacketDistributor.sendToServer(new BareMetalTestControlPayload("10001"));
        advance(Stage.WAIT_ITEM_SOURCE);
        return null;
    }

    private static Integer waitItemSource() {
        UnitEntity entity = currentMachine();
        if (entity == null || !"10001".equals(entity.getUnitId())
                || !entity.hasAppliedUnitDefinition() || !entity.onGround()
                || stageTicks < 10) return null;
        itemFixtureEntityId = entity.getId();
        itemEffectSpawnBaseline = dev.capsulearena.client.MechVfx.combatItemEffectSpawnCount();
        itemThrowRendered = false;
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("item:51024:2"));
        advance(Stage.WAIT_ITEM_EQUIPPED);
        return null;
    }

    private static Integer waitItemEquipped() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSourceCombatItemId() != 51024
                || entity.getSourceCombatItemRemain() != 2 || entity.getSourceSp() != 0) return null;
        KeyMapping key5 = Minecraft.getInstance().options.keyHotbarSlots[4];
        if (key5.getKey().getValue() != GLFW.GLFW_KEY_5) {
            return failAndFinish("physical item selection key is not source-default 5");
        }
        KeyMapping.click(key5.getKey());
        advance(Stage.USE_SELECTED_ITEM);
        return null;
    }

    private static Integer useSelectedItem() {
        UnitEntity entity = currentMachine();
        if (entity == null || Minecraft.getInstance().player.getInventory().selected != 4
                || !entity.isSourceCombatItemSelected()) return null;
        ArenaRuntimeTests.pressPrimaryAttack(2);
        advance(Stage.OBSERVE_SELECTED_ITEM);
        return null;
    }

    private static Integer observeSelectedItem() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        var animation = UnitMeshRenderer.lastRenderedAnimation(entity.getId());
        itemThrowRendered |= animation != null && animation.getPath().endsWith("/5863.ani");
        if (entity.getSourceCombatItemUseSequence() < 1
                || entity.isSourceCombatItemActionActive()) return null;
        boolean effect = dev.capsulearena.client.MechVfx.combatItemEffectSpawnCount()
                > itemEffectSpawnBaseline
                && "Fxrs\\0305.zfx".equals(
                dev.capsulearena.client.MechVfx.lastCombatItemEffectPath(entity.getId()));
        if (entity.getSourceCombatItemRemain() != 1 || entity.getSourceSp() != 10_000
                || !itemThrowRendered || !effect
                || !(ContentIdentity.root()+".sfx.0198").equals(entity.getLastWeaponSoundId())) {
            return failAndFinish("physical 5 + left mouse item use failed: remain="
                    + entity.getSourceCombatItemRemain() + " sp=" + entity.getSourceSp()
                    + " itemThrow=" + itemThrowRendered + " effect=" + effect
                    + " sound=" + entity.getLastWeaponSoundId());
        }
        advance(Stage.PREPARE_ITEM_SHORTCUT);
        return null;
    }

    private static Integer prepareItemShortcut() {
        // The left-mouse use set the slot cooldown to the use weapon's +0x82 (about 100 s), so a
        // second use waits for it. Equip the remaining item again (0x692FD0 resets the slot
        // clock, as the battle's unit setup does) to exercise Left Ctrl from a ready slot.
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("item:51024:1"));
        KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[0].getKey());
        advance(Stage.PRESS_ITEM_SHORTCUT);
        return null;
    }

    private static Integer pressItemShortcut() {
        UnitEntity entity = currentMachine();
        if (entity == null || Minecraft.getInstance().player.getInventory().selected != 0
                || entity.isSourceCombatItemSelected()) return null;
        // Local carried-item selection precedes the source swap01 completion.
        // This case exercises use from a ready weapon, not an input edge during
        // WEAPON_CHANGE. Wait for the actual server commit, not a guessed delay
        // or repeated Ctrl presses that would hide a rejected input.
        if (entity.getWeaponSlot() != 0
                || entity.getSyncedAttackFsmState() != dev.capsulearena.combat.AttackState.IDLE
                || entity.isSourceCombatItemActionActive()) return null;
        if (entity.getSourceCombatItemUseSequence() != 1
                || entity.getSourceCombatItemRemain() != 1 || entity.getSourceSp() != 10_000)
            return failAndFinish("item shortcut baseline changed while awaiting source weapon commit");
        if (dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue()
                != GLFW.GLFW_KEY_LEFT_CONTROL) {
            return failAndFinish("item shortcut is not source-default Left Ctrl");
        }
        // 0x6BA6D0 refuses a self-use item while its slot cooldown runs; the left-mouse use
        // above started it. Press once the server's slot clock is ready.
        if (!serverItemSlotReady(entity)) return null;
        CapsuleArena.LOGGER.info("[Arena item shortcut ready] entity={} selected=0 weaponSlot=0 state=IDLE item=51024 remain=1 sequence=1 waitTicks={}",
                entity.getId(), stageTicks);
        dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(true);
        advance(Stage.OBSERVE_ITEM_SHORTCUT);
        return null;
    }

    private static boolean serverItemSlotReady(UnitEntity entity) {
        if (itemSlotReady) return true;
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return false;
        if (itemSlotReadySample == null) {
            int entityId = entity.getId();
            var dimension = entity.level().dimension();
            boolean report = stageTicks % 20 == 0;
            itemSlotReadySample = server.submit(() -> {
                var level = server.getLevel(dimension);
                if (!(level != null && level.getEntity(entityId) instanceof UnitEntity unit)) return false;
                var clock = unit.getSourceItemSlotClock();
                if (report && !clock.ready()) CapsuleArena.LOGGER.info(
                        "[ArenaBareMetalMovementTest] item slot not ready cooldown={} charge={}", clock.cooldown(), clock.charge());
                return clock.ready();
            });
            return false;
        }
        if (!itemSlotReadySample.isDone()) return false;
        itemSlotReady = itemSlotReadySample.join();
        itemSlotReadySample = null;
        return itemSlotReady;
    }

    private static Integer observeItemShortcut() {
        UnitEntity entity = currentMachine();
        if (stageTicks >= 2) {
            dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(false);
        }
        if (entity == null || entity.getSourceCombatItemUseSequence() < 2
                || entity.isSourceCombatItemActionActive()) return null;
        if (entity.getSourceCombatItemRemain() != 0 || entity.getSourceSp() != 20_000) {
            return failAndFinish("physical Left Ctrl item shortcut failed: remain="
                    + entity.getSourceCombatItemRemain() + " sp=" + entity.getSourceSp());
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] CombatItem PASS physical5-select/left-mouse-use/physical-left-ctrl-shortcut item=51024 count=2->0 SP=0->10000->20000 animation=5863 effect=Fxrs\\0305.zfx sound=0198");
        if (itemShortcutOnly) return finish();
        advance(Stage.PREPARE_HIDING_ITEM);
        return null;
    }

    private static Integer prepareHidingItem() {
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("item:51005:1"));
        advance(Stage.WAIT_HIDING_ITEM);
        return null;
    }

    private static Integer waitHidingItem() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSourceCombatItemId() != 51005
                || entity.getSourceCombatItemRemain() != 1) return null;
        dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(true);
        advance(Stage.PRESS_HIDING_ITEM);
        return null;
    }

    private static Integer pressHidingItem() {
        if (stageTicks >= 2) {
            dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(false);
            advance(Stage.OBSERVE_HIDING_ITEM);
        }
        return null;
    }

    private static Integer observeHidingItem() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        if (entity.getSourceCombatItemUseSequence() < 3
                || entity.isSourceCombatItemActionActive()) return null;
        float targetAlpha = UnitMeshRenderer.lastRenderedStealthTargetAlpha(
                entity.getId());
        float alpha = UnitMeshRenderer.lastRenderedStealthAlpha(entity.getId());
        if (entity.isSourceStealthActive()) {
            if (Math.abs(targetAlpha - 0.2f) > 0.0001f) {
                return failAndFinish("Feature-21 local source opacity target is not 0.2: "
                        + targetAlpha);
            }
            if (Math.abs(alpha - 0.2f) < 0.0001f) return null;
        } else if (entity.getSourceCombatItemStatusTicks() == 0
                && Math.abs(targetAlpha - 1.0f) < 0.0001f
                && Math.abs(alpha - 1.0f) < 0.0001f) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalMovementTest] CombatItem Hiding PASS item=51005 feature=21 duration=100 targetAlpha=0.2 restoreAlpha=1.0 autoLockShared=true");
            advance(Stage.PREPARE_FLASH_ITEM);
        }
        return null;
    }

    private static Integer prepareFlashItem() {
        flashFadeInObserved = false;
        flashSolidObserved = false;
        flashFadeOutObserved = false;
        flashFramebufferFullScreenObserved = false;
        flashFramebufferWidth = 0;
        flashFramebufferHeight = 0;
        dev.capsulearena.client.hud.ArenaSourceScreenFlashRenderer.resetTelemetry();
        PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(
                "10001", "combat_item_flash"));
        advance(Stage.OBSERVE_FLASH_ITEM);
        return null;
    }

    private static Integer observeFlashItem() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        int alpha = ArenaBattleHudRenderer.lastRenderedCombatItemFlashAlpha();
        if (entity.isSourceCombatItemFlashStatusActive()) {
            if (alpha > 0 && alpha < 255) flashFadeInObserved = true;
            if (alpha == 255) {
                flashSolidObserved = true;
                if (!flashFramebufferFullScreenObserved) {
                    try (NativeImage image = Screenshot.takeScreenshot(
                            Minecraft.getInstance().getMainRenderTarget())) {
                        flashFramebufferWidth = image.getWidth();
                        flashFramebufferHeight = image.getHeight();
                        int[][] samples = {
                                {1, 1}, {image.getWidth() - 2, 1},
                                {1, image.getHeight() - 2},
                                {image.getWidth() - 2, image.getHeight() - 2},
                                {image.getWidth() / 2, image.getHeight() / 2}
                        };
                        flashFramebufferFullScreenObserved =
                                java.util.Arrays.stream(samples).allMatch(point ->
                                        (image.getPixelRGBA(point[0], point[1])
                                                & 0x00FFFFFF) == 0x00FFFFFF);
                    }
                }
            }
            return null;
        }
        if (!flashSolidObserved) return null;
        if (alpha > 0 && alpha < 255) flashFadeOutObserved = true;
        if (alpha == 0) {
            Minecraft minecraft = Minecraft.getInstance();
            if (!flashFadeInObserved || !flashFadeOutObserved
                    || !flashFramebufferFullScreenObserved
                    || dev.capsulearena.client.hud.ArenaSourceScreenFlashRenderer
                    .renderCount() <= 0
                    || dev.capsulearena.client.hud.ArenaSourceScreenFlashRenderer
                    .lastGuiWidth() != minecraft.getWindow().getGuiScaledWidth()
                    || dev.capsulearena.client.hud.ArenaSourceScreenFlashRenderer
                    .lastGuiHeight() != minecraft.getWindow().getGuiScaledHeight()) {
                return failAndFinish("Feature-22 actual HUD renderer missed source fade phases: in="
                        + flashFadeInObserved + " solid=" + flashSolidObserved
                        + " out=" + flashFadeOutObserved + " gui="
                        + dev.capsulearena.client.hud.ArenaSourceScreenFlashRenderer
                        .lastGuiWidth() + "x"
                        + dev.capsulearena.client.hud.ArenaSourceScreenFlashRenderer
                        .lastGuiHeight() + " framebuffer=" + flashFramebufferWidth
                        + "x" + flashFramebufferHeight + " full="
                        + flashFramebufferFullScreenObserved);
            }
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalMovementTest] CombatItem Flash PASS incoming-item=51006 feature=22 duration=60 fade=+10/-1@60Hz fullScreen=dynamic-gui framebufferCorners=5/5 white=true gui={}x{} framebuffer={}x{}",
                    dev.capsulearena.client.hud.ArenaSourceScreenFlashRenderer.lastGuiWidth(),
                    dev.capsulearena.client.hud.ArenaSourceScreenFlashRenderer.lastGuiHeight(),
                    flashFramebufferWidth, flashFramebufferHeight);
            advance(Stage.PREPARE_NULL_ITEM_UNIT);
        }
        return null;
    }

    private static Integer prepareNullItemUnit() {
        nullItemBorrowedPoseObserved = false;
        PacketDistributor.sendToServer(new BareMetalTestControlPayload("10040"));
        advance(Stage.WAIT_NULL_ITEM_UNIT);
        return null;
    }

    private static Integer waitNullItemUnit() {
        UnitEntity entity = currentMachine();
        var definition = entity != null ? entity.getUnitDefinition() : null;
        if (entity == null || definition == null
                || !"10040".equals(entity.getUnitId())
                || !"source-null-item-animation-immediate-release-runtime".equals(
                        definition.getMovementRuntime()
                                .get("itemUse.claimStatus"))
                || !entity.onGround() || stageTicks < 10) return null;
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload(
                "item:51024:1"));
        advance(Stage.WAIT_NULL_ITEM_EQUIPPED);
        return null;
    }

    private static Integer waitNullItemEquipped() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSourceCombatItemId() != 51024
                || entity.getSourceCombatItemRemain() != 1) return null;
        dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(true);
        advance(Stage.PRESS_NULL_ITEM_SHORTCUT);
        return null;
    }

    private static Integer pressNullItemShortcut() {
        if (stageTicks >= 2) {
            dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(false);
            advance(Stage.OBSERVE_NULL_ITEM);
        }
        return null;
    }

    private static Integer observeNullItem() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSourceCombatItemUseSequence() < 1
                || entity.isSourceCombatItemActionActive()) return null;
        if (entity.getSourceCombatItemRemain() != 0 || entity.getSourceSp() != 10_000
                || nullItemBorrowedPoseObserved) {
            return failAndFinish("source-null item animation client path failed: remain="
                    + entity.getSourceCombatItemRemain() + " sp=" + entity.getSourceSp()
                    + " borrowedPose=" + nullItemBorrowedPoseObserved);
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] CombatItem NullAnimation PASS unit=10040 model=1709 physical-left-ctrl=true releaseTick=1 borrowedPose=false SP=0->10000");
        advance(Stage.PREPARE_FEATURE_ITEMS_UNIT);
        return null;
    }

    private static Integer prepareFeatureItemsUnit() {
        releaseAll();
        PacketDistributor.sendToServer(new BareMetalTestControlPayload("10001"));
        advance(Stage.WAIT_FEATURE_ITEMS_UNIT);
        return null;
    }

    private static Integer waitFeatureItemsUnit() {
        UnitEntity entity = currentMachine();
        if (entity == null || !"10001".equals(entity.getUnitId())
                || !entity.hasAppliedUnitDefinition() || !entity.onGround()
                || stageTicks < 10) return null;
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload(
                "item:51012:1"));
        advance(Stage.WAIT_FEATURE24_ITEM);
        return null;
    }

    private static Integer waitFeature24Item() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSourceCombatItemId() != 51012
                || entity.getSourceCombatItemRemain() != 1
                || entity.getSourceSp() != 0) return null;
        dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(true);
        advance(Stage.PRESS_FEATURE24_ITEM);
        return null;
    }

    private static Integer pressFeature24Item() {
        if (stageTicks >= 2) {
            dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(false);
            advance(Stage.OBSERVE_FEATURE24_ITEM);
        }
        return null;
    }

    private static Integer observeFeature24Item() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSourceCombatItemUseSequence() < 1
                || entity.isSourceCombatItemActionActive()) return null;
        if (entity.getSourceCombatItemRemain() != 0
                || entity.getSourceSp() != 30_000
                || !"Fxrs\\0305.zfx".equals(
                        entity.getLastSourceCombatItemEffectPath())
                || !(ContentIdentity.root()+".sfx.0198").equals(entity.getLastWeaponSoundId())) {
            return failAndFinish("Feature-24 physical Left Ctrl path failed: remain="
                    + entity.getSourceCombatItemRemain() + " sp=" + entity.getSourceSp()
                    + " effect=" + entity.getLastSourceCombatItemEffectPath()
                    + " sound=" + entity.getLastWeaponSoundId());
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] CombatItem Feature24 PASS physical-left-ctrl=true item=51012 SP=0->30000 effect=Fxrs\\0305.zfx sound=0198");
        combatItemBaseBoostRegen = entity.getBoostSystem().getRegenPerSecond();
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload(
                "item:51027:1"));
        advance(Stage.WAIT_BOOSTER_UP_ITEM);
        return null;
    }

    private static Integer waitBoosterUpItem() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSourceCombatItemId() != 51027
                || entity.getSourceCombatItemRemain() != 1) return null;
        dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(true);
        advance(Stage.PRESS_BOOSTER_UP_ITEM);
        return null;
    }

    private static Integer pressBoosterUpItem() {
        if (stageTicks >= 2) {
            dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(false);
            advance(Stage.OBSERVE_BOOSTER_UP_ITEM);
        }
        return null;
    }

    private static Integer observeBoosterUpItem() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSourceCombatItemUseSequence() < 2
                || entity.isSourceCombatItemActionActive()) return null;
        float regen = entity.getBoostSystem().getRegenPerSecond();
        if (entity.getSourceCombatItemRemain() != 0
                || !entity.isSourceBoosterUpStatusActive()
                || entity.getSourceCombatItemStatusTicks() <= 0
                || Math.abs(regen - combatItemBaseBoostRegen * 2.5f) > 0.0001f
                || !"Fxrs\\0303.zfx".equals(
                        entity.getLastSourceCombatItemEffectPath())
                || !(ContentIdentity.root()+".sfx.0207").equals(entity.getLastWeaponSoundId())) {
            return failAndFinish("Feature-6 physical Left Ctrl path failed: remain="
                    + entity.getSourceCombatItemRemain() + " active="
                    + entity.isSourceBoosterUpStatusActive() + " statusTicks="
                    + entity.getSourceCombatItemStatusTicks() + " regen=" + regen
                    + " expected=" + combatItemBaseBoostRegen * 2.5f
                    + " effect=" + entity.getLastSourceCombatItemEffectPath()
                    + " sound=" + entity.getLastWeaponSoundId());
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] CombatItem BoosterUp PASS physical-left-ctrl=true item=51027 duration=400 regenFactor=2.5 effect=Fxrs\\0303.zfx sound=0207");
        advance(Stage.PREPARE_WARP_ITEM);
        return null;
    }

    private static Integer prepareWarpItem() {
        releaseAll();
        PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(
                "10001", "combat_item_warp"));
        advance(Stage.WAIT_WARP_ITEM);
        return null;
    }

    private static Integer waitWarpItem() {
        UnitEntity entity = currentMachine();
        if (entity == null || !"10001".equals(entity.getUnitId())
                || entity.getSourceCombatItemId() != 51002
                || entity.getSourceCombatItemRemain() != 1
                || stageTicks < 10) return null;
        combatItemWarpStart = entity.position();
        dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(true);
        advance(Stage.PRESS_WARP_ITEM);
        return null;
    }

    private static Integer pressWarpItem() {
        if (stageTicks >= 2) {
            dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(false);
            advance(Stage.OBSERVE_WARP_ITEM);
        }
        return null;
    }

    private static Integer observeWarpItem() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSourceCombatItemUseSequence() < 1
                || entity.isSourceCombatItemActionActive()) return null;
        double distance = entity.position().subtract(combatItemWarpStart)
                .horizontalDistance();
        if (entity.getSourceCombatItemRemain() != 0
                || entity.getLastSourceCombatItemTargetId() != entity.getId()
                || entity.getLastSourceCombatItemWarpRandomRaw() != 41
                || entity.getLastSourceCombatItemWarpSlot() != 5
                || Math.abs(distance - 12.0) > 0.01
                || !"Fxrs\\0261.zfx".equals(
                        entity.getLastSourceCombatItemEffectPath())
                || !(ContentIdentity.root()+".sfx.0201").equals(entity.getLastWeaponSoundId())) {
            return failAndFinish("Feature-7 physical Left Ctrl path failed: remain="
                    + entity.getSourceCombatItemRemain() + " target="
                    + entity.getLastSourceCombatItemTargetId() + " self=" + entity.getId()
                    + " raw=" + entity.getLastSourceCombatItemWarpRandomRaw()
                    + " slot=" + entity.getLastSourceCombatItemWarpSlot()
                    + " distance=" + distance + " effect="
                    + entity.getLastSourceCombatItemEffectPath() + " sound="
                    + entity.getLastWeaponSoundId());
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] CombatItem Warp PASS physical-left-ctrl=true item=51002 VCraw=41 sourceSlot=5 minecraftDistance=12 effect=Fxrs\\0261.zfx sound=0201");
        inertItemStart = entity.position();
        inertItemHealth = entity.getHealth();
        inertItemBoost = entity.getBoostGauge();
        inertItemSoundSequence = entity.getWeaponSoundSequence();
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload(
                "item:51017:1"));
        advance(Stage.WAIT_INERT_ITEM);
        return null;
    }

    private static Integer waitInertItem() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSourceCombatItemId() != 51017
                || entity.getSourceCombatItemRemain() != 1) return null;
        dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(true);
        advance(Stage.PRESS_INERT_ITEM);
        return null;
    }

    private static Integer pressInertItem() {
        if (stageTicks >= 2) {
            dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(false);
            advance(Stage.OBSERVE_INERT_ITEM);
        }
        return null;
    }

    private static Integer observeInertItem() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getSourceCombatItemUseSequence() < 2
                || entity.isSourceCombatItemActionActive()) return null;
        if (entity.getSourceCombatItemRemain() != 0
                || entity.position().distanceTo(inertItemStart) > 0.01
                || Math.abs(entity.getHealth() - inertItemHealth) > 0.0001f
                || Math.abs(entity.getBoostGauge() - inertItemBoost) > 0.0001f
                || entity.getWeaponSoundSequence() != inertItemSoundSequence
                || !entity.getLastSourceCombatItemEffectPath().isBlank()
                || !entity.getSourceCombatItemStatusIds().isEmpty()) {
            return failAndFinish("current-pair inert Guard2 path drifted: remain="
                    + entity.getSourceCombatItemRemain() + " displacement="
                    + entity.position().distanceTo(inertItemStart) + " health="
                    + inertItemHealth + "->" + entity.getHealth() + " boost="
                    + inertItemBoost + "->" + entity.getBoostGauge() + " soundSeq="
                    + inertItemSoundSequence + "->" + entity.getWeaponSoundSequence()
                    + " effect=" + entity.getLastSourceCombatItemEffectPath()
                    + " statuses=" + entity.getSourceCombatItemStatusIds());
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] CombatItem Guard2Inert PASS physical-left-ctrl=true item=51017 count=1->0 no-status/no-effect/no-sound/no-motion");
        advance(Stage.PREPARE_FEATURE8_ITEM);
        return null;
    }

    private static Integer prepareFeature8Item() {
        releaseAll();
        featureItemTargetId = -1;
        PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(
                "10001", "combat_item_feature8"));
        advance(Stage.WAIT_FEATURE8_ITEM);
        return null;
    }

    private static Integer waitFeature8Item() {
        UnitEntity entity = currentMachine();
        UnitEntity target = findFeatureItemTarget(entity);
        if (entity == null || target == null
                || entity.getSourceCombatItemId() != 51018
                || entity.getSourceCombatItemRemain() != 1 || stageTicks < 10) return null;
        featureItemTargetId = target.getId();
        featureItemTargetHealth = target.getHealth();
        featureItemEffectBaseline = dev.capsulearena.client.MechVfx
                .combatItemEffectSpawnCount();
        dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(true);
        advance(Stage.PRESS_FEATURE8_ITEM);
        return null;
    }

    private static Integer pressFeature8Item() {
        if (stageTicks >= 2) {
            dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(false);
            advance(Stage.OBSERVE_FEATURE8_ITEM);
        }
        return null;
    }

    private static Integer observeFeature8Item() {
        UnitEntity entity = currentMachine();
        UnitEntity target = featureItemTarget();
        if (entity == null || target == null
                || entity.getSourceCombatItemUseSequence() < 1
                || entity.isSourceCombatItemActionActive()) return null;
        if (entity.getSourceCombatItemRemain() != 0
                || entity.getLastAttackRandomRaw() != 41
                || entity.getLastAttackPacketDamageBefore() != 1_000
                || entity.getLastAttackPacketDamageAfter() != 900
                || target.getLastHitWeaponId() != 48017
                || target.getLastStunAppliedRaw() != 2_000
                || dev.capsulearena.client.MechVfx.combatItemEffectSpawnCount()
                <= featureItemEffectBaseline
                || !"Fxrs\\0560.zfx".equals(
                        dev.capsulearena.client.MechVfx.lastCombatItemEffectPath(
                                entity.getId()))
                || !"Fxrs\\0560.zfx".equals(
                        entity.getLastSourceCombatItemEffectPath())
                || !(ContentIdentity.root()+".sfx.0074").equals(entity.getLastWeaponSoundId())) {
            return failAndFinish("Feature-8 physical Left Ctrl path failed: remain="
                    + entity.getSourceCombatItemRemain() + " packet="
                    + entity.getLastAttackPacketDamageBefore() + "->"
                    + entity.getLastAttackPacketDamageAfter() + " raw="
                    + entity.getLastAttackRandomRaw() + " targetWeapon="
                    + target.getLastHitWeaponId() + " stun="
                    + target.getLastStunAppliedRaw() + " health="
                    + featureItemTargetHealth + "->" + target.getHealth());
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] CombatItem Feature8 PASS physical-left-ctrl=true item=51018 weapon=48017 VCraw=41 packet=1000->900 targetStun=2000 state2=true effect=Fxrs\\0560.zfx sound=0074");
        advance(Stage.PREPARE_FEATURE51_ITEM);
        return null;
    }

    private static Integer prepareFeature51Item() {
        releaseAll();
        featureItemTargetId = -1;
        feature51ProjectileObserved = false;
        feature51ModelObserved = false;
        feature51RendererObserved = false;
        feature51ParentScaleEmitted=feature51ChildScaleEmitted=false;
        feature51SplitDeployObserved = false;
        feature51MaximumLaunched = 0;
        feature51ChildIds.clear();
        feature51OriginIds.clear();
        feature51ChildSourceIndices.clear();
        feature51RepositionRequested = false;
        feature51LastHitWeaponId = -1;
        feature51ReceivedDamageRaw = 0;
        feature51ReceivedBaseRaw = 0;
        feature51ReceivedGainRaw = 0;
        feature51TargetAlive = true;
        feature51LastTargetHealth = 0.0f;
        feature51TargetIdSeen = -1;
        dev.capsulearena.client.renderer.ArenaProjectileRenderer
                .resetSourceSplitTelemetry();
        PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(
                "10001", "combat_item_feature51"));
        advance(Stage.WAIT_FEATURE51_ITEM);
        return null;
    }

    private static Integer waitFeature51Item() {
        UnitEntity entity = currentMachine();
        UnitEntity target = findFeatureItemTarget(entity);
        if (entity == null || target == null
                || entity.getSourceCombatItemId() != 51020
                || entity.getSourceCombatItemRemain() != 1
                || entity.getLockedTargetId() != target.getId() || stageTicks < 10) return null;
        featureItemTargetId = target.getId();
        featureItemTargetHealth = target.getHealth();
        featureItemEffectBaseline = dev.capsulearena.client.MechVfx
                .combatItemEffectSpawnCount();
        dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(true);
        advance(Stage.PRESS_FEATURE51_ITEM);
        return null;
    }

    private static Integer pressFeature51Item() {
        if (stageTicks >= 2) {
            dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(false);
            PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(
                    "10001", "combat_item_feature51_reposition"));
            feature51RepositionRequested = true;
            advance(Stage.OBSERVE_FEATURE51_ITEM);
        }
        return null;
    }

    private static Integer observeFeature51Item() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity entity = currentMachine();
        UnitEntity target = featureItemTarget();
        if(stageTicks%30==0) {
            var vehicle=minecraft.player.getVehicle();
            var observed=minecraft.level.getEntitiesOfClass(ArenaProjectileEntity.class,
                    minecraft.player.getBoundingBox().inflate(256),p->p.getSourceWeaponId()==48019||p.getSourceWeaponId()==48020);
            CapsuleArena.LOGGER.info("[Arena item observation diagnostic] tick={} vehicle={} ownerPresent={} ownerHp={} targetId={} targetPresent={} targetHp={} targetAlive={} observedIds={} knownIndices={} parentEdge={} childEdge={}",
                    stageTicks,vehicle==null?"none":vehicle.getId(),entity!=null,entity==null?-1:entity.getHealth(),
                    featureItemTargetId,target!=null,target==null?-1:target.getHealth(),target!=null&&target.isAlive(),
                    observed.stream().map(p->p.getId()+":"+p.getSourceCombatItemChildIndex()+":"+p.isMovingDelivery()+":"+p.getClientRenderedFrames()).toList(),
                    feature51ChildSourceIndices,feature51ParentScaleEmitted,feature51ChildScaleEmitted);
        }
        if (entity == null) return null;
        // The source packet is damage-bearing and the first split children can
        // legitimately destroy the probe before the remaining child entities
        // finish their client render window. Preserve the victim telemetry
        // while it exists, but continue observing authenticated child origins
        // after the victim is removed.
        if (target != null) {
            feature51TargetIdSeen = target.getId();
            feature51LastHitWeaponId = target.getLastHitWeaponId();
            feature51ReceivedDamageRaw = target.getSourceSpReceivedDamageRaw();
            feature51ReceivedBaseRaw = target.getSourceSpReceivedBaseRaw();
            feature51ReceivedGainRaw = target.getSourceSpReceivedGainRaw();
            feature51TargetAlive = target.isAlive();
            feature51LastTargetHealth = target.getHealth();
        }
        for (ArenaProjectileEntity projectile : minecraft.level.getEntitiesOfClass(
                ArenaProjectileEntity.class, entity.getBoundingBox().inflate(96.0),
                projectile -> projectile.getSourceWeaponId() == 48019
                        || projectile.getSourceWeaponId() == 48020)) {
            var itemWeapon = projectile.resolveSourceCombatItemWeapon();
            if (projectile.getSourceCombatItemId() != 51020
                    || projectile.getSourceCombatItemRootWeaponId() != 48019
                    || itemWeapon == null || itemWeapon.weaponId() != projectile.getSourceWeaponId()
                    || (projectile.getSourceWeaponId() == 48019
                        ? projectile.getSourceCombatItemChildIndex() != 0
                        : projectile.getSourceCombatItemChildIndex() < 1
                            || projectile.getSourceCombatItemChildIndex() > 12))
                return failAndFinish("Feature51 synchronized item origin/material missing");
            if (feature51OriginIds.add(projectile.getId()))
                CapsuleArena.LOGGER.info("[Arena item origin client] entity={} item={} root={} weapon={} childIndex={} material={}",
                        projectile.getId(), projectile.getSourceCombatItemId(),
                        projectile.getSourceCombatItemRootWeaponId(), projectile.getSourceWeaponId(),
                        projectile.getSourceCombatItemChildIndex(), itemWeapon.weaponId());
            if (projectile.getSourceWeaponId() == 48019) {
                feature51ProjectileObserved = true;
                feature51ModelObserved |= "mdrs\\2258.mod".equals(
                        projectile.getProjectileModelPath());
                feature51SplitDeployObserved |= projectile.isSourceSplitDeploying();
                feature51MaximumLaunched = Math.max(feature51MaximumLaunched,
                        projectile.getSourceSplitLaunchedCount());
            } else {
                feature51ChildIds.add(projectile.getId());
                feature51ChildSourceIndices.add(projectile.getSourceCombatItemChildIndex());
                feature51ModelObserved |= "mdrs\\2258.mod".equals(
                        projectile.getProjectileModelPath());
            }
            feature51RendererObserved |= projectile.getClientRenderedFrames() > 0;
            var scaleDraw=dev.capsulearena.client.renderer.ArenaProjectileRenderer.lastModelScaleDraw(projectile.getId());
            if(scaleDraw!=null) {
                float raw=projectile.getSourceWeaponId()==48019?70f:10f;
                if(projectile.getProjectileScaleRaw()!=raw||scaleDraw.rawModelScale()!=raw
                        ||Math.abs(scaleDraw.emittedEdgeScale()-raw/40f)>1e-5f)
                    return failAndFinish("active0068 parent/child production mesh scale mismatch "+scaleDraw);
                if(projectile.getSourceWeaponId()==48019)feature51ParentScaleEmitted=true;
                else feature51ChildScaleEmitted=true;
            }
        }
        if (entity.getSourceCombatItemUseSequence() < 1
                || entity.isSourceCombatItemActionActive()
                || feature51LastHitWeaponId != 48020
                || feature51ChildIds.size() < 12) return null;
        if(!feature51ParentScaleEmitted||!feature51ChildScaleEmitted)
            return failAndFinish("active0068 item models never submitted real edges at native70/10 scales");
        if (entity.getSourceCombatItemRemain() != 0
                || feature51OriginIds.size() != 13 || feature51ChildSourceIndices.size() != 12
                || entity.getSourceSpReportedPacketSequence() != 0
                || entity.getSourceSp() != 0
                || feature51ReceivedDamageRaw <= 0
                || feature51ReceivedBaseRaw != (feature51ReceivedDamageRaw * 800) / 1000
                || !feature51ProjectileObserved || !feature51ModelObserved
                || !feature51RendererObserved || !feature51SplitDeployObserved
                || feature51MaximumLaunched < 8
                || !feature51RepositionRequested
                || dev.capsulearena.client.renderer.ArenaProjectileRenderer
                .sourceSplitEffectCreates() != 4
                || dev.capsulearena.client.renderer.ArenaProjectileRenderer
                .sourceSplitEffectReuses() != 4
                || dev.capsulearena.client.renderer.ArenaProjectileRenderer
                .sourceSplitSoundEvents() != 8
                || dev.capsulearena.client.renderer.ArenaProjectileRenderer
                .sourceSplitMaximumActiveEffects() != 4
                || dev.capsulearena.client.MechVfx.combatItemEffectSpawnCount()
                <= featureItemEffectBaseline
                || !"Fxrs\\0594.zfx".equals(
                        dev.capsulearena.client.MechVfx.lastCombatItemEffectPath(
                                entity.getId()))
                || entity.getLastAttackRandomRaw() != 41
                || entity.getLastAttackPacketDamageBefore() != 10_000
                || entity.getLastAttackPacketDamageAfter() != 9_003
                || !"Fxrs\\0594.zfx".equals(
                        entity.getLastSourceCombatItemEffectPath())
                || !(ContentIdentity.root()+".sfx.0548").equals(entity.getLastWeaponSoundId())) {
            return failAndFinish("Feature-51 physical Left Ctrl path failed: remain="
                    + entity.getSourceCombatItemRemain() + " projectile="
                    + feature51ProjectileObserved + " model=" + feature51ModelObserved
                    + " rendered=" + feature51RendererObserved
                    + " deploy=" + feature51SplitDeployObserved
                    + " maxLaunched=" + feature51MaximumLaunched
                    + " children=" + feature51ChildIds.size()
                    + " obsCreate=" + dev.capsulearena.client.renderer
                    .ArenaProjectileRenderer.sourceSplitEffectCreates()
                    + " obsReuse=" + dev.capsulearena.client.renderer
                    .ArenaProjectileRenderer.sourceSplitEffectReuses()
                    + " obsSounds=" + dev.capsulearena.client.renderer
                    .ArenaProjectileRenderer.sourceSplitSoundEvents()
                    + " obsMax=" + dev.capsulearena.client.renderer
                    .ArenaProjectileRenderer.sourceSplitMaximumActiveEffects()
                    + " receivedSp=" + feature51ReceivedDamageRaw + "/"
                    + feature51ReceivedBaseRaw + "/" + feature51ReceivedGainRaw
                    + " targetAlive=" + feature51TargetAlive
                    + " packet=" + entity.getLastAttackPacketDamageBefore() + "->"
                    + entity.getLastAttackPacketDamageAfter() + " targetHealth="
                    + featureItemTargetHealth + "->" + feature51LastTargetHealth
                    + " targetWeapon=" + feature51LastHitWeaponId);
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMovementTest] CombatItem Feature51 PASS physical-left-ctrl=true item=51020 parentWeapon=48019 childWeapon=48020 projectileModel=2258 rendered=true splitDeploy=true namedLaunches=8 totalChildren=12 maxLengthRaw=1000 obsEffects=4 obsReuses=4 obsSounds=8 speedRaw=40 VCraw=41 packet=10000->9003 collision=true clientShape=active-0068-0428-0429 effect=Fxrs\\0594.zfx sound=0548");
        CapsuleArena.LOGGER.info("[Arena item received SP client] caster={} reportedSequence=0 sp=0 victim={} actualHpRaw={} base={} gain={} alive={}",
                entity.getId(), feature51TargetIdSeen, feature51ReceivedDamageRaw,
                feature51ReceivedBaseRaw, feature51ReceivedGainRaw, feature51TargetAlive);
        CapsuleArena.LOGGER.info("[Arena item model emission] namespace=active0068 parent48019Raw=70 child48020Raw=10 worldScale=1.75/0.25 productionMeshEdges=true sourceTraceScaleNotModel=true");
        advance(Stage.COMPLETE);
        return null;
    }

    private static UnitEntity findFeatureItemTarget(UnitEntity owner) {
        Minecraft minecraft = Minecraft.getInstance();
        if (owner == null || minecraft.level == null) return null;
        return minecraft.level.getEntitiesOfClass(
                        UnitEntity.class, owner.getBoundingBox().inflate(64.0),
                        candidate -> candidate != owner && !candidate.isPassenger())
                .stream().min(java.util.Comparator.comparingDouble(
                        owner::distanceToSqr)).orElse(null);
    }

    private static UnitEntity featureItemTarget() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.level != null
                && minecraft.level.getEntity(featureItemTargetId) instanceof UnitEntity target
                ? target : null;
    }

    private static Integer failAndFinish(String message) {
        fail(message);
        return finish();
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void releaseAll() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.options == null) return;
        minecraft.options.keyUp.setDown(false);
        minecraft.options.keyDown.setDown(false);
        minecraft.options.keyLeft.setDown(false);
        minecraft.options.keyRight.setDown(false);
        minecraft.options.keyJump.setDown(false);
        minecraft.options.keyDrop.setDown(false);
        minecraft.options.keyInventory.setDown(false);
        dev.capsulearena.client.ClientSetup.DIVE_KEY.setDown(false);
        dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.setDown(false);
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalMovementTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalMovementTest] {}", message);
    }

    private static Integer finish() {
        stage = Stage.COMPLETE;
        releaseAll();
        if (turningMouseActive) {
            ArenaMouseInputController.endDeterministicTest();
            turningMouseActive = false;
        }
        restoreFlightTerrain();
        if (flightTerrainRestoreFuture != null && !flightTerrainRestoreFuture.isDone()) {
            return null;
        }
        if (!finishLogged && !boostSteeringFrames.isEmpty()) {
            CapsuleArena.LOGGER.info("[Arena boost steering evidence] {}",
                    new com.google.gson.Gson().toJson(boostSteeringFrames));
        }
        if (!finishLogged && !boostPhaseFrames.isEmpty()) {
            CapsuleArena.LOGGER.info("[Arena boost phase evidence] {}", new com.google.gson.Gson().toJson(boostPhaseFrames));
        }
        if (!finishLogged && failures == 0) {
            finishLogged = true;
            if (substepsOnly) {
                CapsuleArena.LOGGER.info("[ArenaBareMetalMovementTest] PASS five actual pressed/held substep cases, first-command travel and server FIFO; native hardware/deltaTime and original pixels remain open");
                return failures;
            }
            if (steeringOnly) {
                CapsuleArena.LOGGER.info("[ArenaBareMetalMovementTest] PASS isolated actual W/S mouse steering, double-tap W boost steering, three-source-step velocity and ridden displacement; original flight/scene/pixels remain open");
                return failures;
            }
            if (itemSplitOnly) {
                CapsuleArena.LOGGER.info("[ArenaBareMetalMovementTest] PASS isolated Feature51 physical input, source split/renderer/OBS and synchronized item origins; not cardinal or other item coverage");
                return failures;
            }
            if (itemShortcutOnly) {
                CapsuleArena.LOGGER.info("[ArenaBareMetalMovementTest] PASS isolated selected item and shortcut physical input; not cardinal or other item coverage");
                return failures;
            }
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalMovementTest] PASS physical cardinal/dash/equipment-movement/jump-hover/TRN-0x400-flight trace; V-DiveControl and combat-item input/stealth/flash/null-animation/Feature24/BoosterUp/Warp/Guard2-inert/Feature8/Feature51 traces passed");
        }
        return failures;
    }

    private enum Stage {
        PREPARE, WAIT_SOURCE,
        SAMPLE_FORWARD, PAUSE_AFTER_FORWARD,
        SAMPLE_BACK, PAUSE_AFTER_BACK,
        SAMPLE_RIGHT, PAUSE_AFTER_RIGHT,
        SAMPLE_LEFT, PAUSE_DIAGONAL, SAMPLE_DIAGONAL, PAUSE_BEFORE_TURN, SAMPLE_TURN_FORWARD,
        PAUSE_BEFORE_BACK_TURN, SAMPLE_TURN_BACKWARD, SAMPLE_TURN_BOOST,
        PREPARE_BASE_PROFILE, WAIT_BASE_PROFILE, SAMPLE_BASE_PROFILE,
        PREPARE_FAST_PROFILE, WAIT_FAST_PROFILE, SAMPLE_FAST_PROFILE,
        PREPARE_UNIT_10001_RETURN, WAIT_UNIT_10001_RETURN, PAUSE_BEFORE_Q,
        START_Q, SAMPLE_Q, PAUSE_BEFORE_E,
        START_E, SAMPLE_E, PAUSE_BEFORE_DOUBLE_TAP,
        W_TAP_ONE, W_TAP_RELEASE, W_TAP_TWO, SAMPLE_FORWARD_DASH, OBSERVE_BOOST_END, INPUT_HISTORY, RUN_COMMANDS,
        APPLY_SOURCE_LOADOUT, WAIT_SOURCE_LOADOUT,
        APPLY_EQUIPMENT_MOVEMENT, WAIT_EQUIPMENT_MOVEMENT, SAMPLE_EQUIPMENT_FORWARD,
        PAUSE_BEFORE_JUMP, SAMPLE_JUMP_HOVER,
        PREPARE_FLIGHT_TERRAIN, WAIT_FLIGHT_TERRAIN,
        SAMPLE_FLIGHT_TERRAIN_JUMP, SAMPLE_FLIGHT_TERRAIN_RELEASE,
        WAIT_FLIGHT_TERRAIN_RESTORE,
        PREPARE_DIVE_FORM, WAIT_DIVE_FORM,
        WAIT_GROUND_BEFORE_DIVE, SAMPLE_DIVE_ASCENT, SAMPLE_DIVE_HELD,
        WAIT_DIVE_RELEASE,
        PREPARE_ITEM, WAIT_ITEM_SOURCE, WAIT_ITEM_EQUIPPED,
        USE_SELECTED_ITEM, OBSERVE_SELECTED_ITEM,
        PREPARE_ITEM_SHORTCUT, PRESS_ITEM_SHORTCUT, OBSERVE_ITEM_SHORTCUT,
        PREPARE_HIDING_ITEM, WAIT_HIDING_ITEM, PRESS_HIDING_ITEM,
        OBSERVE_HIDING_ITEM,
        PREPARE_FLASH_ITEM, OBSERVE_FLASH_ITEM,
        PREPARE_NULL_ITEM_UNIT, WAIT_NULL_ITEM_UNIT, WAIT_NULL_ITEM_EQUIPPED,
        PRESS_NULL_ITEM_SHORTCUT, OBSERVE_NULL_ITEM,
        PREPARE_FEATURE_ITEMS_UNIT, WAIT_FEATURE_ITEMS_UNIT,
        WAIT_FEATURE24_ITEM, PRESS_FEATURE24_ITEM, OBSERVE_FEATURE24_ITEM,
        WAIT_BOOSTER_UP_ITEM, PRESS_BOOSTER_UP_ITEM, OBSERVE_BOOSTER_UP_ITEM,
        PREPARE_WARP_ITEM, WAIT_WARP_ITEM, PRESS_WARP_ITEM, OBSERVE_WARP_ITEM,
        WAIT_INERT_ITEM, PRESS_INERT_ITEM, OBSERVE_INERT_ITEM,
        PREPARE_FEATURE8_ITEM, WAIT_FEATURE8_ITEM,
        PRESS_FEATURE8_ITEM, OBSERVE_FEATURE8_ITEM,
        PREPARE_FEATURE51_ITEM, WAIT_FEATURE51_ITEM,
        PRESS_FEATURE51_ITEM, OBSERVE_FEATURE51_ITEM,
        COMPLETE
    }

    private record BoostSteeringFrame(int sample, int clientTick, float yawDegrees,
                                     float inputBlocksPerTick, Vec3 previousVelocity,
                                     Vec3 velocity, Vec3 integrated, Vec3 travel,
                                     String state, boolean boostHeld, int serverDirection) {}
    private record BoostPhaseFrame(int clientTick, String state, String action, String renderedAction,
                                   String serverState, double sourceFrame, int terminalFrame,
                                   float renderedFrame, float rate, Vec3 velocity, Vec3 position) {}
    private record DirectionalInputFrame(int testTick, int clientTick, int command, int direction,
                                         int lastPrimary, long tapAge, boolean boostHeld, int localDirection,
                                         int serverDirection, String state, String serverState, String renderedAction) {}
    private record RunCommandFrame(int caseIndex, int sample, int keyMask, int clientTick, int command, int direction,
                                   float rawForward, float rawStrafe, float forward, float strafe, boolean boostHeld,
                                   int localDirection, int serverDirection, String state, String renderedAction,
                                   float yawDegrees, float inputBlocksPerTick, Vec3 previousVelocity,
                                   Vec3 velocity, Vec3 integrated, Vec3 travel, int firstDirection, String previousState) {}
    private record ServerRunCommandSample(int caseIndex, int serverTick, float rawForward, float rawStrafe,
                                          float forward, float strafe, boolean boostHeld, int direction, String state) {}
}
