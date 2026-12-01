package dev.capsulearena.client.camera;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.MovementFSM;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;

/** Native ordinary camera geometry with explicit Minecraft input/clock/voxel adapters. */
public final class ArenaCameraController {
    private static final float UNITS=ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    private static UnitEntity owner;
    private static SourceOrbitCamera controller;
    private static SourceOrbitCamera.Profile profile;
    private static float scale;
    private static int scopeSequence;
    private static boolean cameraScoped, cameraScopeProjected;
    private static boolean frontView;
    private static boolean renderedFrontView;
    private static final SourceOrbitCamera.Snapshot[] history=new SourceOrbitCamera.Snapshot[4];
    private static final SourceOrbitCamera.Angles[] angleHistory=new SourceOrbitCamera.Angles[4];
    private static final float[] shakeRightHistory=new float[4], shakeYHistory=new float[4];
    private static SourceOrbitCamera.LockFollow lockFollow;
    private static SourceOrbitCamera.Angles tickEndCommandAngles;
    private static Vec3 lastShakeOffset = Vec3.ZERO;
    private static boolean filteredView;
    private static UnitEntity meleeLockOwner;
    private static long appliedFrames;
    private static Vec3 lastPosition=Vec3.ZERO, lastDirection=Vec3.ZERO;
    private static long projectionFrames;
    private static float lastProjectionM32,lastProjectionM11,lastProjectionFar;
    private static boolean lastProjectionNative;
    /** Test-only readback of values already consumed by the actual view path.
     * No observer value supplies camera state, math, clipping or return values. */
    public record ViewObservation(String ownerUuid,long worldTick,float partial,Vec3 origin,
            SourceOrbitCamera.Snapshot orbit,float sourceYaw,float sourcePitch,boolean mouseOwned,
            int sampledMoveCurrent,int sampledMovePending,int sampledBoostDirection,boolean zoomRequested,
            Vec3 desiredPosition,Vec3 appliedPosition,Vec3 direction){}
    private static ViewObservation lastViewObservation;
    private static UnitEntity renderedOrbitOwner;
    private static float observedYaw,observedPitch;
    private static boolean observedMouseOwned;
    private static int observedMoveCurrent,observedMovePending,observedBoostDirection;
    private static boolean observedZoomRequest;
    public static ViewObservation lastViewObservation(){return lastViewObservation;}
    private ArenaCameraController() {}

