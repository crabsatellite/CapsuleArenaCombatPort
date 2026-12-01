package dev.capsulearena.battle;

import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.InputState;
import dev.capsulearena.movement.SourceJumpAttackGates;
import dev.capsulearena.movement.SourceJumpCurve;
import dev.capsulearena.movement.SourceTerrainFlags;

/** Autonomous input adapter using the same source vertical curves as a ridden unit. */
public final class BotJumpControl {
    private boolean active, airborne, originalNoGravity, released;
    private int frames, zeroing;
    private float verticalStep;

    public void tick(UnitEntity actor, InputState input) {
        if (active && airborne && actor.onGround()) clear(actor);
        if (!actor.isAlive() || actor.isSourceRespawning() || actor.isSourceReactionMovementLocked()
                || !actor.getTransformAnimationAction().isBlank()) {
            clear(actor);
            return;
        }
        if (!active && actor.onGround() && input.jumpEdge && SourceJumpAttackGates.groundPress(
                actor.getMovementFSM().getCurrentState().getStateId(),actor.getSyncedAttackFsmState())
                != SourceJumpAttackGates.GroundPress.NONE) {
            active = true; airborne = false; released = false; frames = 0; verticalStep = 0;
            originalNoGravity = actor.isNoGravity();
            zeroing = actor.getSourceAttackJumpZeroingRequests();
        }
        if (!active && !actor.onGround() && actor.sourceMapSpace() != null
                && (actor.getDeltaMovement().y > 0.0
                || actor.level().noCollision(actor, actor.getBoundingBox().move(0.0, -0.08, 0.0)))) {
            active = true; airborne = true; released = true; frames = 0; verticalStep = 0;
            originalNoGravity = actor.isNoGravity();
            zeroing = actor.getSourceAttackJumpZeroingRequests();
        }
        if (!active) return;
        airborne |= !actor.onGround();
        actor.setNoGravity(true);
        int terrain = actor.sourceTerrainFlags();
        if (actor.getSourceAttackJumpZeroingRequests() != zeroing) {
            verticalStep = 0;
            zeroing = actor.getSourceAttackJumpZeroingRequests();
        }
        int hold = actor.getSourceAttackJumpHold();
        double displacement;
        if (hold != 0) {
            var context = new SourceJumpCurve.ReleasedContext(Integer.parseInt(actor.getUnitId()),
                    actor.getSourceTransformIndexRaw(), 9, actor.getSourceEnvironment().inWater(),
                    actor.isSourceSubmerged(), false, hold == 2, false,
                    actor.getSourceGravityScale(), actor.getSourceDiveAccelerationScale(), terrain);
            var tick = SourceJumpCurve.minecraftStoppedTick(verticalStep,context);
            verticalStep = tick.finalSourceStep(); displacement = tick.minecraftDelta();
        } else if (input.jump && !released) {
            displacement = SourceJumpCurve.minecraftTickDelta(frames,
                    (terrain & SourceTerrainFlags.FLIGHT) != 0,actor.getSourceJumpScale());
            frames += SourceJumpCurve.SOURCE_STEPS_PER_MINECRAFT_TICK;
            verticalStep = SourceJumpCurve.sourceVerticalStep(frames,
                    (terrain & SourceTerrainFlags.FLIGHT) != 0,actor.getSourceJumpScale());
        } else {
            released = true;
            var tick = actor.sourceMapSpace() == null && !actor.getSourceEnvironment().inWater()
                    ? SourceJumpCurve.minecraftReleasedTick(verticalStep,actor.getSourceGravityScale(),terrain)
                    : SourceJumpCurve.minecraftReleasedTick(verticalStep,new SourceJumpCurve.ReleasedContext(
                        Integer.parseInt(actor.getUnitId()),actor.getSourceTransformIndexRaw(),
                        actor.getMovementFSM().getCurrentState().getStateId(),actor.getSourceEnvironment().inWater(),
                        actor.isSourceSubmerged(),false,false,false,
                        actor.getSourceGravityScale(),actor.getSourceDiveAccelerationScale(),terrain));
            verticalStep = tick.finalSourceStep(); displacement = tick.minecraftDelta();
        }
        if (actor.verticalCollision && verticalStep > 0 && airborne) {
            released = true; verticalStep = 0; displacement = 0;
        }
        var velocity = actor.getDeltaMovement();
        actor.setDeltaMovement(velocity.x,displacement,velocity.z);
        actor.hasImpulse = true;
    }

    /** The bound space adapter is executing the released Jump update's vertical curve. */
    public boolean ownsReleasedSpaceJump(UnitEntity actor) {
        return active && airborne && released && !actor.onGround() && actor.sourceMapSpace()!=null
                && actor.getSourceAttackJumpHold()==0 && !actor.isSourceReactionMovementLocked()
                && actor.getTransformAnimationAction().isBlank();
    }

    public void clear(UnitEntity actor) {
        if (active) {
            actor.setNoGravity(originalNoGravity);
            if (!originalNoGravity && actor.onGround() && actor.getDeltaMovement().y == 0.0) {
                var velocity = actor.getDeltaMovement();
                actor.setDeltaMovement(velocity.x, -0.0784, velocity.z);
            }
        }
        active = airborne = released = false;
        verticalStep = 0; frames = 0;
    }
}
