package dev.capsulearena.client.render;

/** CNode queue at graphics 10005BA0: diffuse alpha < 1 sets entry flag 2. */
public final class SourceModelMaterialAlpha {
    public static final int ALPHA_REFERENCE=8;
    private SourceModelMaterialAlpha() {}
    public static boolean translucent(float diffuseAlpha,float modelOpacity) {
        return diffuseAlpha<1.0f||modelOpacity<1.0f;
    }
    public static int pack(float r,float g,float b,float diffuseAlpha) {
        return (channel(diffuseAlpha)<<24)|(channel(r)<<16)|(channel(g)<<8)|channel(b);
    }
    private static int channel(float value){return Math.clamp(Math.round(value*255),0,255);}
}