    public static void tick() {
        ArenaSpecialCameraController.tick();
        Minecraft mc=Minecraft.getInstance();
        UnitEntity g = mountedUnit(mc);
        if (g == null) {
            owner=null;controller=null;lockFollow=null;filteredView=false;tickEndCommandAngles=null;
            frontView = false;lastShakeOffset=Vec3.ZERO;
            meleeLockOwner = null;
            lastViewObservation=null;renderedOrbitOwner=null;return;
        }
        prepareOwner(g);
        if (mc.isPaused()) return;
        var projectedScope = ArenaSniperKeyInput.localScope(g);
        boolean scoped = projectedScope != null ? projectedScope : g.isSourceCameraScoped();
        int nextScopeSequence = g.getSourceCameraScopeSequence();
        if (scoped != cameraScoped || scopeSequence != nextScopeSequence && projectedScope == null && !cameraScopeProjected) {
            // Current 0234 corpus has only option 3663077 on skill 30077 with
            // delta zero; 410FC0 resets D18 to one. Generator pins this fact.
            if(scoped)controller.enterSniper(1.0f);
            else controller.leaveSniper();
        }
        scopeSequence = nextScopeSequence;
        cameraScoped = scoped;
        cameraScopeProjected = projectedScope != null;
        var fsm=g.getMovementFSM();
        boolean zoom=forwardBoostRequested(fsm);
        if(Boolean.getBoolean("capsulearena.tests.enabled")){
            observedMoveCurrent=fsm==null?0:fsm.getCurrentState().getStateId();
            observedMovePending=fsm==null||fsm.getPendingSourceState()==null?0:fsm.getPendingSourceState().getStateId();
            observedBoostDirection=fsm==null?0:fsm.getBoostDirection();observedZoomRequest=zoom;
        }
        history[0]=controller.snapshot();
        shakeRightHistory[0]=controller.shakeRightRaw();
        shakeYHistory[0]=controller.shakeYRaw();
        var substeps = g.getLocalMeleeStart() == null
                ? ArenaMouseInputController.consumeCameraSubstepAngles(g) : null;
        if (substeps == null || substeps.length != 3) {
            substeps = new SourceOrbitCamera.Angles[] {
                    commandAngles(1.0f / 3.0f), commandAngles(2.0f / 3.0f), commandAngles(1.0f)
            };
        }
        tickEndCommandAngles = substeps[2];
        var previous = renderedOrbitOwner == owner
                ? new SourceOrbitCamera.Angles(observedYaw, observedPitch) : substeps[2];
        if (!filteredView) lockFollow.observeFreeView(previous);
        // A melee start enters the source camera lock (697600). Idle and
        // Sniping return it to acquisition, which resumes its normal view.
        AttackState attack = g.getSyncedAttackFsmState();
        frontView = ClientSetup.FRONT_VIEW_KEY.isDown() && !scoped && !ArenaSpecialCameraController.active()
                && fsm != null && fsm.isEffectiveState(MovementState.WAIT) && ordinaryFrontViewAllowed(attack);
        if (meleeLockOwner != g || attack == AttackState.IDLE || attack == AttackState.SNIPING)
            meleeLockOwner = null;
        boolean held = ArenaMouseInputController.autoLockHeld(mc, g) || meleeLockOwner == g
                || g.getLocalMeleeStart() != null;
        filteredView = lockFollow.filtering() || held;
        angleHistory[0] = lockFollow.angles();
        // Existing explicit 60-source-update / 20-TPS adapter; retain all three
        // substeps for rendering rather than skipping to a linear endpoint.
        for (int i=1;i<=3;i++) {
            controller.update(zoom);
            shakeRightHistory[i]=controller.shakeRightRaw();
            shakeYHistory[i]=controller.shakeYRaw();
            var s=controller.snapshot();
            var base=new SourceOrbitCamera.Snapshot(s.height(),s.orbitZ(),s.focus(),s.radius(),0,s.boostPhase());
            angleHistory[i]=lockFollow.update(substeps[i - 1], held);
            var angles = presentationAngles(angleHistory[i]);
            var p=SourceOrbitCamera.pose(base,angles.yaw(),angles.pitch(),new SourceOrbitCamera.Vector(0,0,0));
            Vec3 origin=g.position();
            Vec3 desired=origin.add(toMinecraft(p.position())),focus=origin.add(toMinecraft(p.focus()));
            Vec3 towardFocus=focus.subtract(desired).normalize();
            var contact=ArenaCameraCollisionAdapter.clip(mc.level,g,focus,desired,towardFocus,UNITS);
            controller.updateObstruction(contact.pushRaw());
            history[i]=controller.snapshot();
        }
    }

    /** Event 0x38 explosion shockwave when a nearby non-local unit is destroyed. */
    public static void onUnitDestructionExplosion(dev.capsulearena.network.UnitDestructionPayload payload) {
        if (payload == null || owner == null || !owner.isAlive() || controller == null) return;
        if (owner.getUUID().equals(payload.actorUuid())) return;
        float distRaw = (float) (payload.soundPosition().distanceTo(owner.position()) * UNITS);
        controller.triggerExplosionShake(distRaw);
    }

    public static Vec3 lastShakeOffset() { return lastShakeOffset; }
    public static long shakeTriggerCount() { return controller == null ? 0L : controller.shakeTriggerCount(); }

    public static boolean suppressesPrimaryAim(UnitEntity unit) {
        // The ordinary rear ray becomes available again on the next rendered frame.
        return unit == owner && (frontView || renderedOrbitOwner == unit && renderedFrontView);
    }

    /** Ordinary states represented by the source camera's held-action branch. */
    private static boolean ordinaryFrontViewAllowed(AttackState attack) {
        return switch (attack) {
            case IDLE, LOCK_ON, RANGE_ATTACK, RANGE_RECOVERY, MELEE_TRACKING, MELEE_ATTACK, MELEE_RECOVERY -> true;
            default -> false;
        };
    }

    private static SourceOrbitCamera.Angles presentationAngles(SourceOrbitCamera.Angles angles) {
        return frontView ? angles.frontView() : angles;
    }

    public static void enterMeleeLockMode(UnitEntity unit) {
        var player = Minecraft.getInstance().player;
        if (player != null && player.getVehicle() == unit) meleeLockOwner = unit;
    }

    private static UnitEntity mountedUnit(Minecraft mc) {
        if (mc.level != null && mc.player != null && mc.player.getVehicle() instanceof UnitEntity unit
                && unit.hasAppliedUnitDefinition()) {
            return unit;
        }
        return null;
    }

