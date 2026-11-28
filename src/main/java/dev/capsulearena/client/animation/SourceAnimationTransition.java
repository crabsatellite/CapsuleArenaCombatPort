package dev.capsulearena.client.animation;

/** CNode::AnimateTransition SQT snapshot interpolation in DX row-vector layout. */
public final class SourceAnimationTransition {
    private SourceAnimationTransition() {}

    public static void blend(float[] snapshot, float[] target, float weight, float[] output) {
        float clean = Math.clamp(weight, 0.0f, 1.0f);
        if (clean <= 0.0f) { System.arraycopy(snapshot, 0, output, 0, 16); return; }
        if (clean >= 1.0f) { System.arraycopy(target, 0, output, 0, 16); return; }
        float[] sa=new float[3],sb=new float[3],s=new float[3];
        float[] qa=new float[4],qb=new float[4],q=new float[4];
        float[] pa=new float[3],pb=new float[3],p=new float[3];
        decompose(snapshot,sa,qa,pa);decompose(target,sb,qb,pb);
        for(int axis=0;axis<3;axis++){
            s[axis]=sa[axis]+(sb[axis]-sa[axis])*clean;
            p[axis]=pa[axis]+(pb[axis]-pa[axis])*clean;
        }
        AnimationSampler.slerp(qa,qb,clean,q);
        AnimationSampler.composeSQT(s,q,p,output);
    }

    public static void blendSourceSqt(float[] snapshot, BoneTransform target,
                                      float weight, float[] output,
                                      BoneTransform current) {
        float w = Math.clamp(weight, 0.0f, 1.0f);
        float[] qa = {snapshot[3],snapshot[4],snapshot[5],snapshot[6]};
        float[] qb = {target.qx,target.qy,target.qz,target.qw};
        float[] q = new float[4];
        AnimationSampler.slerp(qa,qb,w,q);
        current.sx=snapshot[0]+(target.sx-snapshot[0])*w;
        current.sy=snapshot[1]+(target.sy-snapshot[1])*w;
        current.sz=snapshot[2]+(target.sz-snapshot[2])*w;
        current.qx=q[0];current.qy=q[1];current.qz=q[2];current.qw=q[3];
        current.tx=snapshot[7]+(target.tx-snapshot[7])*w;
        current.ty=snapshot[8]+(target.ty-snapshot[8])*w;
        current.tz=snapshot[9]+(target.tz-snapshot[9])*w;
        current.toMatrix(output);
    }

    static void decompose(float[] m,float[] s,float[] q,float[] p){
        p[0]=m[12];p[1]=m[13];p[2]=m[14];
        float sx=len(m[0],m[1],m[2]),sy=len(m[4],m[5],m[6]),sz=len(m[8],m[9],m[10]);
        if(sx<1e-6f)sx=1e-6f;if(sy<1e-6f)sy=1e-6f;if(sz<1e-6f)sz=1e-6f;
        s[0]=sx;s[1]=sy;s[2]=sz;
        float r00=m[0]/sx,r01=m[1]/sx,r02=m[2]/sx;
        float r10=m[4]/sy,r11=m[5]/sy,r12=m[6]/sy;
        float r20=m[8]/sz,r21=m[9]/sz,r22=m[10]/sz;
        float trace=r00+r11+r22;
        if(trace>0){float v=(float)Math.sqrt(trace+1)*2;q[3]=.25f*v;q[0]=(r12-r21)/v;q[1]=(r20-r02)/v;q[2]=(r01-r10)/v;}
        else if(r00>r11&&r00>r22){float v=(float)Math.sqrt(1+r00-r11-r22)*2;q[3]=(r12-r21)/v;q[0]=.25f*v;q[1]=(r01+r10)/v;q[2]=(r20+r02)/v;}
        else if(r11>r22){float v=(float)Math.sqrt(1+r11-r00-r22)*2;q[3]=(r20-r02)/v;q[0]=(r01+r10)/v;q[1]=.25f*v;q[2]=(r12+r21)/v;}
        else {float v=(float)Math.sqrt(1+r22-r00-r11)*2;q[3]=(r01-r10)/v;q[0]=(r20+r02)/v;q[1]=(r12+r21)/v;q[2]=.25f*v;}
        float l=(float)Math.sqrt(q[0]*q[0]+q[1]*q[1]+q[2]*q[2]+q[3]*q[3]);
        if(l>1e-6f)for(int i=0;i<4;i++)q[i]/=l;else{q[0]=q[1]=q[2]=0;q[3]=1;}
    }
    private static float len(float x,float y,float z){return(float)Math.sqrt(x*x+y*y+z*z);}
}
