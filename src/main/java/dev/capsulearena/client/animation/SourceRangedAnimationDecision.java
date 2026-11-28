package dev.capsulearena.client.animation;

import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.combat.SourceModelActionCatalog;

import java.util.Objects;

/**
 * Explicit ordinary RangeInit selection result. A lookup miss retains the
 * selected literal request but has no replacement animation or source clock.
 */
public record SourceRangedAnimationDecision(
        Disposition disposition,
        String action,
        ResourceLocation animation,
        int commandType,
        B39WriterPolicy b39WriterPolicy,
        SourceModelActionCatalog.Binding binding) {

    public enum Disposition {
        PLAY,
        LOOKUP_MISS_RETAIN_RAW,
        UNRESOLVED_ACTION_PROFILE,
        UNSUPPORTED_D8C,
        NOT_APPLICABLE
    }

    /** Authoritative geometric-contact publication for unit+0xD8C. */
    public enum D8cContact {
        CONTACT,
        NO_CONTACT,
        UNKNOWN
    }

    /** Literal RangeInit writes at AttackFSM+0xB39 for the selected branch. */
    public enum B39WriterPolicy {
        SET_ZERO,
        SET_ONE,
        PRESERVE_EXISTING,
        UNRESOLVED_D8C,
        NOT_APPLICABLE
    }

    public SourceRangedAnimationDecision {
        Objects.requireNonNull(disposition, "disposition");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(b39WriterPolicy, "b39WriterPolicy");
        switch (disposition) {
            case PLAY -> {
                if (action.isEmpty() || animation == null || commandType < 2 || commandType > 3
                        || binding == null || !binding.ownsProfile(binding.profile())
                        || !binding.action().equals(action)
                        || !matchesResource(binding,animation)
                        || b39WriterPolicy == B39WriterPolicy.UNRESOLVED_D8C
                        || b39WriterPolicy == B39WriterPolicy.NOT_APPLICABLE)
                    throw new IllegalArgumentException("invalid ranged PLAY decision");
            }
            case LOOKUP_MISS_RETAIN_RAW, UNRESOLVED_ACTION_PROFILE -> {
                if (binding != null || animation != null || commandType < 2 || commandType > 3
                        || (disposition == Disposition.UNRESOLVED_ACTION_PROFILE && action.isEmpty())
                        || b39WriterPolicy == B39WriterPolicy.UNRESOLVED_D8C
                        || b39WriterPolicy == B39WriterPolicy.NOT_APPLICABLE)
                    throw new IllegalArgumentException("invalid ranged unavailable action decision");
            }
            case UNSUPPORTED_D8C -> {
                if (binding != null || !action.isEmpty() || animation != null || commandType != 0
                        || b39WriterPolicy != B39WriterPolicy.UNRESOLVED_D8C)
                    throw new IllegalArgumentException("invalid unsupported D8C decision");
            }
            case NOT_APPLICABLE -> {
                if (binding != null || !action.isEmpty() || animation != null || commandType != 0
                        || b39WriterPolicy != B39WriterPolicy.NOT_APPLICABLE)
                    throw new IllegalArgumentException("invalid not-applicable decision");
            }
        }
    }

    public static boolean matchesResource(SourceModelActionCatalog.Binding binding, ResourceLocation animation) {
        return binding != null && animation != null
                && binding.animationResourcePath().equals("assets/"+animation.getNamespace()+"/"+animation.getPath());
    }

    /** A packaged action binding is selection identity, NOT live raw-slot or
     * STOPDELAY ownership. No label-only PLAY constructor is provided. */
    public static SourceRangedAnimationDecision play(SourceModelActionCatalog.Binding binding, ResourceLocation animation,
            int commandType, B39WriterPolicy b39WriterPolicy) {
        Objects.requireNonNull(binding,"binding");
        return new SourceRangedAnimationDecision(Disposition.PLAY, binding.action(), animation,
                commandType, b39WriterPolicy,binding);
    }

    public static SourceRangedAnimationDecision lookupMiss(String action, int commandType,
            B39WriterPolicy b39WriterPolicy) {
        return new SourceRangedAnimationDecision(Disposition.LOOKUP_MISS_RETAIN_RAW,
                action, null, commandType, b39WriterPolicy,null);
    }

    public static SourceRangedAnimationDecision unresolvedActionProfile(String action, int commandType,
            B39WriterPolicy b39WriterPolicy) {
        return new SourceRangedAnimationDecision(Disposition.UNRESOLVED_ACTION_PROFILE,
                action, null, commandType, b39WriterPolicy, null);
    }

    public static SourceRangedAnimationDecision unsupportedD8c() {
        return new SourceRangedAnimationDecision(Disposition.UNSUPPORTED_D8C,
                "", null, 0, B39WriterPolicy.UNRESOLVED_D8C,null);
    }

    public static SourceRangedAnimationDecision notApplicable() {
        return new SourceRangedAnimationDecision(Disposition.NOT_APPLICABLE,
                "", null, 0, B39WriterPolicy.NOT_APPLICABLE,null);
    }

    /** Compatibility projection. Non-PLAY decisions deliberately remain null. */
    public SourceRangedAnimationSelection selectionOrNull() {
        return disposition == Disposition.PLAY
                ? new SourceRangedAnimationSelection(action, animation, commandType)
                : null;
    }
}