    private static void prepareOwner(UnitEntity unit) {
        var next = SourceCameraProfiles.require(unit.getUnitId());
        float nextScale = unit.getSourceSpeedMultiplier();
        if (owner != unit || controller == null) {
            lastViewObservation = null;
            renderedOrbitOwner = null;
            owner = unit;
            profile = next;
            scale = nextScale;
            controller = new SourceOrbitCamera(profile, scale);
            var angles = commandAngles(1);
            lockFollow = new SourceOrbitCamera.LockFollow(angles);
            filteredView = false;
            scopeSequence = -1;
            cameraScoped = cameraScopeProjected = false;
            frontView = renderedFrontView = false;
            var initial = controller.snapshot();
            for (int i = 0; i < history.length; i++) {
                history[i] = initial;
                angleHistory[i] = angles;
                shakeRightHistory[i] = 0.0f;
                shakeYHistory[i] = 0.0f;
            }
            tickEndCommandAngles = angles;
            lastShakeOffset = Vec3.ZERO;
        } else if (!next.equals(profile) || Float.floatToIntBits(scale) != Float.floatToIntBits(nextScale)) {
            profile = next;
            scale = nextScale;
            controller.setProfile(profile, scale);
        }
    }

    public record View(Vec3 position, float yaw, float pitch, Vec3 direction) {}
    /**493F30 ->6703A0/6D6E40 uses BE38F0's pending-first descriptor query. */
    public static boolean forwardBoostRequested(MovementFSM movement){
        return movement!=null&&movement.isEffectiveState(MovementState.BOOST_DASH)&&movement.getBoostDirection()==1;
    }

    public static View view(Camera camera,float partial) {
        renderedOrbitOwner=null;
        renderedFrontView = false;
        var special=ArenaSpecialCameraController.view(camera,partial);
        if(special!=null){
            lastViewObservation=null;
            // This counter is also the renderer's monotonic world-frame clock.
            // A cinematic camera must not freeze CSwordLight/ZFX updates merely
            // because the ordinary orbit branch returned early.
            lastPosition=special.position();lastDirection=special.direction();
            appliedFrames++;return special;
        }
        Minecraft mc=Minecraft.getInstance();
        UnitEntity unit = mountedUnit(mc);
        if (unit == null || camera.getEntity() != mc.player) return null;
        // The mount packet can arrive after ClientTickEvent.Post, before the next frame.
        if (owner != unit || controller == null) prepareOwner(unit);
        float sub=Mth.clamp(partial,0,1)*3;
        int index=Math.min(2,(int)sub);
        var state=SourceOrbitCamera.interpolate(history[index],history[index+1],sub-index);
        boolean observe=Boolean.getBoolean("capsulearena.tests.enabled");
        var angles = filteredView
                ? angleHistory[index].interpolate(angleHistory[index + 1], sub - index)
                : commandAngles(partial);
        if (filteredView && !ArenaMouseInputController.autoLockHeld(mc, owner)
                && meleeLockOwner != owner && owner.getLocalMeleeStart() == null
                && ArenaMouseInputController.ownsOrientation(owner) && tickEndCommandAngles != null) {
            float liveYaw = ArenaMouseInputController.yaw();
            float livePitch = ArenaMouseInputController.pitch();
            float dyawRad = (float) Math.toRadians(Mth.wrapDegrees(
                    (float) Math.toDegrees(liveYaw - tickEndCommandAngles.yaw())));
            float dpitchRad = livePitch - tickEndCommandAngles.pitch();
            angles = new SourceOrbitCamera.Angles(angles.yaw() + dyawRad,
                    Mth.clamp(angles.pitch() + dpitchRad,
                            SourceCameraInputKernel.PITCH_MIN, SourceCameraInputKernel.PITCH_MAX));
        }
        observedYaw=angles.yaw();
        observedPitch=angles.pitch();
        observedMouseOwned=ArenaMouseInputController.ownsOrientation(owner);
        renderedFrontView = frontView && ClientSetup.FRONT_VIEW_KEY.isDown();
        if (renderedFrontView) angles = angles.frontView();
        var p=SourceOrbitCamera.pose(state,angles.yaw(),angles.pitch(),new SourceOrbitCamera.Vector(0,0,0));
        Vec3 origin=new Vec3(Mth.lerp(partial,owner.xo,owner.getX()),
                Mth.lerp(partial,owner.yo,owner.getY()),Mth.lerp(partial,owner.zo,owner.getZ()));
        Vec3 position=origin.add(toMinecraft(p.position()));
        Vec3 direction=new Vec3(-p.direction().x(),p.direction().y(),p.direction().z()).normalize();
        float shakeRightRaw = Mth.lerp(sub - index, shakeRightHistory[index], shakeRightHistory[index + 1]);
        float shakeYRaw = Mth.lerp(sub - index, shakeYHistory[index], shakeYHistory[index + 1]);
        if (shakeRightRaw != 0.0f || shakeYRaw != 0.0f) {
            Vec3 right = direction.cross(new Vec3(0, 1, 0));
            right = right.lengthSqr() > 1.0E-6 ? right.normalize() : new Vec3(1, 0, 0);
            lastShakeOffset = right.scale(shakeRightRaw / UNITS).add(0.0, shakeYRaw / UNITS, 0.0);
            position = position.add(lastShakeOffset);
        } else {
            lastShakeOffset = Vec3.ZERO;
        }
        Vec3 desiredPosition=position;
        // Voxel adapter traces focus -> eye, including source floor +10 margin.
        // This is not a claim of native scene OBB/terrain-triangle parity.
        Vec3 focus=origin.add(toMinecraft(p.focus()));
        position=ArenaCameraCollisionAdapter.clip(mc.level,owner,focus,position,direction,UNITS).position();
        float yaw=(float)Math.toDegrees(Math.atan2(-direction.x,direction.z));
        float pitch=(float)-Math.toDegrees(Math.atan2(direction.y,Math.hypot(direction.x,direction.z)));
        lastPosition=position;lastDirection=direction;appliedFrames++;
        renderedOrbitOwner=owner;
        if(observe)lastViewObservation=new ViewObservation(owner.getUUID().toString(),mc.level.getGameTime(),partial,
                origin,state,angles.yaw(),angles.pitch(),observedMouseOwned,
                observedMoveCurrent,observedMovePending,observedBoostDirection,observedZoomRequest,desiredPosition,position,direction);
        return new View(position,yaw,pitch,direction);
    }

