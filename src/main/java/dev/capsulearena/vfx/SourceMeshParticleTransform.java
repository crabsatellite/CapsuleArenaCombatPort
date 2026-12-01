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
    public static void rotationInto(boolean enabled, float s0, float s1, float s2,
                                    float r0, float r1, float r2, float age, float[] m) {
        if (!enabled) {
            m[0]=1;m[1]=0;m[2]=0;m[3]=0;
            m[4]=0;m[5]=1;m[6]=0;m[7]=0;
            m[8]=0;m[9]=0;m[10]=1;m[11]=0;
            m[12]=0;m[13]=0;m[14]=0;m[15]=1;
            return;
        }
        float yaw = angle(s0, r0, age), pitch = angle(s1, r1, age), roll = angle(s2, r2, age);
        double sy = (float) Math.sin(yaw * .5f), cy = (float) Math.cos(yaw * .5f);
        double sp = (float) Math.sin(pitch * .5f), cp = (float) Math.cos(pitch * .5f);
        double sr = (float) Math.sin(roll * .5f), cr = (float) Math.cos(roll * .5f);
        double x = (float) (cy * sp * cr + sy * cp * sr), y = (float) (sy * cp * cr - cy * sp * sr);
        double z = (float) (cy * cp * sr - sy * sp * cr), w = (float) (cy * cp * cr + sy * sp * sr);
        m[0] = (float) (1 - 2 * (y * y + z * z)); m[1] = (float) (2 * (x * y + w * z)); m[2] = (float) (2 * (x * z - w * y)); m[3] = 0;
        m[4] = (float) (2 * (x * y - w * z)); m[5] = (float) (1 - 2 * (x * x + z * z)); m[6] = (float) (2 * (y * z + w * x)); m[7] = 0;
        m[8] = (float) (2 * (x * z + w * y)); m[9] = (float) (2 * (y * z - w * x)); m[10] = (float) (1 - 2 * (x * x + y * y)); m[11] = 0;
        m[12] = 0; m[13] = 0; m[14] = 0; m[15] = 1;
    }

    /** Zero-allocation T*S*R*ownerWorld writer into caller scratch[16] (using temp[16] if parent != null). */
    public static void matrixInto(boolean spin, float s0, float s1, float s2,
                                  float r0, float r1, float r2, float age,
                                  float px, float py, float pz,
                                  float sx, float sy, float sz,
                                  float[] parent, float[] temp16, float[] out16) {
        float[] m = parent == null ? out16 : temp16;
        rotationInto(spin, s0, s1, s2, r0, r1, r2, age, m);
        m[0] *= sx; m[1] *= sx; m[2] *= sx;
        m[4] *= sy; m[5] *= sy; m[6] *= sy;
        m[8] *= sz; m[9] *= sz; m[10] *= sz;
        m[12] = (float) ((double) px * m[0] + (double) py * m[4] + (double) pz * m[8]);
        m[13] = (float) ((double) px * m[1] + (double) py * m[5] + (double) pz * m[9]);
        m[14] = (float) ((double) px * m[2] + (double) py * m[6] + (double) pz * m[10]);
        if (parent != null) {
            for (int r = 0; r < 4; r++) {
                for (int c = 0; c < 4; c++) {
                    double value = 0;
                    for (int k = 0; k < 4; k++) value += (double) m[r * 4 + k] * parent[k * 4 + c];
                    out16[r * 4 + c] = (float) value;
                }
            }
        }
    }

    public static float[] multiply(float[] a,float[] b) {
        float[] result=new float[16];
        for(int r=0;r<4;r++)for(int c=0;c<4;c++) {
            double value=0;for(int k=0;k<4;k++)value+=(double)a[r*4+k]*b[k*4+c];result[r*4+c]=(float)value;
        }
        return result;
    }
}
