package dev.capsulearena.client.render;

import dev.capsulearena.client.animation.AnimationSampler;

/** Literal BEB930 row-vector model render-root consumer, not entity motion. */
public final class SourceCinematicParentMatrix {
    private SourceCinematicParentMatrix() {}
    /** Current renderer's row-vector world root for Z-reflected mesh vertices. */
    public static float[] meshRoot(float scale,float yaw,float floor,double x,double y,double z){
        float c=(float)Math.cos(Math.toRadians(-yaw)),s=(float)Math.sin(Math.toRadians(-yaw));
        return new float[]{scale*c,0,-scale*s,0,0,scale,0,0,scale*s,0,scale*c,0,(float)x,(float)y-floor*scale,(float)z,1};
    }
    public static float[] meshNode(float[] root,float[] sourceNode){
        float[] n=sourceNode.clone();
        for(int r=0;r<4;r++)for(int c=0;c<4;c++)if((r==2)!=(c==2))n[r*4+c]=-n[r*4+c];
        return AnimationSampler.mulMat4(n,root);
    }
    /** inverse adapters: global-X / emitted-local-Z are different reflections. */
    public static float[] toNative(float[] meshWorld){
        float[] n=meshWorld.clone();
        for(int r=0;r<4;r++)for(int c=0;c<4;c++){
            if((r==2)!=(c==0))n[r*4+c]=-n[r*4+c];
            if(c<3)n[r*4+c]*=40;
        }
        return n;
    }
    public static float[] toMesh(float[] nativeWorld){
        float[] n=nativeWorld.clone();
        for(int r=0;r<4;r++)for(int c=0;c<4;c++){
            if((r==2)!=(c==0))n[r*4+c]=-n[r*4+c];
            if(c<3)n[r*4+c]/=40;
        }
        return n;
    }
    public static float[] childMeshRoot(float[] parentMesh,float childScale){
        float s=childScale*40;
        float[] local={s,0,0,0,0,s,0,0,0,0,s,0,0,0,0,1};
        float a=Float.intBitsToFloat(0x40490FDB),c=(float)Math.cos(a),sn=(float)Math.sin(a);
        float[] extra={c,0,-sn,0,0,1,0,0,sn,0,c,0,0,0,0,1};
        return toMesh(resolve(local,extra,toNative(parentMesh),true));
    }
    public static float[] resolve(float[] local,float[] extra,float[] parent,boolean enabled){
        if(local.length!=16||extra.length!=16||parent!=null&&parent.length!=16)throw new IllegalArgumentException("4x4 parent input missing");
        if(!enabled)return local.clone();
        if(parent==null)return AnimationSampler.mulMat4(extra,local);
        float[] ownScale=AnimationSampler.mulMat4(local,AnimationSampler.invertMat4(normalizedRows(local)));
        return AnimationSampler.mulMat4(extra,AnimationSampler.mulMat4(ownScale,normalizedRows(parent)));
    }
    public static float[] normalizedRows(float[] value){
        float[] m=value.clone();
        for(int axis=0;axis<3;axis++){
            int i=axis*4;float length=(float)Math.sqrt((double)m[i]*m[i]+(double)m[i+1]*m[i+1]+(double)m[i+2]*m[i+2]);
            if(!(length>0)||!Float.isFinite(length))throw new IllegalArgumentException("nonfinite/zero supplied parent row");
            m[i]/=length;m[i+1]/=length;m[i+2]/=length;
        }
        return m;
    }
}
