package dev.capsulearena.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.client.model.BakedArenaModel;

import java.util.ArrayList;
import java.util.List;

/**
 * Groups mesh draws by render type to minimise RenderType thrashing during
 * entity rendering.
 * <p>
 * <b>Problem with the current UnitMeshRenderer approach:</b><br>
 * The renderer iterates bones, then groups within each bone. Because opaque and
 * translucent groups are interleaved per-bone, the active RenderType switches
 * repeatedly: opaque → translucent → opaque → additive → opaque …  Each switch
 * flushes and re-allocates a vertex buffer, and translucent buffers uploaded
 * before opaque ones can produce incorrect depth sorting.
 * <p>
 * <b>Solution — multi-pass batching matching the original's CRenderer passes:</b><br>
 * Observed in {@code chunk_004.c CRenderer} rendering loop:
 * <ol>
 *   <li><b>Opaque pass</b> — depth write ON, no blending. All solid geometry
 *       renders first to fill the depth buffer correctly.</li>
 *   <li><b>Alpha-blend pass</b> — depth write OFF, SRC_ALPHA/ONE_MINUS_SRC_ALPHA.
 *       Submitted through Minecraft's translucent buffer so it can sort at upload.</li>
 *   <li><b>Additive pass</b> — depth write OFF, SRC_ALPHA/ONE (order-independent).
 *       Beam sabers, thruster glow, emissive effects.</li>
 *   <li><b>Modulated pass</b> — depth write OFF, DESTCOLOR/ZERO (multiply).
 *       Shadow/darkening overlays.</li>
 * </ol>
 * <p>
 * Usage per render frame:
 * <pre>{@code
 *   MaterialBatcher batcher = new MaterialBatcher(unitPrimaryTexture);
 *   for (BakedBone bone : model.getMeshBones()) {
 *       float[] worldTM = binding.getCorrectedWorldTM(bone.name);
 *       for (BakedMeshGroup group : bone.meshGroups) {
 *           ArenaMaterialProperties props = matPropsCache.get(group);
 *           batcher.addMeshGroup(bone, group, worldTM, props);
 *       }
 *   }
 *   batcher.flush(poseStack.last(), bufferSource, packedLight, overlay);
 *   batcher.clear();
 * }</pre>
 */
public final class MaterialBatcher {

    // =========================================================================
    // Draw record
    // =========================================================================

    /**
     * A single deferred draw: one {@link BakedArenaModel.BakedMeshGroup} with its
     * resolved bone transform and material properties.
     */
    private static final class DrawEntry {
        final BakedArenaModel.BakedMeshGroup group;
        /** Bone world transform (DX row-major 4×4, 16 floats). */
        final float[] worldTM;
        final ArenaMaterialProperties material;

        DrawEntry(BakedArenaModel.BakedMeshGroup group,
                  float[] worldTM,
                  ArenaMaterialProperties material) {
            this.group    = group;
            this.worldTM  = worldTM;
            this.material = material;
        }
    }

    // =========================================================================
    // Render pass buckets (one list per blend mode)
    // =========================================================================

    /** Pass 1 — opaque geometry, depth write ON. */
    private final List<DrawEntry> opaqueEntries     = new ArrayList<>();
    /** Pass 2 — alpha-blended geometry, depth write OFF, back-to-front preferred. */
    private final List<DrawEntry> alphaBlendEntries = new ArrayList<>();
    /** Pass 3 — additive geometry, depth write OFF, order-independent. */
    private final List<DrawEntry> additiveEntries   = new ArrayList<>();
    /** Pass 4 — modulated (multiply) geometry, depth write OFF. */
    private final List<DrawEntry> modulatedEntries  = new ArrayList<>();
    /** Pass 5 - darken geometry, depth write OFF, blend op MIN. */
    private final List<DrawEntry> darkenEntries     = new ArrayList<>();
    /** Pass 6 - brighten geometry, depth write OFF, blend op MAX. */
    private final List<DrawEntry> brightenEntries   = new ArrayList<>();

    /**
     * Unit primary texture used by model materials that omit a per-material texture path.
     */
    private final ResourceLocation primaryTexture;

    // =========================================================================
    // Constructor
    // =========================================================================

    /** @param primaryTexture the unit's primary texture ResourceLocation */
    public MaterialBatcher(ResourceLocation primaryTexture) {
        this.primaryTexture = primaryTexture;
    }

    // =========================================================================
    // Public API
    // =========================================================================

