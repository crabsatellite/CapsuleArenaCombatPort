package dev.capsulearena.vfx;
/** Final current-EXE draw matrices after per-particle vertex/matrix generation. */
public final class SourceParticleSpatialDraw {
    private SourceParticleSpatialDraw(){}
    public static float[] spriteMatrix(SourceSpriteGeometry.V owner,float[] world){
        float[] translation=SourceSpriteGeometry.identity();translation[12]=-owner.x();translation[13]=-owner.y();translation[14]=-owner.z();
        return SourceSpriteGeometry.multiply(translation,world);
    }
}
