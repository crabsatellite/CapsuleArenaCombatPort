package dev.capsulearena.client.render;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.format.ZoaMaterial;
import org.jetbrains.annotations.Nullable;

/**
 * Rendering decisions derived from a {@link ZoaMaterial}.
 * <p>
 * {@link ZoaMaterial} is a pure data record; this class wraps it with all
 * render-time choices already computed (blend mode, emissive flag, packed
 * color, texture location, render type) so the renderer can call
 * {@link #getRenderType()} and {@link #getLightLevel()} without re-evaluating
 * material floats per frame.
 * <p>
 * Decision rules (matching original material conventions observed in the engine):
 * <ol>
 *   <li><b>Emissive</b>: {@code emissiveR|G|B > 0.1} AND {@code diffuseR+G+B < 0.1}.
 *       Emissive materials use the emissive color as vertex tint and request
 *       full-bright light ({@code 0x00F000F0}). DrawStyle maps to {@link BlendMode#ADDITIVE}.</li>
 *   <li><b>Alpha blend</b>: {@code diffuseA < 0.95}. Standard transparency.
 *       DrawStyle maps to {@link BlendMode#ALPHA_BLEND}.</li>
 *   <li><b>Opaque</b>: everything else. Solid geometry, depth write ON.</li>
 * </ol>
 * <p>
 * Packed color format: {@code ARGB} (Minecraft's standard for vertex color).
 */
public final class ArenaMaterialProperties {

    // =========================================================================
    // Thresholds (tunable)
    // =========================================================================

    /**
     * Emissive channel sum threshold: if any individual RGB channel exceeds this
     * value the material is considered to have an emissive component.
     * Mirrors {@code BakedArenaModel.isEmissiveMaterial()} logic.
     */
    private static final float EMISSIVE_THRESHOLD = 0.1f;

    /**
     * Diffuse alpha threshold below which the material is treated as translucent.
     * 0.95 gives a small buffer for materials that are nominally "1.0" but have
     * floating-point imprecision in the binary data.
     */
    private static final float ALPHA_THRESHOLD = 0.95f;

    /**
     * Minimum diffuse RGB sum for a material to be considered non-black.
     * Materials below this with non-zero emissive are flagged emissive.
     */
    private static final float DIFFUSE_DARK_THRESHOLD = 0.1f;

    /**
     * Packed light value for full-bright emissive parts.
     * Format matches Minecraft's packed light: {@code (blockLight << 4) | (skyLight << 20)}.
     * Value {@code 0x00F000F0} = sky=15, block=15 → maximum brightness.
     */
    public static final int EMISSIVE_LIGHT_LEVEL = 0x00F000F0;

    // =========================================================================
    // Fields
    // =========================================================================

    /** Original material data from the .mod file. */
    private final ZoaMaterial material;

    /** Resolved blend mode for this material. */
    private final BlendMode blendMode;

    /**
     * True if this material uses emissive rendering (non-zero emissive RGB
     * combined with near-black diffuse).
     * Emissive parts (eyes, camera sensors, thruster nozzles) glow regardless
     * of scene lighting.
     */
    private final boolean isEmissive;

    /**
     * True if the diffuse alpha is below {@link #ALPHA_THRESHOLD}, meaning
     * this material has partial transparency.
     */
    private final boolean hasAlpha;

    /**
     * Packed ARGB color to pass as vertex color.
     * For emissive materials this is derived from the emissive RGBA;
     * for normal materials from the diffuse RGBA.
     */
    private final int packedColor;

    /**
     * Resolved {@link ResourceLocation} for the material texture, or {@code null}
     * if the material has no texture path (use unit's primary texture instead).
     */
    @Nullable
    private final ResourceLocation textureLoc;

    // =========================================================================
    // Constructor (private — use factory)
    // =========================================================================

