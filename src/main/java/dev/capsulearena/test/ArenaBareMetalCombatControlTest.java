package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.client.camera.SourceOrbitCamera;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

/** Source input trace: right-mouse auto-lock and raw left-Shift sniper scope/fire. */
public final class ArenaBareMetalCombatControlTest {
    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static int targetId = -1;
    private static float targetHealthBefore;
    private static boolean sniperProjectileObserved;
    private static int cancelledVanillaBefore;
    private static int autoLockTarget = -1;
    private static final java.util.concurrent.atomic.AtomicIntegerArray sideTargetIds =
            new java.util.concurrent.atomic.AtomicIntegerArray(new int[] {-1, -1});
    private static int movementKeyStageStart = Integer.MAX_VALUE;
    private static boolean movementKeysKeptLock;
    private static double lastRenderedFov=Double.NaN;
    private static int projectionSamples,openingFrames,closingFrames,scopedShotFrames;
    private static boolean projectionActive;
    private static boolean shotEdgeTested,blockedSlotTested;
    private static boolean scopeAnimationRendered,fireAnimationRendered;
    private static long ignoredShotEdgesBefore;
    private static int slotStage;
    private static String projectionFailure;
    private static int scopedProbeTarget = -1;
    private static boolean scopedLockSampling, scopedAimMeasured;
    private static final StringBuilder PROJECTIONS=new StringBuilder("sample,stage,stageTick,fovDegrees,m11,scoped,scopeSequence\n");

