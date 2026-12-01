package dev.capsulearena.vfx;

/** Literal current EXE sprite vertex consumer (00C44260), in source-space units. */
public final class SourceSpriteGeometry {
    public static final float SPIN_UNITS_PER_TURN=65535f;
    private static final float[] SIN=makeSineTable();
    private SourceSpriteGeometry(){}
    public record V(float x,float y,float z){
        public static final V ZERO=new V(0,0,0);
        public V add(V v){return new V(x+v.x,y+v.y,z+v.z);}
        public V subtract(V v){return new V(x-v.x,y-v.y,z-v.z);}
        public V scale(float s){return new V(x*s,y*s,z*s);}
        public V cross(V v){return new V(y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x);}
    }
    public record Input(int coordinate,int effectMode,int facing,float[] world,float[] view,
                        V position,V previous,V size,V owner,V customDirection,
                        boolean spin,float spinRateUnits,float spinStartUnits,float age,float lifetime,
                        int fixedFrame,int uDivisions,int vDivisions,int subdivisionStart,int subdivisionEnd,
                        boolean subdivisionScale,float[] subdivisionTimes,boolean blendSubdivisions,int argb){}
    public record Vertex(V position,float u,float v,int argb){}
    public record Quad(Vertex a,Vertex b,Vertex c,Vertex d){
        public Vertex[] vertices(){return new Vertex[]{a,b,c,d};}
    }
    public record Basis(V right,V up,V forward,V cameraVector){}
    public static Basis prepare(int coordinate,int effectMode,float[] world,float[] view,V owner){
        float[] combined=effectMode==2?view:multiply(world,view);
        V cameraVector=transformVector(new V(combined[12],combined[13],combined[14]),transpose(combined));
        if(coordinate==1)cameraVector=owner.subtract(cameraVector);
        return new Basis(normalize(column(combined,0),0),normalize(column(combined,1),0),normalize(column(combined,2),0),cameraVector);
    }

