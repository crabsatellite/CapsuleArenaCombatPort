package dev.capsulearena.client.input;

import dev.capsulearena.movement.SourceDirectionalInput;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Captures intra-tick GLFW key press and release edges for movement and side-thrust keys so
 * sub-50ms flicks (e.g. run-to-boost release+repress or crisp taps) survive 20 Hz Minecraft
 * tick boundaries onto the 60 Hz (3 substeps/tick) source input sampler.
 *
 * <p>When zero GLFW events fired during a tick (e.g. synthetic {@code KeyMapping.setDown}
 * in automated tests), callers fall back cleanly to vanilla {@code KeyMapping.isDown()}.</p>
 */
public final class SourcePilotKeyTransitions {
    public static final int DASH_LEFT = 1 << 4;
    public static final int DASH_RIGHT = 1 << 5;
    public static final int JUMP = 1 << 6;

    private record Event(int mask, boolean pressed, long nanos) {}

    public record Substeps(
            boolean hasDirectionalTransitions,
            int pressed0, int held0,
            int pressed1, int held1,
            int pressed2, int held2,
            boolean quickLeftEdge,
            boolean quickRightEdge,
            boolean jumpPressedInTick,
            boolean jumpReleasedInTick,
            boolean jumpPressedAfterReleaseInTick) {}

    private static final List<Event> EVENTS = new ArrayList<>(16);
    private static long tickWindowStartNanos = System.nanoTime();
    private static int knownHeldAtWindowStart;
    private static boolean hasWindowStartState;

    private SourcePilotKeyTransitions() {}

    public static synchronized void recordKey(Minecraft mc, int key, int scan, int action) {
        if (mc == null || mc.options == null || mc.screen != null) return;
        if (action != GLFW.GLFW_PRESS && action != GLFW.GLFW_RELEASE) return;
        int bit = matchBit(mc, key, scan);
        if (bit == 0) return;
        if (!hasWindowStartState) {
            knownHeldAtWindowStart = currentPhysicalMask(mc);
            tickWindowStartNanos = System.nanoTime();
            hasWindowStartState = true;
        }
        EVENTS.add(new Event(bit, action == GLFW.GLFW_PRESS, System.nanoTime()));
    }

    public static synchronized void clear() {
        EVENTS.clear();
        hasWindowStartState = false;
        knownHeldAtWindowStart = 0;
        tickWindowStartNanos = System.nanoTime();
    }