    private ArenaBareMetalCombatControlTest() {}

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        var mounted=currentMachine();
        if(mounted!=null) {
            var animation=dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedAnimation(mounted.getId());
            if(animation!=null) {
                scopeAnimationRendered|=animation.getPath().endsWith("2897.ani");
                fireAnimationRendered|=animation.getPath().endsWith("2898.ani");
            }
        }
        stageTicks++;
        if(projectionFailure!=null) {fail(projectionFailure);return finish();}
        if (stageTicks > 260) {
            releaseInputs();
            fail("stage timed out: " + stage);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                PacketDistributor.sendToServer(
                        new BareMetalCombatFixturePayload("10005", "combat_controls"));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> waitForSource();
            case HOLD_RIGHT_LOCK -> waitForRightLock();
            case MOVEMENT_KEYS_KEEP_LOCK -> checkMovementKeysKeepLock();
            case RELEASE_RIGHT_LOCK -> waitForRightLockRelease();
            case SELECT_ITEM -> selectItem();
            case CHECK_ITEM -> checkItem();
            case SELECT_SNIPER -> selectSniper();
            case HOLD_SCOPE -> waitForScope();
            case CHECK_SCOPED_LOCK_AIM -> checkScopedLockAim();
            case FIRE_SNIPER -> fireSniper();
            case WAIT_SNIPER_RESULT -> waitForSniperResult();
            case RELEASE_SCOPE -> waitForScopeRelease();
            case SECOND_SCOPE -> secondScope();
            case SWITCH_WEAPON -> switchWeapon();
            case EXIT_PILOT -> exitPilot();
            case COMPLETE -> finish();
        };
    }

    private static Integer waitForSource() {
        UnitEntity owner = currentMachine();
        if (owner == null || !"10005".equals(owner.getUnitId()) || stageTicks<20) return null;
        projectionActive=true;
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.player.setYRot(25.0f);
        minecraft.player.setXRot(0.0f);
        owner.setYRot(25.0f);
        owner.setXRot(0.0f);
        cancelledVanillaBefore = ClientSetup.getCancelledVanillaInteractions();
        if (minecraft.options.keyUse.getKey().getType() != InputConstants.Type.MOUSE
                || minecraft.options.keyUse.getKey().getValue() != GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            fail("Minecraft use mapping is not the source-default right mouse auto-lock button");
            return finish();
        }

        KeyMapping.click(minecraft.options.keyUse.getKey());
        minecraft.options.keyUse.setDown(true);
        advance(Stage.HOLD_RIGHT_LOCK);
        return null;
    }

    private static Integer waitForRightLock() {
        UnitEntity owner = currentMachine();
        if (owner == null) return null;
        if (owner.isOriginalGuardInputHeld() || owner.getSyncedAttackFsmState() != AttackState.IDLE) {
            fail("right click entered the guard/attack path");
            return finish();
        }
        if (owner.getLockedTargetId() < 0 || stageTicks < 8) return null;
        if (autoLockTarget < 0) autoLockTarget = owner.getLockedTargetId();
        if (owner.getLockedTargetId() != autoLockTarget) {
            fail("held right click did not retain an eligible target");
            return finish();
        }
        if (!(owner.level().getEntity(autoLockTarget) instanceof LivingEntity target)) return null;
        var mc = Minecraft.getInstance();
        var delta = target.position().subtract(owner.position());
        float expectedYaw = (float)Math.toDegrees(Math.atan2(-delta.x, delta.z));
        ((dev.capsulearena.client.camera.SourceMouseTestAccess)(Object)mc.mouseHandler)
                .capsulearena$injectMouseMotion(0, 0, 1f / 60);
        if (Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - expectedYaw)) > 1f)
            return null;
        if (stageTicks >= 10) {
            placeSideTargets(owner, target);
            advance(Stage.MOVEMENT_KEYS_KEEP_LOCK);
        }
        return null;
    }

    /** 0x690E70 retargets a held lock only from an attached game controller's
     * DIJ actions 5-8. Keyboard movement keys must keep the current target even
     * when another eligible actor stands on the pressed side. */
    private static Integer checkMovementKeysKeepLock() {
        UnitEntity owner = currentMachine();
        if (owner == null) return null;
        if (owner.getLockedTargetId() != autoLockTarget) {
            fail("movement key changed the held auto-lock target from " + autoLockTarget
                    + " to " + owner.getLockedTargetId());
            return finish();
        }
        int left = sideTargetIds.get(0), right = sideTargetIds.get(1);
        boolean visible = left >= 0 && right >= 0 && owner.level().getEntity(left) != null
                && owner.level().getEntity(right) != null;
        if (!visible) {
            movementKeyStageStart = Integer.MAX_VALUE;
            return null;
        }
        if (movementKeyStageStart == Integer.MAX_VALUE) movementKeyStageStart = stageTicks + 5;
        int step = stageTicks - movementKeyStageStart;
        var options = Minecraft.getInstance().options;
        if (step == 0)
            CapsuleArena.LOGGER.info("[ArenaBareMetalCombatControlTest] pressing right then left with locked={} sideTargets={},{}",
                    autoLockTarget, left, right);
        if (step == 0) ArenaKeyboardFixture.key(options.keyRight.getKey().getValue(), GLFW.GLFW_PRESS);
        if (step == 1) ArenaKeyboardFixture.key(options.keyRight.getKey().getValue(), GLFW.GLFW_RELEASE);
        if (step == 10) ArenaKeyboardFixture.key(options.keyLeft.getKey().getValue(), GLFW.GLFW_PRESS);
        if (step == 11) ArenaKeyboardFixture.key(options.keyLeft.getKey().getValue(), GLFW.GLFW_RELEASE);
        if (step >= 20) {
            removeSideTargets();
            movementKeysKeptLock = true;
            options.keyUse.setDown(false);
            advance(Stage.RELEASE_RIGHT_LOCK);
        }
        return null;
    }

    /** One eligible actor on each side of the locked target, so a stray
     * directional retarget would have a candidate to move to. */
    private static void placeSideTargets(UnitEntity owner, LivingEntity locked) {
        var server = Minecraft.getInstance().getSingleplayerServer();
        var dimension = owner.level().dimension();
        int ownerId = owner.getId(), lockedId = locked.getId();
        sideTargetIds.set(0, -1);
        sideTargetIds.set(1, -1);
        movementKeyStageStart = Integer.MAX_VALUE;
        server.execute(() -> {
            var level = server.getLevel(dimension);
            if (level == null || !(level.getEntity(ownerId) instanceof UnitEntity serverOwner)
                    || level.getEntity(lockedId) == null) return;
            double yaw = Math.toRadians(serverOwner.getYRot());
            var right = new net.minecraft.world.phys.Vec3(-Math.cos(yaw), 0.0, -Math.sin(yaw));
            var center = level.getEntity(lockedId).position();
            for (int side = 0; side < 2; side++) {
                UnitEntity actor = dev.capsulearena.ModEntities.UNIT_ENTITY.get().create(level);
                if (actor == null) continue;
                var position = center.add(right.scale(side == 0 ? -4.0 : 4.0));
                actor.setPos(position.x, position.y, position.z);
                actor.setYRot(0.0f);
                actor.setUnitId("10001");
                actor.setNoGravity(true);
                actor.addTag("arena_bare_metal_fixture");
                if (level.addFreshEntity(actor)) sideTargetIds.set(side, actor.getId());
            }
        });
    }

    private static void removeSideTargets() {
        var server = Minecraft.getInstance().getSingleplayerServer();
        var player = Minecraft.getInstance().player;
        if (server == null || player == null) return;
        var dimension = player.level().dimension();
        int[] ids = {sideTargetIds.get(0), sideTargetIds.get(1)};
        server.execute(() -> {
            var level = server.getLevel(dimension);
            if (level == null) return;
            for (int id : ids) if (id >= 0 && level.getEntity(id) != null) level.getEntity(id).discard();
        });
    }

    private static Integer waitForRightLockRelease() {
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getLockedTargetId() < 0 && owner.getSyncedAttackFsmState() == AttackState.IDLE)
            advance(Stage.SELECT_ITEM);
        return null;
    }

    private static Integer selectItem() {
        var icon = dev.capsulearena.client.hud.ArenaBattleHudRenderer.lastItemIcon();
        if (currentMachine() == null || icon == null || !icon.id().equals("weapon-5-icon")) return null;
        if (!icon.textureId().equals("3848")) {
            fail("wrong equipped item texture " + icon.textureId());
            return finish();
        }
        ArenaKeyboardFixture.tapSlot(4);
        advance(Stage.CHECK_ITEM);
        return null;
    }

    private static Integer checkItem() {
        var owner = currentMachine();
        var icon = dev.capsulearena.client.hud.ArenaBattleHudRenderer.lastItemIcon();
        if (owner == null || !owner.isSourceCombatItemSelected()
                || icon == null || !icon.id().equals("weapon-5-selected-icon")) return null;
        if (!icon.textureId().equals("3849") || icon.sourceX() != 48) {
            fail("wrong selected item HUD crop " + icon);
            return finish();
        }
        var mc = Minecraft.getInstance();
        for (String name : java.util.List.of("3848", "3849")) {
            var png = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                    ContentIdentity.namespace(), "textures/" + ContentIdentity.root() + "/" + name + ".png");
            if (mc.getResourceManager().getResource(png).isEmpty()) {
                fail("item icon was not served by the resource pack " + png);
                return finish();
            }
        }
        advance(Stage.SELECT_SNIPER);
        return null;
    }

    private static Integer selectSniper() {
        Minecraft minecraft = Minecraft.getInstance();
        KeyMapping key3 = minecraft.options.keyHotbarSlots[2];
        if (key3.getKey().getValue() != GLFW.GLFW_KEY_3
                || ClientSetup.SNIPER_SCOPE_KEY.getKey().getValue() != GLFW.GLFW_KEY_LEFT_SHIFT) {
            fail("source key 3 or raw left-Shift scope mapping changed");
            return finish();
        }
        KeyMapping.click(key3.getKey());
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getWeaponSlot() == 2) {
            ArenaKeyboardFixture.scope(true);
            advance(Stage.HOLD_SCOPE);
        }
        return null;
    }

    private static Integer waitForScope() {
        UnitEntity owner = currentMachine();
        Minecraft minecraft = Minecraft.getInstance();
        if (owner == null && ClientSetup.SNIPER_SCOPE_KEY.isDown()) {
            fail("raw Left Shift detached the rider instead of scoping");
            return finish();
        }
        if (minecraft.player != null) {
            minecraft.player.setYRot(0.0f);
            minecraft.player.setXRot(0.0f);
        }
        if (owner != null) {
            owner.setYRot(0.0f);
            owner.setXRot(0.0f);
        }
        if(stageTicks==8) {
            ArenaKeyboardFixture.key(ClientSetup.SNIPER_SCOPE_KEY.getKey().getValue(),GLFW.GLFW_REPEAT);
            ArenaKeyboardFixture.scope(false);
        }
        if (owner != null && !owner.isOriginalSniperInputHeld()
                && owner.getSyncedAttackFsmState() == AttackState.SNIPING
                && stageTicks >= 45 && Math.abs(lastRenderedFov-7.5)<0.001) {
            if(owner.getSourceCameraScopeSequence()!=1){fail("held/repeat/release produced an extra scope transition");return finish();}
            advance(Boolean.getBoolean("capsulearena.tests.scopedLockAim") ? Stage.CHECK_SCOPED_LOCK_AIM : Stage.FIRE_SNIPER);
        }
        return null;
    }

    private static Integer checkScopedLockAim() {
        var mc = Minecraft.getInstance();
        var owner = currentMachine();
        if (owner == null || owner.getSyncedAttackFsmState() != AttackState.SNIPING) return null;
        if (scopedAimMeasured) {
            ArenaEvidenceCapture.still("scoped-lock-aim");
            stopScopedLockProbe();
            advance(Stage.FIRE_SNIPER);
            return null;
        }
        if (scopedProbeTarget < 0) {
            var aligned = findAlignedTarget(owner);
            if (!(aligned instanceof UnitEntity target)) return null;
            scopedProbeTarget = target.getId();
            ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
            scopedLockSampling = true;
            mc.player.setYRot(24);
            mc.player.setXRot(6);
            mc.options.keyUse.setDown(true);
            return null;
        }
        if (owner.getLockedTargetId() != scopedProbeTarget
                || !(mc.level.getEntity(scopedProbeTarget) instanceof UnitEntity target)) return null;
        var view = ArenaCameraController.lastViewObservation();
        if (view == null || !view.ownerUuid().equals(owner.getStringUUID())) return null;
        var camera = mc.gameRenderer.getMainCamera();
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
        var aim = target.getPosition(partial);
        var horizontal = aim.subtract(owner.getPosition(partial));
        var direction = camera.getLookVector();
        var eyeToTarget = aim.add(0, dev.capsulearena.hud.ArenaTargetReticlePlan.sourceUnitPivotOffsetBlocks(
                target.getSourceModelBaseScaleRaw()), 0).subtract(camera.getPosition());
        double expectedYaw = mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(
                Math.toDegrees(Math.atan2(-horizontal.x, horizontal.z)) - mc.player.getYRot()) / 30;
        double pitchError = Math.atan2(direction.y(), Math.hypot(direction.x(), direction.z()))
                - Math.atan2(eyeToTarget.y, eyeToTarget.horizontalDistance());
        double expectedPitch = Math.toDegrees(view.sourcePitch() + pitchError / 6 - SourceOrbitCamera.DEFAULT_PITCH);
        long before = ArenaMouseInputController.nativeUpdates();
        ((SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(0, 0, 1f / 60);
        if (ArenaMouseInputController.nativeUpdates() != before + 1
                || Math.abs(mc.player.getYRot() - expectedYaw) > .02
                || Math.abs(mc.player.getXRot() - expectedPitch) > .02) {
            fail("scoped lock expected yaw/pitch " + expectedYaw + "/" + expectedPitch
                    + " but observed " + mc.player.getYRot() + "/" + mc.player.getXRot());
            return finish();
        }
        scopedAimMeasured = true;
        return null;
    }

    private static void stopScopedLockProbe() {
        if (!scopedLockSampling) return;
        scopedLockSampling = false;
        Minecraft.getInstance().options.keyUse.setDown(false);
        ArenaMouseInputController.endDeterministicTest();
    }

    private static Integer fireSniper() {
        UnitEntity owner = currentMachine();
        if (owner == null) return null;
        var mc = Minecraft.getInstance();
        mc.player.setYRot(0.0f);
        mc.player.setXRot(0.0f);
        owner.setYRot(0.0f);
        owner.setXRot(0.0f);
        // The normal client publishes its rendered camera on subsequent updates.
        // Let the corrected view reach the server before sending the fire edge.
        if (stageTicks < 10 || Math.abs(mc.gameRenderer.getMainCamera().getLookVector().x()) > .02) return null;
        LivingEntity target = findAlignedTarget(owner);
        if (target != null) {
            targetId = target.getId();
            targetHealthBefore = target.getHealth();
        } else {
            targetId = -1;
            targetHealthBefore = -1.0f;
        }
        ArenaRuntimeTests.pressPrimaryAttack();
        advance(Stage.WAIT_SNIPER_RESULT);
        return null;
    }

    private static Integer waitForSniperResult() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity owner = currentMachine();
        if(owner!=null && owner.getSyncedAttackFsmState()==AttackState.SNIPER_ATTACK && !shotEdgeTested) {
            ignoredShotEdgesBefore=dev.capsulearena.client.camera.ArenaSniperKeyInput.ignoredShotEdges();
            ArenaKeyboardFixture.tapScope();shotEdgeTested=true;
            if(dev.capsulearena.client.camera.ArenaSniperKeyInput.ignoredShotEdges()!=ignoredShotEdgesBefore+1) {
                fail("scope edge during shot was not discarded locally");return finish();
            }
        }
        LivingEntity target = minecraft.level.getEntity(targetId) instanceof LivingEntity living
                ? living : null;
        var sniperProjectiles = owner != null ? owner.level().getEntitiesOfClass(
                ArenaProjectileEntity.class, owner.getBoundingBox().inflate(50.0),
                projectile -> projectile.getSourceWeaponId() == 40009) : java.util.List.<ArenaProjectileEntity>of();
        boolean sourceProjectile = !sniperProjectiles.isEmpty();
        if (sourceProjectile && !sniperProjectileObserved) {
            ArenaProjectileEntity projectile = sniperProjectiles.getFirst();
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalCombatControlTest] sniper ray ownerEye={} look={} end={} target={} center={}",
                    owner.getEyePosition(), owner.getLookAngle(), projectile.getBeamEnd(),
                    targetId, target != null ? target.getBoundingBox().getCenter() : null);
        }
        sniperProjectileObserved |= sourceProjectile;
        if (stageTicks % 20 == 0 && owner != null) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalCombatControlTest] sniper sample state={} slot={} projectile={} targetHealth={}/{} sound={} scopeHeld={}",
                    owner.getSyncedAttackFsmState(), owner.getWeaponSlot(),
                    sniperProjectileObserved,
                    target != null ? target.getHealth() : -1.0f, targetHealthBefore,
                    owner.getLastWeaponSoundId(), owner.isOriginalSniperInputHeld());
        }
        boolean targetSatisfied = targetId < 0
                || (target != null && target.getHealth() < targetHealthBefore);
        if (owner != null && sniperProjectileObserved && targetSatisfied
                && (owner.getSyncedAttackFsmState() == AttackState.SNIPER_ATTACK
                || owner.getSyncedAttackFsmState() == AttackState.SNIPING)) {
            if (!owner.getLastWeaponSoundId().isBlank()) {
                fail("sniper attack replayed ordinary GDT sound instead of action5 OBS sound: "+owner.getLastWeaponSoundId());
                return finish();
            }
            if (owner.getSourceEquipmentSkillId() != 75014
                    || !owner.wasLastSniperManualFeatureActive()
                    || owner.getLastSniperDirectionClassRaw() != 2
                    || owner.getLastSniperManualModeRaw() != 3
                    || Float.floatToRawIntBits(owner.getLastSniperManualMultiplier())
                    != 0x40200000
                    || owner.getLastSniperPacketDamageBefore() <= 0
                    // Target integer first (stats, affinity, resistance), then the D3D24 finish with
                    // this packet's own 693F00 scalar and manual mode 3 (x2.5).
                    || owner.getLastAttackPacketDamageBefore() != owner.getLastSniperPacketDamageBefore()
                    || owner.wasLastAttackMaximized()
                    || owner.getLastSniperPacketDamageAfter()
                    != dev.capsulearena.combat.SourceNormalDamagePacket.finish(
                            owner.getLastSniperPacketDamageBefore(),
                            dev.capsulearena.combat.SourceAttackRandom.scalarFromRaw(owner.getLastAttackRandomRaw()),
                            1, 3, 1, false, dev.capsulearena.combat.SourceNormalDamagePacket.Precision.D3D24)
                    || Float.floatToRawIntBits(owner.getSniperReloadRate())
                    != 0x4011EB85) {
                fail("Feature1 sniper manual mismatch: equipment="
                        + owner.getSourceEquipmentSkillId()
                        + " active=" + owner.wasLastSniperManualFeatureActive()
                        + " direction=" + owner.getLastSniperDirectionClassRaw()
                        + " mode=" + owner.getLastSniperManualModeRaw()
                        + " multiplier=" + owner.getLastSniperManualMultiplier()
                        + " packet=" + owner.getLastSniperPacketDamageBefore()
                        + "->" + owner.getLastSniperPacketDamageAfter()
                        + " reloadRate=" + owner.getSniperReloadRate());
                return finish();
            }
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalCombatControlTest] equipmentSkill=75014 Feature=1 directionClass=2 manualMode=3 packet=D3D24(targetInteger*scalar*2.5) scopedReloadRate=(1+0.9)*1.2=2.28");
            if(stageTicks<20 || scopedShotFrames<5 || owner.getSyncedAttackFsmState()!=AttackState.SNIPING)return null;
            if(!shotEdgeTested){fail("shot callback window was not observed");return finish();}
            ArenaKeyboardFixture.tapScope();
            advance(Stage.RELEASE_SCOPE);
        }
        return null;
    }

    private static Integer waitForScopeRelease() {
        UnitEntity owner = currentMachine();
        if (owner != null && !owner.isOriginalSniperInputHeld()
                && owner.getSyncedAttackFsmState() == AttackState.IDLE
                && stageTicks>=45 && Math.abs(lastRenderedFov-45)<0.001) {
            ArenaKeyboardFixture.tapScope();
            advance(Stage.SECOND_SCOPE);
        }
        return null;
    }

    private static Integer secondScope() {
        UnitEntity owner=currentMachine();
        if(owner==null || !owner.isSourceCameraScoped() || stageTicks<45 || Math.abs(lastRenderedFov-7.5)>0.001)return null;
        ArenaKeyboardFixture.tapSlot(0);blockedSlotTested=true;
        advance(Stage.SWITCH_WEAPON);return null;
    }
    private static Integer switchWeapon() {
        UnitEntity owner=currentMachine();
        if(owner==null)return null;
        if(slotStage==0) {
            if(stageTicks<10)return null;
            if(owner.getWeaponSlot()!=2 || Minecraft.getInstance().player.getInventory().selected!=2 || !owner.isSourceCameraScoped()) {
                fail("scoped weapon selection was not rejected");return finish();
            }
            ArenaKeyboardFixture.tapScope();slotStage=1;return null;
        }
        if(slotStage==1) {
            if(owner.isSourceCameraScoped() || stageTicks<55 || Math.abs(lastRenderedFov-45)>0.001)return null;
            if(owner.getWeaponSlot()!=2){fail("rejected scoped slot edge was replayed after exit");return finish();}
            ArenaKeyboardFixture.tapSlot(0);slotStage=2;return null;
        }
        if(owner.getWeaponSlot()!=0)return null;
        KeyMapping.set(ClientSetup.DISMOUNT_KEY.getKey(),true);
        advance(Stage.EXIT_PILOT);return null;
    }
    private static Integer exitPilot() {
        if(currentMachine()!=null || stageTicks<10 || dev.capsulearena.client.camera.ArenaCameraController.lastProjectionNative())return null;
        advance(Stage.COMPLETE);return null;
    }

    /** Actual world projection at AFTER_PARTICLES, excluding auxiliary frustum/hand projections. */
    public static void observeProjection(double fov,org.joml.Matrix4f matrix) {
        if(!projectionActive || currentMachine()==null)return;
        var owner=currentMachine();lastRenderedFov=Math.toDegrees(2*Math.atan(1.0/matrix.m11()));projectionSamples++;
        double expected=1.0/Math.tan(Math.toRadians(fov)/2);
        if(!Double.isFinite(fov) || fov<7.4999 || fov>45.0001 || Math.abs(matrix.m11()-expected)>2e-5)
            projectionFailure="actual sniper projection out of contract fov="+fov+" m11="+matrix.m11()+" expected="+expected;
        if(stage==Stage.HOLD_SCOPE && fov>7.6 && fov<44.9)openingFrames++;
        if(stage==Stage.RELEASE_SCOPE && fov>7.6 && fov<44.9)closingFrames++;
        if(stage==Stage.WAIT_SNIPER_RESULT) {
            scopedShotFrames++;
            if(fov>7.501)projectionFailure="scoped shot flashed back to ordinary FOV: "+fov;
        }
        PROJECTIONS.append(projectionSamples).append(',').append(stage).append(',').append(stageTicks).append(',')
                .append(lastRenderedFov).append(',').append(matrix.m11()).append(',').append(owner.isSourceCameraScoped())
                .append(',').append(owner.getSourceCameraScopeSequence()).append('\n');
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static LivingEntity findAlignedTarget(UnitEntity owner) {
        var origin = owner.getEyePosition();
        var look = owner.getLookAngle().normalize();
        return owner.level().getEntitiesOfClass(
                        LivingEntity.class, owner.getBoundingBox().inflate(30.0),
                        entity -> entity != owner && entity != owner.getControllingPassenger()
                                && entity.isAlive())
                .stream()
                .filter(entity -> {
                    var delta = entity.getBoundingBox().getCenter().subtract(origin);
                    return delta.lengthSqr() > 1.0 && delta.normalize().dot(look) > 0.98;
                })
                .min(java.util.Comparator.comparingDouble(entity -> entity.distanceToSqr(owner)))
                .orElse(null);
    }

    private static void releaseInputs() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.options.keyUse.setDown(false);
        minecraft.options.keyLeft.setDown(false);
        minecraft.options.keyRight.setDown(false);
        ArenaKeyboardFixture.scope(false);
        KeyMapping.set(ClientSetup.DISMOUNT_KEY.getKey(),false);
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalCombatControlTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalCombatControlTest] {}", message);
    }

    private static Integer finish() {
        stopScopedLockProbe();
        releaseInputs();
        removeSideTargets();
        projectionActive=false;
        try {
            var path=Minecraft.getInstance().gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests/sniper-camera-projection-")+java.util.UUID.randomUUID()+".csv");
            java.nio.file.Files.createDirectories(path.getParent());
            java.nio.file.Files.writeString(path,PROJECTIONS);
            String hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(path)));
            CapsuleArena.LOGGER.info("[Arena sniper projection artifact] file={} sha256={}",path.getFileName(),hash);
        } catch(Exception e) {fail("cannot save actual projection trajectory: "+e);}
        if(failures==0 && (projectionSamples<30 || openingFrames<3 || closingFrames<3 || scopedShotFrames<5))
            fail("actual zoom transition frame coverage incomplete: "+projectionSamples+"/"+openingFrames+"/"+closingFrames+"/"+scopedShotFrames);
        if(failures==0 && (!shotEdgeTested || !blockedSlotTested))fail("source scope input acceptance windows incomplete");
        if(failures==0 && !movementKeysKeptLock)fail("movement keys were never pressed during a held auto-lock");
        if(failures==0 && (!scopeAnimationRendered || !fireAnimationRendered))fail("literal sniper ANI 2897/2898 not both rendered");
        if (failures == 0 && ClientSetup.getCancelledVanillaInteractions() <= cancelledVanillaBefore) {
            fail("source mouse controls never reached the vanilla-interaction cancellation boundary");
        }
        if (failures == 0) {
            CapsuleArena.LOGGER.info("[ArenaBareMetalCombatControlTest] raw mouse/LeftShift routed; vanilla interactions cancelled={}",
                    ClientSetup.getCancelledVanillaInteractions()-cancelledVanillaBefore);
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalCombatControlTest] PASS right-mouse auto-lock kept through left/right movement keys with release, equipped and selected 5th item HUD, and left-Shift Feature1 sniper scope/fire");
            CapsuleArena.LOGGER.info("[ArenaBareMetalCombatControlTest] PASS actual sniper projection samples={} opening={} closing={} scopedShot={} key-edge-toggle/repeat-filter/shot-edge-discard/scoped-slot-rejection/on-foot restore",projectionSamples,openingFrames,closingFrames,scopedShotFrames);
        }
        return failures;
    }

    private enum Stage {
        PREPARE, WAIT_SOURCE, HOLD_RIGHT_LOCK, MOVEMENT_KEYS_KEEP_LOCK, RELEASE_RIGHT_LOCK, SELECT_ITEM, CHECK_ITEM, SELECT_SNIPER,
        HOLD_SCOPE, CHECK_SCOPED_LOCK_AIM, FIRE_SNIPER, WAIT_SNIPER_RESULT, RELEASE_SCOPE, SECOND_SCOPE, SWITCH_WEAPON, EXIT_PILOT, COMPLETE
    }
}