    /** Pitch command that produced the ordinary camera frame currently in use. */
    static float renderedOrbitPitch(UnitEntity unit) {
        return renderedOrbitOwner==unit ? observedPitch : Float.NaN;
    }

    private static SourceOrbitCamera.Angles commandAngles(float partial) {
        Minecraft mc=Minecraft.getInstance();
        float yaw=(float)Math.toRadians(Mth.rotLerp(partial,owner.yRotO,owner.getYRot()));
        float pitch;boolean mouseOwned=ArenaMouseInputController.ownsOrientation(owner);
        if(mouseOwned) {
            yaw=ArenaMouseInputController.yaw();pitch=ArenaMouseInputController.pitch();
        }else{
            // Explicit external-view bridge; baseline native mouse input uses
            // its own latched orientation above, not a second sensitivity curve.
            pitch=(float)Math.toRadians(mc.player.getViewXRot(partial))+SourceOrbitCamera.DEFAULT_PITCH;
            pitch=Mth.clamp(pitch,SourceCameraInputKernel.PITCH_MIN,SourceCameraInputKernel.PITCH_MAX);
        }
        var start = owner.getLocalMeleeStart();
        if (start != null) yaw = (float)Math.toRadians(start.heading(owner.tickCount));
        return new SourceOrbitCamera.Angles(yaw,pitch);
    }
    private static Vec3 toMinecraft(SourceOrbitCamera.Vector v) { return new Vec3(-v.x()/UNITS,v.y()/UNITS,v.z()/UNITS); }
    public static boolean active() {
        Minecraft mc=Minecraft.getInstance();
        return ArenaSpecialCameraController.active() || mountedUnit(mc) != null;
    }
    public static float nearPlane(float vanilla) { return active()?SourceOrbitCamera.NEAR_RAW/UNITS:vanilla; }
    public static float fov(float partial) {
        if(ArenaSpecialCameraController.active())return ArenaSpecialCameraController.fov(partial);
        if (controller == null || mountedUnit(Minecraft.getInstance()) != owner) return SourceOrbitCamera.DEFAULT_FOV;
        float sub=Mth.clamp(partial,0,1)*3;
        int index=Math.min(2,(int)sub);
        return SourceOrbitCamera.interpolate(history[index],history[index+1],sub-index).fov();
    }
    public static long appliedFrames() { return appliedFrames; }
    public static Vec3 lastPosition() { return lastPosition; }
    public static Vec3 lastDirection() { return lastDirection; }

    /** The last ordinary three-axis view of this pilot, separate from cinematic cameras. */
    public static Vec3 movementView(UnitEntity unit) {
        return renderedOrbitOwner == unit ? lastDirection : null;
    }
    public static SourceOrbitCamera.Snapshot snapshot() { return controller==null?null:controller.snapshot(); }
    public static void observeProjection(org.joml.Matrix4f projection,float far) {
        lastProjectionNative=active();lastProjectionM32=projection.m32();lastProjectionM11=projection.m11();
        lastProjectionFar=far;projectionFrames++;
    }
    public static long projectionFrames() { return projectionFrames; }
    public static float lastProjectionM32() { return lastProjectionM32; }
    public static float lastProjectionFar() { return lastProjectionFar; }
    public static float lastProjectionM11() { return lastProjectionM11; }
    public static boolean lastProjectionNative() { return lastProjectionNative; }
}
