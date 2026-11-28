package dev.capsulearena.vfx;

/** C57A20 cases 3/7 select one common resource and require its +F8 parent.
 * BECF60 then requires an exact model-node name; BEA680 clears that selected
 * child's parent even if the requested existing node differs from its old one.
 * Paths, case folding and the old attachment-name equality are not gates.
 * Native scene-list scheduling is separate from this MC ownership adapter. */
public final class SourceObsEffectDetachPolicy {
    private SourceObsEffectDetachPolicy() { }
    /** C5ABD0 dispatches all negative initialization targets to ThisEvent;
     * C59700 dispatches only -1 there during ordinary playback. Neither
     * ChildEvent nor GlobalEvent defines a detach case. */
    public static boolean isModelEvent(int resourceIndex, boolean initialization) {
        return initialization ? resourceIndex < 0 : resourceIndex == -1;
    }
    public static boolean mayDetach(boolean hasParent, boolean exactNodePresent) {
        return hasParent && exactNodePresent;
    }
}