    public static Quad build(Input p){
        return build(p,prepare(p.coordinate,p.effectMode,p.world,p.view,p.owner));
    }
    public static Quad build(Input p,Basis basis){
        V cameraRight=basis.right,cameraUp=basis.up,cameraForward=basis.forward,cameraVector=basis.cameraVector;
        V direction=p.facing==4?p.customDirection:normalize(p.position.subtract(p.previous),0);
        V vertical,horizontal,spinAxis=cameraForward;
        switch(p.facing){
            case 0 -> {vertical=cameraUp.scale(p.size.x);horizontal=cameraRight.scale(p.size.x);} // size X on BOTH axes; no half-size
            case 1,2,5,6 -> {
                V cross=direction.cross(p.facing>=5?p.customDirection:cameraVector);
                if(p.facing<5)cross=normalize(cross,0);
                if(p.facing==1||p.facing==5){vertical=direction.scale(p.size.y);horizontal=cross.scale(p.size.x);}
                else{vertical=cross.scale(p.size.y);horizontal=direction.scale(p.size.x);}
            }
            case 3,4 -> {
                V seed=Math.abs(direction.x)>.57f?new V(0,1,0):Math.abs(direction.y)>.57f?new V(0,0,1):new V(1,0,0);
                vertical=direction.cross(seed).scale(p.size.y); // deliberately not normalized
                horizontal=normalize(direction.cross(vertical),1e-8).scale(p.size.x);
                spinAxis=direction;
            }
            default -> {vertical=V.ZERO;horizontal=V.ZERO;} // source default is degenerate, not a camera billboard
        }
        if(p.spin){int angle=spinAngle(p.spinStartUnits,p.spinRateUnits,p.age);vertical=rotate(vertical,spinAxis,angle);horizontal=rotate(horizontal,spinAxis,angle);}
        Uv uv=uv(p);
        return new Quad(new Vertex(p.position.subtract(vertical).subtract(horizontal),uv.u0,uv.v1,uv.argb),
                new Vertex(p.position.subtract(vertical).add(horizontal),uv.u1,uv.v1,uv.argb),
                new Vertex(p.position.add(vertical).subtract(horizontal),uv.u0,uv.v0,uv.argb),
                new Vertex(p.position.add(vertical).add(horizontal),uv.u1,uv.v0,uv.argb));
    }
    public static int spinAngle(float start,float rate,float age){
        float value=rate>=0?(float)((double)rate*age+start):(float)(start-(double)rate*age);
        int rounded=(int)Math.floor((double)value+.5);
        return rate>=0?rounded&0xffff:0xffff-(rounded&0xffff);
    }
    public static float spinRadians(float start,float rate,float age){return (float)(spinAngle(start,rate,age)*(Math.PI*2/65536.));}
    public static V rotate(V v,V axis,int angle){
        float s=SIN[(angle>>2)&0x3fff],c=SIN[((angle+0x4000)>>2)&0x3fff],t=1-c;
        float x=axis.x,y=axis.y,z=axis.z;
        return new V((t*x*x+c)*v.x+(t*x*y-s*z)*v.y+(t*x*z+s*y)*v.z,
                (t*x*y+s*z)*v.x+(t*y*y+c)*v.y+(t*y*z-s*x)*v.z,
                (t*x*z-s*y)*v.x+(t*y*z+s*x)*v.y+(t*z*z+c)*v.z);
    }
    private static float[] makeSineTable(){
        float[] table=new float[16384];
        for(int i=0;i<table.length;i++){float angle=(float)((double)i*2*(float)Math.PI/16384.);table[i]=(float)Math.sin(angle);}
        return table;
    }
    public static float sourceSinRadians(float radians){int angle=(int)((double)radians*65536.0/(2.0*(float)Math.PI));return SIN[(angle>>2)&0x3fff];}
    public static float sourceCosRadians(float radians){int angle=(int)((double)radians*65536.0/(-2.0*(float)Math.PI));return SIN[((0x4000-angle)>>2)&0x3fff];}
    static float sinByQuarterIndex(int idx) {
        return SIN[idx & 0x3fff];
    }

    static int computeUvAndColor(int uDivisions, int vDivisions, int fixedFrame,
                                  int subdivisionStart, int subdivisionEnd, boolean subdivisionScale,
                                  float[] subdivisionTimes, boolean blendSubdivisions,
                                  float age, float lifetime, int argb, float[] uvOut4) {
        int total = uDivisions * vDivisions;
        if (total == 0) {
            uvOut4[0] = 0f; uvOut4[1] = 1f; uvOut4[2] = 0f; uvOut4[3] = 1f;
            return argb;
        }
        int frame = fixedFrame;
        float normal = lifetime == 0 ? 0 : Math.max(0, Math.min(1, age / lifetime));
        int count = total;
        int colour = argb;
        if (frame == -1) {
            if (lifetime == 0) {
                uvOut4[0] = 0f; uvOut4[1] = 1f; uvOut4[2] = 0f; uvOut4[3] = 1f;
                return colour;
            }
            if (subdivisionScale) {
                frame = -1;
                for (int i = 0; i < subdivisionTimes.length; i++) {
                    if (normal <= subdivisionTimes[i]) break;
                    frame = i;
                }
            } else {
                if (subdivisionEnd != 0) count = Math.max(1, subdivisionEnd - subdivisionStart);
                frame = (int) Math.floor(normal * count) + (subdivisionEnd != 0 ? subdivisionStart : 0);
            }
            frame = Math.max(0, Math.min(count - 1, frame));
            if (blendSubdivisions) {
                float fraction;
                if (subdivisionScale && subdivisionTimes.length > count) {
                    int index = frame - 1;
                    if (index < 0 || index >= subdivisionTimes.length)
                        throw new IllegalArgumentException("unresolved native subdivision blend index");
                    float previous = index == 0 ? 0 : subdivisionTimes[index - 1];
                    float next = Math.min(1, subdivisionTimes[index]);
                    fraction = (normal - previous) / (next - previous);
                } else {
                    float progress = normal * count;
                    fraction = (float) (progress - Math.floor(progress));
                }
                colour |= (((int) (fraction * 255.0)) & 255) << 24;
            }
        }
        float du = 1f / uDivisions, dv = 1f / vDivisions;
        float u0 = (frame / vDivisions) * du, v0 = (frame % vDivisions) * dv;
        uvOut4[0] = u0;
        uvOut4[1] = Math.min(1, u0 + du);
        uvOut4[2] = v0;
        uvOut4[3] = Math.min(1, v0 + dv);
        return colour;
    }