    private ArenaMaterialProperties(ZoaMaterial material, BlendMode blendMode,
                                    boolean isEmissive, boolean hasAlpha,
                                    int packedColor, @Nullable ResourceLocation textureLoc) {
        this.material    = material;
        this.blendMode   = blendMode;
        this.isEmissive  = isEmissive;
        this.hasAlpha    = hasAlpha;
        this.packedColor = packedColor;
        this.textureLoc  = textureLoc;
    }

    // =========================================================================
    // Factory
    // =========================================================================

    /**
     * Derive rendering properties from a raw {@link ZoaMaterial}.
     * <p>
     * Decision order (first match wins):
     * <ol>
     *   <li>emissive RGB &gt; threshold AND diffuse sum &lt; dark threshold → {@link BlendMode#ADDITIVE}</li>
     *   <li>diffuse alpha &lt; {@link #ALPHA_THRESHOLD} → {@link BlendMode#ALPHA_BLEND}</li>
     *   <li>otherwise → {@link BlendMode#OPAQUE}</li>
     * </ol>
     *
     * @param mat     the source material record
     * @param modelId model identifier string used for ResourceLocation namespace
     *                (currently unused but kept for future per-model overrides)
     * @return fully-computed material properties, never null
     */
    public static ArenaMaterialProperties from(ZoaMaterial mat, @SuppressWarnings("unused") String modelId) {
        // ---- Emissive check ----
        // Mirrors BakedArenaModel.isEmissiveMaterial(): near-black diffuse + non-zero emissive
        float diffuseSum = mat.diffuseR() + mat.diffuseG() + mat.diffuseB();
        float emissiveSum = mat.emissiveR() + mat.emissiveG() + mat.emissiveB();
        boolean emissive = (diffuseSum < DIFFUSE_DARK_THRESHOLD) && (emissiveSum > EMISSIVE_THRESHOLD);

        // ---- Transparency check ----
        boolean hasAlpha = mat.diffuseA() < ALPHA_THRESHOLD;

        // ---- Blend mode selection ----
        BlendMode blendMode;
        if (emissive) {
            // Emissive parts use additive blending: they add light to the scene
            // matching the original's DrawStyle 3 (Translucent / SRC_ALPHA+ONE) for glow effects
            blendMode = BlendMode.ADDITIVE;
        } else if (hasAlpha) {
            // Partially transparent: standard SRC_ALPHA / ONE_MINUS_SRC_ALPHA
            // matching original DrawStyle 1 (AlphaBlend)
            blendMode = BlendMode.ALPHA_BLEND;
        } else {
            blendMode = BlendMode.OPAQUE;
        }

        // ---- Packed color ----
        // Emissive: use emissive RGBA as the vertex tint color
        // Normal: use diffuse RGBA
        int packed;
        if (emissive) {
            packed = packColor(mat.emissiveR(), mat.emissiveG(), mat.emissiveB(), mat.emissiveA());
        } else {
            packed = packColor(mat.diffuseR(), mat.diffuseG(), mat.diffuseB(), mat.diffuseA());
        }

        // ---- Texture location ----
        ResourceLocation texLoc = TextureResolver.resolve(mat.texturePath());

        return new ArenaMaterialProperties(mat, blendMode, emissive, hasAlpha, packed, texLoc);
    }

    // =========================================================================
    // Accessors
    // =========================================================================

    /** Returns the original {@link ZoaMaterial} this was derived from. */
    public ZoaMaterial getMaterial() {
        return material;
    }

    /** Returns the resolved {@link BlendMode} for this material. */
    public BlendMode getBlendMode() {
        return blendMode;
    }

    /**
     * Returns true if this material is emissive (self-illuminated).
     * Emissive materials ignore scene lighting and glow at full brightness.
     * Examples: eye cameras, sensor arrays, thruster nozzle glow.
     */
    public boolean isEmissive() {
        return isEmissive;
    }

    /**
     * Returns true if this material has partial transparency (diffuse alpha &lt; 1).
     * Examples: visor glass, cockpit windows, translucent armour panels.
     */
    public boolean hasAlpha() {
        return hasAlpha;
    }

