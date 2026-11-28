package dev.capsulearena.vfx;

/** Visual C CRT random stream used by current original client on its game thread. */
public final class SourceCrtRandom {
    private int state;
    public SourceCrtRandom(int seed){state=seed;}
    public int state(){return state;}
    public void seed(int value){state=value;}
    public int nextInt15(){state=state*214013+2531011;return state>>>16&0x7fff;}
    /** Native spill after integer / double 32767. */
    public float unit(){return (float)(nextInt15()/32767.0);}
    /** Native range stores max + unit*(min-max), after the unit spill. */
    public float range(float minimum,float maximum){if(minimum==maximum)return minimum;float u=unit();return (float)((double)maximum+(double)u*((double)minimum-maximum));}
    /** Vector helper BFD0D0 calls Z, then Y, then X. */
    public SourceParticleVelocityDirection.Vector vector(float[] ranges){float z=range(ranges[4],ranges[5]);float y=range(ranges[2],ranges[3]);float x=range(ranges[0],ranges[1]);return new SourceParticleVelocityDirection.Vector(x,y,z);}
}
