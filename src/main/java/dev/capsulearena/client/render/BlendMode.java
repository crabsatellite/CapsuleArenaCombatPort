package dev.capsulearena.client.render;

/**
 * Blend modes matching the original's DrawStyle enum from CParticleEmitterCommon.
 * <p>
 * Each value maps to a specific D3D9 render state configuration observed in
 * {@code CRenderer}'s Set*AlphaState family of methods (ZOA engine, chunk_004.c).
 * <p>
 * D3D9 blend reference (from CRenderer decompiled code):
 * <pre>
 *   OPAQUE:     ALPHABLENDENABLE=FALSE
 *   ALPHA_BLEND: ALPHABLENDENABLE=TRUE, SRCBLEND=SRCALPHA(5),  DESTBLEND=INVSRCALPHA(6), BLENDOP=ADD(1)
 *   MODULATED:   ALPHABLENDENABLE=TRUE, SRCBLEND=DESTCOLOR(9), DESTBLEND=ZERO(1)           (multiply)
 *   ADDITIVE:    ALPHABLENDENABLE=TRUE, SRCBLEND=SRCALPHA(5),  DESTBLEND=ONE(2),           BLENDOP=ADD(1)
 *   DARKEN:      ALPHABLENDENABLE=TRUE, SRCBLEND=ONE(2),       DESTBLEND=ONE(2),           BLENDOP=MIN(4)
 *   BRIGHTEN:    ALPHABLENDENABLE=TRUE, SRCBLEND=ONE(2),       DESTBLEND=ONE(2),           BLENDOP=MAX(5)
 * </pre>
 */
public enum BlendMode {

    /**
     * DrawStyle 0 — Regular (opaque).
     * D3D9: {@code SetRenderState(D3DRS_ALPHABLENDENABLE, FALSE)}.
     * MC equivalent: {@code RenderType.entitySolid}.
     */
    OPAQUE(0),

    /**
     * DrawStyle 1 — AlphaBlend (standard transparency).
     * D3D9: {@code SRCBLEND=D3DBLEND_SRCALPHA(5), DESTBLEND=D3DBLEND_INVSRCALPHA(6), BLENDOP=ADD(1)}.
     * Used for cockpit glass, visors, and other transparent model parts.
     * MC equivalent: {@code RenderType.entityTranslucent}.
     */
    ALPHA_BLEND(1),

    /**
     * DrawStyle 2 — Modulated (multiply blend).
     * D3D9: {@code SRCBLEND=D3DBLEND_DESTCOLOR(9), DESTBLEND=D3DBLEND_ZERO(1)}.
     * No direct MC RenderType equivalent; requires a custom composite state.
     * Used for darkening shadow overlays.
     */
    MODULATED(2),

    /**
     * DrawStyle 3 — Translucent (additive).
     * D3D9: {@code SRCBLEND=D3DBLEND_SRCALPHA(5), DESTBLEND=D3DBLEND_ONE(2), BLENDOP=ADD(1)}.
     * {@code CRenderer::SetParticleAlphaState} / {@code SetAdditiveAlphaState}.
     * Used for beam sabers, thruster glow, and emissive effects.
     */
    ADDITIVE(3),

    /**
     * DrawStyle 4 — Darken.
     * D3D9: {@code SRCBLEND=ONE(2), DESTBLEND=ONE(2), BLENDOP=D3DBLENDOP_MIN(4)}.
     * {@code CRenderer::SetDarkenAlphaState}.
     * Darkens the underlying surface.
     */
    DARKEN(4),

    /**
     * DrawStyle 5 — Brighten.
     * D3D9: {@code SRCBLEND=ONE(2), DESTBLEND=ONE(2), BLENDOP=D3DBLENDOP_MAX(5)}.
     * {@code CRenderer::SetLightenAlphaState}.
     * Brightens the underlying surface.
     */
    BRIGHTEN(5);

    /** The corresponding original DrawStyle integer value. */
    private final int sourceDrawStyle;

    BlendMode(int sourceDrawStyle) {
        this.sourceDrawStyle = sourceDrawStyle;
    }

    /** Returns the original DrawStyle integer this mode corresponds to. */
    public int getSourceDrawStyle() {
        return sourceDrawStyle;
    }

    /**
     * Returns the {@link BlendMode} matching the given original DrawStyle integer.
     * Falls back to {@link #OPAQUE} for unknown values.
     *
     * @param drawStyle the raw integer DrawStyle from original material/emitter data
     * @return matching BlendMode, never null
     */
    public static BlendMode fromSourceDrawStyle(int drawStyle) {
        return switch (drawStyle) {
            case 0 -> OPAQUE;
            case 1 -> ALPHA_BLEND;
            case 2 -> MODULATED;
            case 3 -> ADDITIVE;
            case 4 -> DARKEN;
            case 5 -> BRIGHTEN;
            default -> OPAQUE;
        };
    }

    /** Returns true if this blend mode requires the depth buffer write to be disabled. */
    public boolean requiresDepthWriteOff() {
        return this != OPAQUE;
    }

    /** Returns true if this blend mode is order-independent (additive, darken, brighten). */
    public boolean isOrderIndependent() {
        return this == ADDITIVE || this == DARKEN || this == BRIGHTEN;
    }
}