    /**
     * Returns the packed ARGB vertex color for this material.
     * For emissive materials this uses the emissive RGBA;
     * for normal materials the diffuse RGBA.
     * Format: {@code (A << 24) | (R << 16) | (G << 8) | B}.
     */
    public int getPackedColor() {
        return packedColor;
    }

    /**
     * Returns the resolved texture {@link ResourceLocation}, or {@code null}
     * if the material has no texture path.
     * A null texture path means this material draws with the unit's primary texture.
     */
    @Nullable
    public ResourceLocation getTextureLoc() {
        return textureLoc;
    }

    /**
     * Returns the Minecraft packed light value for this material.
     * <p>
     * Emissive materials return {@link #EMISSIVE_LIGHT_LEVEL} ({@code 0x00F000F0}),
     * which forces maximum brightness regardless of scene lighting.
     * Non-emissive materials return {@code -1} as a sentinel; the caller should
     * substitute the actual {@code packedLight} value from the render context.
     *
     * @return {@link #EMISSIVE_LIGHT_LEVEL} for emissive materials, {@code -1} otherwise
     */
    public int getLightLevel() {
        return isEmissive ? EMISSIVE_LIGHT_LEVEL : -1;
    }

    /**
     * Resolves the effective packed light value, substituting the scene light
     * when this material is not emissive.
     *
     * @param scenePackedLight the {@code packedLight} argument from the entity renderer
     * @return {@link #EMISSIVE_LIGHT_LEVEL} for emissive materials, {@code scenePackedLight} otherwise
     */
    public int resolveLight(int scenePackedLight) {
        return isEmissive ? EMISSIVE_LIGHT_LEVEL : scenePackedLight;
    }

    /**
     * Returns the appropriate {@link RenderType} for this material, using the
     * resolved texture location.
     * If no texture is present on the material, the caller supplies the unit's
     * primary texture via {@link #getRenderType(ResourceLocation)}.
     *
     * @param primaryTexture unit primary texture to use if {@link #getTextureLoc()} is null
     * @return appropriate RenderType
     */
    public RenderType getRenderType(ResourceLocation primaryTexture) {
        ResourceLocation tex = (textureLoc != null) ? textureLoc : primaryTexture;
        return ArenaRenderTypes.forBlendMode(blendMode, tex);
    }

    /**
     * Returns the appropriate {@link RenderType} for this material.
     * Requires that {@link #getTextureLoc()} is non-null; otherwise throws.
     * Prefer {@link #getRenderType(ResourceLocation)} in most cases.
     *
     * @return appropriate RenderType
     * @throws IllegalStateException if no texture is set on this material
     */
    public RenderType getRenderType() {
        if (textureLoc == null) {
            throw new IllegalStateException(
                    "Material " + material.index() + " has no texture; use getRenderType(ResourceLocation) instead");
        }
        return ArenaRenderTypes.forBlendMode(blendMode, textureLoc);
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    /**
     * Pack four 0..1 float color components into a single ARGB int.
     * Alpha defaults to 255 (fully opaque) if the source alpha rounds to 0
     * to avoid invisible geometry from malformed materials.
     */
    private static int packColor(float r, float g, float b, float a) {
        int ri = clampByte(r);
        int gi = clampByte(g);
        int bi = clampByte(b);
        int ai = clampByte(a);
        if (ai == 0 && ri == 0 && gi == 0 && bi == 0) {
            // All-zero material: treat as white opaque (texture shows through)
            return 0xFFFFFFFF;
        }
        if (ai == 0) ai = 255;
        return (ai << 24) | (ri << 16) | (gi << 8) | bi;
    }

    /** Convert a 0..1 float to a clamped 0..255 int. */
    private static int clampByte(float f) {
        return Math.max(0, Math.min(255, Math.round(f * 255.0f)));
    }

    @Override
    public String toString() {
        return "ArenaMaterialProperties{index=" + material.index()
                + ", blend=" + blendMode
                + ", emissive=" + isEmissive
                + ", hasAlpha=" + hasAlpha
                + ", tex=" + textureLoc + '}';
    }
}
