package dev.capsulearena.client.render;

/** Literal current CRigidMesh C13560/C13730 state subset, authenticated by
 * <research>node-material-pass.json. Cubemap (0x10), alpha-test inherited state
 * (0x40), scene lights and original pixels are separate, unimplemented gates.
 */
public record SourceNodeRenderPolicy(Blend blend, boolean cull) {
    public enum Blend { NORMAL, SCREEN, ADDITIVE }
    public static final SourceNodeRenderPolicy DEFAULT = new SourceNodeRenderPolicy(Blend.NORMAL, true);
    private static final SourceNodeRenderPolicy[] TABLE = {
        DEFAULT,
        new SourceNodeRenderPolicy(Blend.NORMAL, false),
        new SourceNodeRenderPolicy(Blend.SCREEN, true),
        new SourceNodeRenderPolicy(Blend.SCREEN, false),
        new SourceNodeRenderPolicy(Blend.ADDITIVE, true),
        new SourceNodeRenderPolicy(Blend.ADDITIVE, false)
    };

    public static SourceNodeRenderPolicy fromProperties(int properties) {
        // Native bit4 takes precedence when both bit4 and bit8 are set.
        int blendIndex = (properties & 4) != 0 ? 1 : (properties & 8) != 0 ? 2 : 0;
        int cullIndex = (properties & 1) == 0 ? 0 : 1;
        return TABLE[blendIndex * 2 + cullIndex];
    }
    public int sourceBlendRaw() { return switch (blend) { case NORMAL -> 5; case SCREEN -> 10; case ADDITIVE -> 2; }; }
    public int destinationBlendRaw() { return blend == Blend.NORMAL ? 6 : 2; }
    public int cullRaw() { return cull ? 3 : 1; }

    /** C17830 @C17C01: flagged meshes use a temporary material with diffuse,
     * ambient and specular RGB multiplied by their OWN alpha. Emission is not
     * premultiplied. Never mutate original or draw material tables.
     */
    public SourceModelMaterialState.Material submit(SourceModelMaterialState.Material material) {
        if (blend == Blend.NORMAL) return material;
        return new SourceModelMaterialState.Material(premultiply(material.diffuse()),
                premultiply(material.ambient()), premultiply(material.specular()), material.emissive(), material.power());
    }
    private static SourceModelMaterialState.Colour premultiply(SourceModelMaterialState.Colour colour) {
        return new SourceModelMaterialState.Colour(colour.r() * colour.a(), colour.g() * colour.a(),
                colour.b() * colour.a(), colour.a());
    }
}
