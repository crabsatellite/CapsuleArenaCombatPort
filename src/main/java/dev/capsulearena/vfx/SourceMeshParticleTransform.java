package dev.capsulearena.vfx;

/** Current original client 0xC42300 particle+D0 matrix, in source row-vector coordinates. */
public final class SourceMeshParticleTransform {
    private SourceMeshParticleTransform() {}
    /** The native truncation helper is followed by int-to-float, NOT turn-to-radian conversion. */
    public static float angle(float start,float rate,float age) { return (float)(int)((double)rate*age+start); }
    public static float[] rotation(boolean enabled,float[] starts,float[] rates,float age) {
        if(!enabled)return SourceSpriteGeometry.identity();
        // Source +30/+3C is passed as yaw; +34/+40 as pitch; +38/+44 as roll.
        float yaw=angle(starts[0],rates[0],age),pitch=angle(starts[1],rates[1],age),roll=angle(starts[2],rates[2],age);
        double sy=(float)Math.sin(yaw*.5f),cy=(float)Math.cos(yaw*.5f);
        double sp=(float)Math.sin(pitch*.5f),cp=(float)Math.cos(pitch*.5f);
        double sr=(float)Math.sin(roll*.5f),cr=(float)Math.cos(roll*.5f);
        double x=(float)(cy*sp*cr+sy*cp*sr),y=(float)(sy*cp*cr-cy*sp*sr);
        double z=(float)(cy*cp*sr-sy*sp*cr),w=(float)(cy*cp*cr+sy*sp*sr);
        float[] m=SourceSpriteGeometry.identity();
        m[0]=(float)(1-2*(y*y+z*z));m[1]=(float)(2*(x*y+w*z));m[2]=(float)(2*(x*z-w*y));
        m[4]=(float)(2*(x*y-w*z));m[5]=(float)(1-2*(x*x+z*z));m[6]=(float)(2*(y*z+w*x));
        m[8]=(float)(2*(x*z+w*y));m[9]=(float)(2*(y*z-w*x));m[10]=(float)(1-2*(x*x+y*y));
        return m;
    }
    /** Native order is T*S*R*ownerWorld, so translation is scaled and rotated too. */
    public static float[] matrix(boolean spin,float[] starts,float[] rates,float age,float[] position,float[] size,float[] parent) {
        float[] m=rotation(spin,starts,rates,age);
        for(int row=0;row<3;row++)for(int col=0;col<3;col++)m[row*4+col]*=size[row];
        for(int col=0;col<3;col++)m[12+col]=(float)((double)position[0]*m[col]+(double)position[1]*m[4+col]+(double)position[2]*m[8+col]);
        return parent==null?m:multiply(m,parent);
    }
    public static float[] multiply(float[] a,float[] b) {
        float[] result=new float[16];
        for(int r=0;r<4;r++)for(int c=0;c<4;c++) {
            double value=0;for(int k=0;k<4;k++)value+=(double)a[r*4+k]*b[k*4+c];result[r*4+c]=(float)value;
        }
        return result;
    }
}
