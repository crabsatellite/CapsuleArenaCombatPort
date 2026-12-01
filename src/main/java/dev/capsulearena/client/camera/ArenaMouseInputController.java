package dev.capsulearena.client.camera;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;

/** Native ordinary mouse consumer with explicit Minecraft clock/focus/state adapters. */
public final class ArenaMouseInputController {
    private static SourceMouseProfile profile=SourceMouseProfile.load();
    private static UnitEntity owner;
    private static LocalPlayer ownerPlayer;
    private static SourceInputClock.State clock=SourceInputClock.State.initial();
    private static SourceCameraInputKernel.State rates=SourceCameraInputKernel.State.ZERO;
    private static float yaw,pitch,lastPlayerYaw,lastPlayerPitch;
    private static double pendingX,pendingY;
    private static boolean previousAutoLock,capturedMotion;
    private static int observedDisableSequence;
    private static long nativeUpdates,consumerCalls;
    private static boolean deterministicTest,injectedTestCall;
    private static final SourceUpdateYaws UPDATE_YAWS = new SourceUpdateYaws();
    private static final SourceUpdateYaws CAMERA_UPDATE_YAWS = new SourceUpdateYaws();
    private static final SourceUpdateYaws CAMERA_UPDATE_PITCHES = new SourceUpdateYaws();
    private ArenaMouseInputController() {}

    /** Called before vanilla sensitivity, cinematic smoothing, or Player.turn. */
    public static boolean consume(double dx,double dy,double elapsedSeconds) {
        Minecraft mc=Minecraft.getInstance();
        if(mc.player==null || !(mc.player.getVehicle() instanceof UnitEntity g)) {
            reset();return false;
        }
        if(deterministicTest && !injectedTestCall)return true;
        if(!Double.isFinite(dx)||!Double.isFinite(dy)||!Double.isFinite(elapsedSeconds)||elapsedSeconds<0)
            throw new IllegalArgumentException("nonfinite mouse input/time");
        consumerCalls++;
        if(owner!=g || ownerPlayer!=mc.player || Float.floatToIntBits(lastPlayerYaw)!=Float.floatToIntBits(mc.player.getYRot())
                || Float.floatToIntBits(lastPlayerPitch)!=Float.floatToIntBits(mc.player.getXRot())) {
            // Teleports, server corrections and explicit pose fixtures are separate
            // Minecraft orientation producers. Do not drag stale mouse inertia across them.
            owner=g;ownerPlayer=mc.player;clock=SourceInputClock.State.initial();rates=SourceCameraInputKernel.State.ZERO;
            yaw=(float)Math.toRadians(mc.player.getYRot());
            pitch=(float)Math.toRadians(mc.player.getXRot())+SourceOrbitCamera.DEFAULT_PITCH;
            pendingX=0;pendingY=0;capturedMotion=false;
            previousAutoLock=autoLockHeld(mc, g);
            observedDisableSequence=g.getSourceCameraDisableSequence();
            UPDATE_YAWS.reset(yaw);
            CAMERA_UPDATE_YAWS.reset(yaw);
            CAMERA_UPDATE_PITCHES.reset(pitch);
        }
        int cameraActions=ClientSetup.cameraActionMask();
        capturedMotion|=dx!=0 || dy!=0 || cameraActions!=0;
        if(observedDisableSequence!=g.getSourceCameraDisableSequence()) {
            // Preserve a native disable/enable pair even when both occurred
            // inside one server tick and only the final enabled flag is visible.
            rates=SourceCameraInputKernel.State.ZERO;
            observedDisableSequence=g.getSourceCameraDisableSequence();
        }
        pendingX+=dx;pendingY+=dy;
        var result=SourceInputClock.advance(clock,(float)elapsedSeconds);
        clock=result.state();
        Boolean pendingScope = ArenaSniperKeyInput.localScope(g);
        float inputScale = pendingScope == null ? g.getPilotCameraInputScale()
                : pendingScope ? SourceCameraInputState.SNIPER_SCALE : SourceCameraInputState.DEFAULT_SCALE;
        int debtSteps=0;
        while(result.accepted()) {
            int x=integerPart(pendingX),y=integerPart(pendingY);
            // Native device reads return integer counts. Preserve fractional GLFW
            // motion as residual; never repeat or arbitrarily split one delta.
            pendingX-=x;pendingY-=y;
            AttackState action=g.getSyncedAttackFsmState();
            boolean enabled=g.isPilotCameraInputEnabled();
            // 6703A0/6703B0 distinguish unit+9C8 movement from unit+9CC attack.
            // 68D00D..68D01F maps attack+70 to raw state 5 (Sniping).
            boolean exempt=pendingScope == null ? action==AttackState.SNIPING : pendingScope;
            // Explicitly bound MC keys feed the four signed native actions.
            // Only source-backed Feature2 supplies E90 bit1. Other baseline
            // flags, device axes and auxiliary yaw remain separate producers.
            var input=new SourceCameraInputKernel.Input(x,y,profile.mouseSettingRaw208(),profile.keyboardSettingRaw20C(),
                    cameraActions,0,0,0,0,0,0,inputScale,g.getSourceCameraFeatureFlags(),profile.invertMouseY(),profile.invertKeyboardY(),
                    enabled,mc.isPaused(),previousAutoLock?1:0,exempt,0);
            var updated=SourceCameraInputKernel.update(rates,input);rates=updated.state();
            if(updated.advancesController()) {
                yaw=SourceCameraInputKernel.applyYaw(yaw,rates.yawRate(),true);
                pitch=SourceCameraInputKernel.applyPitch(pitch,rates.pitchRate(),true);
            }
            previousAutoLock=autoLockHeld(mc, g);
            if (previousAutoLock && enabled && !mc.isPaused() && !g.sourceMeleeOwnsFacing())
                aimAtLockedTarget(mc, g);
            UPDATE_YAWS.record(yaw);
            CAMERA_UPDATE_YAWS.record(yaw);
            CAMERA_UPDATE_PITCHES.record(pitch);
            nativeUpdates++;
            if(clock.deadline()<=0)break;
            // C4D1F0 does not render while update debt is positive. Replay those
            // immediate pump iterations with an empty new mouse poll, not duplicated counts.
            if(++debtSteps>120)throw new IllegalStateException("source input deadline exceeded its two-second reset bound");
            result=SourceInputClock.advance(clock,0);clock=result.state();
        }
        if(capturedMotion) {
            mc.player.setYRot((float)Math.toDegrees(yaw));
            mc.player.setXRot((float)Math.toDegrees(pitch-SourceOrbitCamera.DEFAULT_PITCH));
        }
        lastPlayerYaw=mc.player.getYRot();lastPlayerPitch=mc.player.getXRot();
        return true;
    }
    static boolean autoLockHeld(Minecraft mc, UnitEntity g) {
        return mc.screen == null && mc.options.keyUse.isDown()
                && !g.isSourceKnockdownAttackBlocked() && !g.isSourceCombatItemSelected();
    }