    /**
     * Adds one mesh group to the appropriate render-pass bucket.
     * <p>
     * The bucket is chosen solely by {@link BlendMode}:
     * OPAQUE → pass 1, ALPHA_BLEND → pass 2, ADDITIVE → pass 3, MODULATED → pass 4.
     * DARKEN maps to pass 5 and BRIGHTEN maps to pass 6.
     *
     * @param bone     the bone that owns this mesh group (used only for the name
     *                 in potential future debug output; not stored)
     * @param group    the mesh group to queue
     * @param worldTM  the bone's current world transform (16-float DX row-major 4×4).
     *                 The array is referenced, not copied — callers must not mutate it
     *                 after this call until after {@link #flush}.
     * @param material resolved material properties for this group
     */
    public void addMeshGroup(BakedArenaModel.BakedBone bone,
                             BakedArenaModel.BakedMeshGroup group,
                             float[] worldTM,
                             ArenaMaterialProperties material) {
        // bone parameter intentionally unused — kept in signature for future
        // debug/labelling use without requiring a signature change
        @SuppressWarnings("unused")
        String boneName = bone.name;

        DrawEntry entry = new DrawEntry(group, worldTM, material);
        switch (material.getBlendMode()) {
            case OPAQUE                  -> opaqueEntries.add(entry);
            case ALPHA_BLEND             -> alphaBlendEntries.add(entry);
            case ADDITIVE                -> additiveEntries.add(entry);
            case MODULATED               -> modulatedEntries.add(entry);
            case DARKEN                  -> darkenEntries.add(entry);
            case BRIGHTEN                -> brightenEntries.add(entry);
        }
    }

    /**
     * Flushes all queued draw entries in pass order:
     * <ol>
     *   <li>Opaque — depth write ON, no blending.</li>
     *   <li>Alpha-blend — depth write OFF.</li>
     *   <li>Additive — depth write OFF, order-independent.</li>
     *   <li>Modulated — depth write OFF, multiply blend.</li>
     * </ol>
     * <p>
     * Within each pass, entries are submitted in the order they were added
     * (bone-hierarchy order from the model file). True back-to-front sorting
     * for the alpha-blend pass is delegated to Minecraft's
     * {@link MultiBufferSource.BufferSource} performs its own sort at flush
     * time for translucent render types.
     * <p>
     * Vertex emission follows the transform convention centralized in
     * {@link ArenaVertexEmitter}: DX row-vector multiply
     * ({@code v' = v * M}), Z-negated at emit time for DX→GL handedness.
     *
     * @param pose         the current PoseStack.Pose (normal + pose matrices)
     * @param bufferSource the frame's MultiBufferSource for RenderType dispatch
     * @param packedLight  scene packed light value from the entity renderer
     * @param overlay      overlay value (hurt flash) from the entity renderer
     */
    public void flush(PoseStack.Pose pose,
                      MultiBufferSource bufferSource,
                      int packedLight,
                      int overlay) {
        // Pass 1: Opaque
        flushPass(opaqueEntries, pose, bufferSource, packedLight, overlay);

        // Pass 2: Alpha-blend
        flushPass(alphaBlendEntries, pose, bufferSource, packedLight, overlay);

        // Pass 3: Additive (order-independent, so no sorting needed)
        flushPass(additiveEntries, pose, bufferSource, packedLight, overlay);

        // Pass 4: Modulated (multiply)
        flushPass(modulatedEntries, pose, bufferSource, packedLight, overlay);

        // Pass 5: Darken (blend op MIN)
        flushPass(darkenEntries, pose, bufferSource, packedLight, overlay);

        // Pass 6: Brighten (blend op MAX)
        flushPass(brightenEntries, pose, bufferSource, packedLight, overlay);
    }

    /**
     * Removes all queued draw entries.
     * Must be called at the end of each frame (after {@link #flush}) to prevent
     * stale draw data accumulating.
     */
    public void clear() {
        opaqueEntries.clear();
        alphaBlendEntries.clear();
        additiveEntries.clear();
        modulatedEntries.clear();
        darkenEntries.clear();
        brightenEntries.clear();
    }

    /**
     * Returns the total number of draw entries across all passes.
     * Useful for debugging/profiling.
     */
    public int totalEntryCount() {
        return opaqueEntries.size()
                + alphaBlendEntries.size()
                + additiveEntries.size()
                + modulatedEntries.size()
                + darkenEntries.size()
                + brightenEntries.size();
    }

    // =========================================================================
    // Internal
    // =========================================================================

    /**
     * Submits all entries in one pass bucket.
     * For each entry, resolves the RenderType and emits all triangles.
     */
    private void flushPass(List<DrawEntry> entries,
                           PoseStack.Pose pose,
                           MultiBufferSource bufferSource,
                           int packedLight,
                           int overlay) {
        for (DrawEntry entry : entries) {
            RenderType renderType = entry.material.getRenderType(primaryTexture);
            // Submission order follows the original pass buckets declared by this batcher.
            VertexConsumer vc = bufferSource.getBuffer(renderType);
            ArenaVertexEmitter.emitGroup(vc, pose, entry.group, entry.worldTM,
                    entry.material.getPackedColor(),
                    entry.material.resolveLight(packedLight),
                    overlay);

            // DX→GL handedness: negate Z in the emitter: pos.z = -wz, normal.z = -wnz.
        }
    }
}