    private record Uv(float u0,float u1,float v0,float v1,int argb){}
    private static Uv uv(Input p){
        int total=p.uDivisions*p.vDivisions;
        if(total==0)return new Uv(0,1,0,1,p.argb);
        int frame=p.fixedFrame;float normal=p.lifetime==0?0:Math.max(0,Math.min(1,p.age/p.lifetime));
        int count=total,colour=p.argb;
        if(frame==-1){
            if(p.lifetime==0)return new Uv(0,1,0,1,colour);
            if(p.subdivisionScale){
                frame=-1;
                for(int i=0;i<p.subdivisionTimes.length;i++){if(normal<=p.subdivisionTimes[i])break;frame=i;}
            }else{
                if(p.subdivisionEnd!=0)count=Math.max(1,p.subdivisionEnd-p.subdivisionStart);
                frame=(int)Math.floor(normal*count)+(p.subdivisionEnd!=0?p.subdivisionStart:0);
            }
            frame=Math.max(0,Math.min(count-1,frame));
            if(p.blendSubdivisions){
                float fraction;
                if(p.subdivisionScale&&p.subdivisionTimes.length>count){
                    int index=frame-1;
                    if(index<0||index>=p.subdivisionTimes.length)throw new IllegalArgumentException("unresolved native subdivision blend index");
                    float previous=index==0?0:p.subdivisionTimes[index-1],next=Math.min(1,p.subdivisionTimes[index]);
                    fraction=(normal-previous)/(next-previous);
                }else{float progress=normal*count;fraction=(float)(progress-Math.floor(progress));}
                colour|=(((int)(fraction*255.0))&255)<<24; // literal OR, not alpha replacement or two-quad blending
            }
        }
        float du=1f/p.uDivisions,dv=1f/p.vDivisions;
        // Authored atlas dimensions are normal U/V counts, but frame order is column-major.
        float u0=(frame/p.vDivisions)*du,v0=(frame%p.vDivisions)*dv;
        return new Uv(u0,Math.min(1,u0+du),v0,Math.min(1,v0+dv),colour);
    }
    public static V normalize(V v,double minimumSquared){
        double length=(double)v.x*v.x+(double)v.y*v.y+(double)v.z*v.z;
        if(length==0||length<minimumSquared)return V.ZERO;
        double inverse=1/Math.sqrt(length);return new V((float)(v.x*inverse),(float)(v.y*inverse),(float)(v.z*inverse));
    }
    public static V transformVector(V v,float[] m){return new V(v.x*m[0]+v.y*m[4]+v.z*m[8],v.x*m[1]+v.y*m[5]+v.z*m[9],v.x*m[2]+v.y*m[6]+v.z*m[10]);}
    public static V transformPoint(V v,float[] m){return transformVector(v,m).add(new V(m[12],m[13],m[14]));}
    private static V column(float[] m,int c){return new V(m[c],m[4+c],m[8+c]);}
    public static float[] multiply(float[] a,float[] b){return SourceEffectParentState.multiply(a,b);}
    public static float[] identity(){return new float[]{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1};}
    private static float[] transpose(float[] m){float[] r=new float[16];for(int i=0;i<4;i++)for(int j=0;j<4;j++)r[i*4+j]=m[j*4+i];return r;}
}