    /** Normal lock turns directly in the forward half. Sniping (0x6B8810) and
     * SniperAttack (0x6B3880) select mode 1 in 0x68F570 before applying the same turn cap. */
    private static void aimAtLockedTarget(Minecraft mc, UnitEntity actor) {
        var target = actor.level().getEntity(actor.getLockedTargetId());
        if (!(target instanceof net.minecraft.world.entity.LivingEntity living) || !living.isAlive()) return;
        // Native 68F5B8/68F8CA aim from the visible scene transforms. Match
        // the host render positions of both units while they move.
        float partialTick = mc.getTimer().getGameTimeDeltaPartialTick(false);
        var targetPosition = target.getPosition(partialTick);
        var horizontal = targetPosition.subtract(actor.getPosition(partialTick));
        if (horizontal.horizontalDistanceSqr() < 1.0e-12) return;
        float aimYaw = (float)Math.atan2(-horizontal.x, horizontal.z);
        float error = (float)Math.IEEEremainder(aimYaw - yaw, Math.PI * 2);
        float limit = (float)(Math.abs(error) > Math.PI / 2 ? Math.PI / 32 : Math.PI);
        boolean scoped = ArenaSniperKeyInput.cameraScoped(actor);
        float yawCorrection = scoped ? error / 30.0f : error;
        yaw += net.minecraft.util.Mth.clamp(yawCorrection, -limit, limit);
        var camera = mc.gameRenderer.getMainCamera();
        float renderedPitch = ArenaCameraController.renderedOrbitPitch(actor);
        if (Float.isFinite(renderedPitch) && camera.isInitialized() && camera.getEntity() == mc.player) {
            double targetCenterOffset = living.getBoundingBox().getCenter().y - living.getY();
            if (living instanceof UnitEntity targetUnit) {
                float scale = targetUnit.getSourceModelBaseScaleRaw();
                if (Float.isFinite(scale) && scale > 0)
                    targetCenterOffset = dev.capsulearena.hud.ArenaTargetReticlePlan.sourceUnitPivotOffsetBlocks(scale);
            }
            // 68FD61 uses the current camera and scene-scale-scaled target point.
            // 68FF6D/68FFA0 apply the signed view error to the camera's orbit
            // pitch, so changing the orbit distance cannot change the baseline.
            var ray = targetPosition.add(0, targetCenterOffset, 0).subtract(camera.getPosition());
            var direction = camera.getLookVector();
            double viewElevation = Math.atan2(direction.y(), Math.hypot(direction.x(), direction.z()));
            double targetElevation = Math.atan2(ray.y, ray.horizontalDistance());
            double pitchCorrection = viewElevation - targetElevation;
            pitch = (float)(renderedPitch + (scoped ? pitchCorrection / 6.0 : pitchCorrection));
        }
        capturedMotion = true;
    }

