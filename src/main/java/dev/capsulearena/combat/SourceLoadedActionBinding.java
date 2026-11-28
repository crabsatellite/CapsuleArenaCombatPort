package dev.capsulearena.combat;

import dev.capsulearena.data.SourceAssetIdentity;

/** Qualifies the loaded render assets against one canonical Common binding.
 * This certifies resource projection only: it does NOT certify a live native
 * wrapper, its raw handles, STOPDELAY ownership or constructor/writer history. */
public final class SourceLoadedActionBinding {
    private SourceLoadedActionBinding() { }

    public enum Disposition {
        MATCHED, NONCANONICAL_BINDING, UNRECORDED_MODEL_BYTES, UNRECORDED_ANIMATION_BYTES,
        STALE_MODEL_GENERATION, STALE_ANIMATION_GENERATION, WRONG_MODEL_RESOURCE,
        WRONG_ANIMATION_RESOURCE, MODEL_BYTES_DIFFER, ANIMATION_BYTES_DIFFER, FRAME_DOMAIN_DIFFER,
        TRANSPORT_DOMAIN_DIFFER
    }
    public record Result(Disposition disposition, SourceModelActionCatalog.Binding binding) {
        public boolean matched() { return disposition == Disposition.MATCHED; }
    }
    private static Result rejected(Disposition disposition) { return new Result(disposition, null); }

    public static Result verify(SourceModelActionCatalog catalog, SourceModelActionCatalog.Binding binding,
            SourceAssetIdentity model, SourceAssetIdentity animation, int frames,
            long modelGeneration, long animationGeneration) {
        if (catalog == null || binding == null || !binding.belongsTo(catalog) || binding.profile() == null)
            return rejected(Disposition.NONCANONICAL_BINDING);
        if (model == null) return rejected(Disposition.UNRECORDED_MODEL_BYTES);
        if (animation == null) return rejected(Disposition.UNRECORDED_ANIMATION_BYTES);
        if (model.generation() != modelGeneration) return rejected(Disposition.STALE_MODEL_GENERATION);
        if (animation.generation() != animationGeneration) return rejected(Disposition.STALE_ANIMATION_GENERATION);
        if (!catalog.modelResourcePath().equals(model.packagedResourcePath()))
            return rejected(Disposition.WRONG_MODEL_RESOURCE);
        if (!binding.animationResourcePath().equals(animation.packagedResourcePath()))
            return rejected(Disposition.WRONG_ANIMATION_RESOURCE);
        if (!catalog.modelSha256().equals(model.sha256())) return rejected(Disposition.MODEL_BYTES_DIFFER);
        if (!binding.animationSha256().equals(animation.sha256())) return rejected(Disposition.ANIMATION_BYTES_DIFFER);
        if (frames != binding.inclusiveFrames()) return rejected(Disposition.FRAME_DOMAIN_DIFFER);
        return new Result(Disposition.MATCHED, binding);
    }
}
