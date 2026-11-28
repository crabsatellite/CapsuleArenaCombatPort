package dev.capsulearena.vfx;

/** Current EXE CEffect parent/world-matrix latch and supplied root-alpha consumer. */
public final class SourceEffectParentState {
    private boolean locked;
    /** Matrix refresh precedes setting common+39 mode 1's persistent +B4C latch. */
    public boolean refreshWorldMatrix(int mode) {
        boolean refresh=shouldSampleWorld(mode);
        if(refresh)commitWorldSample(mode);
        return refresh;
    }
    /** Sampling eligibility is not a successful matrix publication. */
    public boolean shouldSampleWorld(int mode) {
        if(mode<0||mode>2)throw new IllegalArgumentException("unreviewed effect coordinate mode: "+mode);
        return !locked;
    }
    public void commitWorldSample(int mode) {
        if(mode<0||mode>2)throw new IllegalArgumentException("unreviewed effect coordinate mode: "+mode);
        if(mode==1)locked=true;
    }
    public boolean isLocked(){return locked;}
    /** Only the matrix-latch part of native ForcedRestore; not the full lifecycle operation. */
    public void clearWorldMatrixLatch(){locked=false;}
    /** BFE280 owner+130: mode2 reads composed world translation;0/1 keep
     * current LOCAL translation, independently of the world-matrix latch. */
    public static SourceParticleVelocityDirection.Vector particleOwner(int mode,
            SourceParticleVelocityDirection.Vector local,float[] world) {
        if(mode<0||mode>2||world.length!=16)throw new IllegalArgumentException("complete source owner/world domain required");
        return mode==2?new SourceParticleVelocityDirection.Vector(world[12],world[13],world[14]):local;
    }
    public static float inheritedOpacity(boolean modelRoot,float previous,float root368,float rootEc,float root388){
        return modelRoot?(float)((double)root368*rootEc*root388):previous;
    }
    /** D3D row-vector local * parent-world; no axis normalization is allowed. */
    public static float[] multiply(float[] local,float[] parent){
        if(local.length!=16||parent.length!=16)throw new IllegalArgumentException("complete source matrices required");
        float[] result=new float[16];
        for(int row=0;row<4;row++)for(int col=0;col<4;col++){
            double value=0;for(int k=0;k<4;k++)value+=(double)local[row*4+k]*parent[k*4+col];
            result[row*4+col]=(float)value;
        }
        return result;
    }
}