    private static int integerPart(double value) {
        if(value<Integer.MIN_VALUE || value>Integer.MAX_VALUE)throw new IllegalArgumentException("mouse count outside native int32");
        return (int)value;
    }
    public static boolean ownsOrientation(UnitEntity g) {
        var player=Minecraft.getInstance().player;
        // Render consumers may run after a mount change and before MouseHandler
        // has pumped again. Angles alone cannot establish current rider identity.
        return g!=null && owner==g && capturedMotion && player!=null
                && ownerPlayer==player && player.getVehicle()==g && !g.isRemoved()
                && Float.floatToIntBits(lastPlayerYaw)==Float.floatToIntBits(player.getYRot())
                && Float.floatToIntBits(lastPlayerPitch)==Float.floatToIntBits(player.getXRot());
    }
    public static float yaw() {return yaw;}

    /**
     * Combat can write the same heading that ordinary mouse input owns.
     * A melee start adds its body turn (697842). A special strike/hurt
     * realigns to the body and zeros source pitch (671C10).
     */
    public static void adoptCombatHeading(UnitEntity unit, boolean resetPitch) {
        var player = Minecraft.getInstance().player;
        if (player == null || player.getVehicle() != unit) return;
        boolean tracksOrientation = ownsOrientation(unit);
        float heading = (float)Math.toRadians(net.minecraft.util.Mth.wrapDegrees(unit.getYRot()));
        if (heading < 0) heading += SourceOrbitCamera.TAU;
        player.setYRot((float)Math.toDegrees(heading));
        if (resetPitch) player.setXRot((float)Math.toDegrees(-SourceOrbitCamera.DEFAULT_PITCH));
        if (!tracksOrientation) return;
        yaw = heading;
        UPDATE_YAWS.reset(yaw);
        CAMERA_UPDATE_YAWS.reset(yaw);
        CAMERA_UPDATE_PITCHES.reset(pitch);
        if (resetPitch) pitch = 0;
        lastPlayerYaw = player.getYRot();
        lastPlayerPitch = player.getXRot();
    }

    /** Source Move reads the heading of its own preceding input update (6DF885). */
    public static float[] consumeMovementHeadings(UnitEntity g) {
        if (!ownsOrientation(g)) return null;
        var headings = UPDATE_YAWS.consume(yaw);
        for (int step = 0; step < headings.length; step++)
            headings[step] = (float)Math.toDegrees(headings[step]);
        return headings;
    }

    /** 60Hz camera substep angles captured alongside input updates for LockFollow smoothing. */
    public static SourceOrbitCamera.Angles[] consumeCameraSubstepAngles(UnitEntity g) {
        if (!ownsOrientation(g)) return null;
        float[] yaws = CAMERA_UPDATE_YAWS.consume(yaw);
        float[] pitches = CAMERA_UPDATE_PITCHES.consume(pitch);
        var result = new SourceOrbitCamera.Angles[yaws.length];
        for (int i = 0; i < result.length; i++) {
            result[i] = new SourceOrbitCamera.Angles(yaws[i], pitches[i]);
        }
        return result;
    }

    /** The scene uses the input update's shared yaw whenever the actor admits view input (673630). */
    public static boolean ownsBodyHeading(UnitEntity g) {
        return ownsOrientation(g) && g.isPilotCameraInputEnabled();
    }
    public static float pitch() {return pitch;}
    public static SourceCameraInputKernel.State rates() {return rates;}
    public static long nativeUpdates() {return nativeUpdates;}
    public static long consumerCalls() {return consumerCalls;}
    public static void reset() {
        owner=null;ownerPlayer=null;clock=SourceInputClock.State.initial();rates=SourceCameraInputKernel.State.ZERO;
        pendingX=0;pendingY=0;capturedMotion=false;previousAutoLock=false;
        UPDATE_YAWS.reset(yaw);
        CAMERA_UPDATE_YAWS.reset(yaw);
        CAMERA_UPDATE_PITCHES.reset(pitch);
    }
    public static void resetForUncapturedMouse() {
        if(!deterministicTest)reset();
    }
    public static void beginDeterministicTest(SourceMouseProfile selected) {
        requireTest();profile=selected;reset();deterministicTest=true;
    }
    public static void endDeterministicTest() {
        requireTest();deterministicTest=false;injectedTestCall=false;profile=SourceMouseProfile.load();reset();
    }
    public static void setInjectedTestCall(boolean active) {requireTest();injectedTestCall=active;}
    private static void requireTest() {
        if(!Boolean.getBoolean("capsulearena.tests.enabled"))throw new IllegalStateException("mouse test entry disabled");
    }
}