    public static synchronized Substeps drainForTick(Minecraft mc) {
        int currentMask = currentPhysicalMask(mc);
        if (EVENTS.isEmpty()) {
            knownHeldAtWindowStart = currentMask;
            tickWindowStartNanos = System.nanoTime();
            hasWindowStartState = true;
            return new Substeps(false, 0, currentMask & 0x0F, 0, currentMask & 0x0F,
                    0, currentMask & 0x0F, false, false, false, false, false);
        }

        long now = System.nanoTime();
        long span = Math.max(1L, now - tickWindowStartNanos);
        boolean anyDirectional = false;
        boolean quickLeftEdge = false;
        boolean quickRightEdge = false;
        boolean jumpPressedInTick = false;
        boolean jumpReleasedInTick = false;
        boolean jumpPressedAfterReleaseInTick = false;
        boolean jumpWasReleasedOrUp = (knownHeldAtWindowStart & JUMP) == 0;

        int[] substepPressed = new int[3];
        int[] substepReleased = new int[3];
        int seenPressedBits = 0;
        int seenReleasedBits = 0;
        int dirEventCount = 0;
        for (Event e : EVENTS) {
            int dirBit = e.mask & 0x0F;
            if (dirBit != 0) {
                dirEventCount++;
                if (e.pressed) seenPressedBits |= dirBit;
                else seenReleasedBits |= dirBit;
            }
            if (e.pressed && (e.mask & DASH_LEFT) != 0) quickLeftEdge = true;
            if (e.pressed && (e.mask & DASH_RIGHT) != 0) quickRightEdge = true;
            if ((e.mask & JUMP) != 0) {
                if (e.pressed) {
                    jumpPressedInTick = true;
                    if (jumpWasReleasedOrUp) {
                        jumpPressedAfterReleaseInTick = true;
                    }
                } else {
                    jumpReleasedInTick = true;
                    jumpWasReleasedOrUp = true;
                }
            }
            double fraction = Math.max(0.0, Math.min(0.999, (double) (e.nanos - tickWindowStartNanos) / (double) span));
            int bucket = Math.min(2, Math.max(0, (int) (fraction * 3.0)));
            if (e.pressed) {
                substepPressed[bucket] |= dirBit;
                substepReleased[bucket] &= ~dirBit;
            } else {
                substepReleased[bucket] |= dirBit;
                substepPressed[bucket] &= ~dirBit;
            }
        }
        // Only engage substep distribution when intra-tick press+release toggles occurred;
        // single inter-tick edges must apply at substep 0 without end-of-tick timestamp delay.
        anyDirectional = (seenPressedBits & seenReleasedBits) != 0 || dirEventCount > 1;

        int runningHeld = knownHeldAtWindowStart & 0x0F;
        int[] heldOut = new int[3];
        int[] pressedOut = new int[3];
        for (int s = 0; s < 3; s++) {
            int p = substepPressed[s];
            int r = substepReleased[s];
            int h = (runningHeld & ~r) | p;
            pressedOut[s] = p & ~runningHeld;
            // Release-then-repress inside the exact same substep still registers a pressed edge.
            if ((p & runningHeld) != 0 && (r & p) == 0) {
                pressedOut[s] |= p;
            }
            heldOut[s] = h;
            runningHeld = h;
        }
        // Reconcile last substep with physical key state so synthetic or missed releases cannot linger.
        int physicalDir = currentMask & 0x0F;
        pressedOut[2] |= (physicalDir & ~heldOut[2]);
        heldOut[2] = physicalDir;
        pressedOut[0] &= heldOut[0];
        pressedOut[1] &= heldOut[1];
        pressedOut[2] &= heldOut[2];

        EVENTS.clear();
        knownHeldAtWindowStart = currentMask;
        tickWindowStartNanos = now;
        hasWindowStartState = true;

        return new Substeps(anyDirectional,
                pressedOut[0], heldOut[0],
                pressedOut[1], heldOut[1],
                pressedOut[2], heldOut[2],
                quickLeftEdge, quickRightEdge,
                jumpPressedInTick, jumpReleasedInTick, jumpPressedAfterReleaseInTick);
    }

    private static int currentPhysicalMask(Minecraft mc) {
        if (mc == null || mc.options == null) return 0;
        int mask = 0;
        if (mc.options.keyUp.isDown()) mask |= SourceDirectionalInput.FORWARD;
        if (mc.options.keyDown.isDown()) mask |= SourceDirectionalInput.BACKWARD;
        if (mc.options.keyRight.isDown()) mask |= SourceDirectionalInput.RIGHT;
        if (mc.options.keyLeft.isDown()) mask |= SourceDirectionalInput.LEFT;
        if (mc.options.keyDrop.isDown()) mask |= DASH_LEFT;
        if (mc.options.keyInventory.isDown()) mask |= DASH_RIGHT;
        if (mc.options.keyJump.isDown()) mask |= JUMP;
        return mask;
    }

    private static int matchBit(Minecraft mc, int key, int scan) {
        int mask = 0;
        if (mc.options.keyUp.matches(key, scan)) mask |= SourceDirectionalInput.FORWARD;
        if (mc.options.keyDown.matches(key, scan)) mask |= SourceDirectionalInput.BACKWARD;
        if (mc.options.keyRight.matches(key, scan)) mask |= SourceDirectionalInput.RIGHT;
        if (mc.options.keyLeft.matches(key, scan)) mask |= SourceDirectionalInput.LEFT;
        if (mc.options.keyDrop.matches(key, scan)) mask |= DASH_LEFT;
        if (mc.options.keyInventory.matches(key, scan)) mask |= DASH_RIGHT;
        if (mc.options.keyJump.matches(key, scan)) mask |= JUMP;
        return mask;
    }
}
