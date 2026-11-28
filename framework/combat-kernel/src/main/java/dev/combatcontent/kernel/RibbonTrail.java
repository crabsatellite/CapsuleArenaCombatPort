package dev.combatcontent.kernel;

import java.util.Arrays;

/** Paired-edge Catmull-Rom ribbon storage. Callers own sampling, cadence, controls and rendering. */
public class RibbonTrail {
    public record Profile(float interpolationDistance,float decay,int centerColor,int edgeColor,boolean textured,int capacityPairs,int compactDeadVertices){
        public Profile{if(!(interpolationDistance>0)||!Float.isFinite(interpolationDistance)||!Float.isFinite(decay)||decay<0||decay>1||capacityPairs<4||capacityPairs>32768||compactDeadVertices<2||compactDeadVertices>capacityPairs*2||compactDeadVertices%2!=0)throw new IllegalArgumentException("invalid ribbon storage profile");}
    }
    private final Profile profile;
    private final int centerColor,edgeColor;
    private final Sample[] controls=new Sample[4];
    private final Pair[] buffer;
    private final boolean[] definedUv;
    private int controlCount,pairCount,tailVertices,deadVertices;
    private boolean active;
    public RibbonTrail(Profile profile){
        this.profile=java.util.Objects.requireNonNull(profile);centerColor=profile.textured()?-1:profile.centerColor();edgeColor=profile.textured()?-1:profile.edgeColor();buffer=new Pair[profile.capacityPairs()];definedUv=new boolean[buffer.length];
        Arrays.fill(buffer,new Pair(Point.ZERO,Point.ZERO,0,0,0,0));
    }
    public final void play(){pairCount=tailVertices=controlCount=0;active=true;}
    public final void stop(){tailVertices=controlCount=0;active=false;}
    public final void update(){
        deadVertices=0;float du=pairCount==0?Float.POSITIVE_INFINITY:(float)(1.0/pairCount);double u=1.0;
        for(int i=0;i<pairCount;i++){
            Pair pair=buffer[i];double centerAlpha=(pair.centerColor>>>24)*(double)profile.decay();float edgeAlpha=(pair.edgeColor>>>24)*profile.decay();
            if(centerAlpha<(double).1f&&edgeAlpha<.1f){centerAlpha=edgeAlpha=0;deadVertices+=2;}
            buffer[i]=new Pair(pair.center,pair.edge,withAlpha(centerColor,(int)centerAlpha),withAlpha(edgeColor,(int)edgeAlpha),profile.textured()?(float)u:pair.u,profile.textured()?1.0f:pair.centerV);
            if(profile.textured())definedUv[i]=true;u-=du;
        }
        if(deadVertices>=profile.compactDeadVertices()){int deadPairs=deadVertices/2;System.arraycopy(buffer,deadPairs,buffer,0,pairCount-deadPairs);System.arraycopy(definedUv,deadPairs,definedUv,0,pairCount-deadPairs);pairCount-=deadPairs;}
    }
    /** Exact repeated updates, with fixed-point detection for long gaps. No lifetime or alpha threshold shortcut. */
    public final void advanceUpdates(long count){
        if(count<0)throw new IllegalArgumentException("negative ribbon update count");
        for(long i=0;i<count;i++){
            int priorCount=pairCount,priorDead=deadVertices;var prior=Arrays.copyOf(buffer,pairCount);var uv=Arrays.copyOf(definedUv,pairCount);update();
            if(priorCount==pairCount&&priorDead==deadVertices){boolean equal=true;for(int p=0;p<pairCount;p++)if(!prior[p].equals(buffer[p])||uv[p]!=definedUv[p]){equal=false;break;}if(equal)return;}
        }
    }
    public final void push(Point center,Point edge){
        if(!active)return;Sample sample=new Sample(f32(center),f32(edge));if(controlCount>1&&sameCenter(controls[controlCount-1].center,sample.center))return;
        if(controlCount==4)System.arraycopy(controls,1,controls,0,3);else controlCount++;controls[controlCount-1]=sample;if(controlCount<4)return;
        Sample a=controls[0],b=controls[1],c=controls[2],d=controls[3];float reciprocal=1.0f/profile.interpolationDistance();int first=(int)(b.edge.distanceTo(c.edge)*reciprocal),second=(int)(c.edge.distanceTo(d.edge)*reciprocal);
        long totalLong=(long)first+second;if(pairCount*2L+totalLong*2L+2>=profile.capacityPairs()*2L)return;int total=first+second;
        if(pairCount>0){pairCount=Math.max(0,pairCount-tailVertices/2);tailVertices=0;}
        int startCenter=centerColor>>>24,startEdge=edgeColor>>>24;if(!profile.textured()&&pairCount>0){startCenter=buffer[pairCount-1].centerColor>>>24;startEdge=buffer[pairCount-1].edgeColor>>>24;}
        for(int i=0;i<first;i++){float t=(float)((double)i/first),progress=(float)((double)i/total);append(catmull(a.center,b.center,c.center,d.center,t),catmull(a.edge,b.edge,c.edge,d.edge,t),gradient(centerColor,startCenter,progress),gradient(edgeColor,startEdge,progress));}
        for(int i=0;i<second;i++){float t=(float)((double)i/second),progress=(float)((double)(first+i)/total);append(catmull(b.center,c.center,d.center,d.center,t),catmull(b.edge,c.edge,d.edge,d.edge,t),gradient(centerColor,startCenter,progress),gradient(edgeColor,startEdge,progress));}
        append(d.center,d.edge,centerColor,edgeColor);tailVertices=(second+1)*2;
    }
    private void append(Point center,Point edge,int centerArgb,int edgeArgb){Pair old=buffer[pairCount];buffer[pairCount++]=new Pair(center,edge,centerArgb,edgeArgb,old.u,old.centerV);}
    private static int gradient(int color,int start,float progress){return withAlpha(color,start+(int)(((color>>>24)-start)*(double)progress));}
    private static int withAlpha(int color,int alpha){return(color&0xffffff)|alpha<<24;}
    private static boolean sameCenter(Point a,Point b){return a.x==b.x&&a.y==b.y&&a.z==b.z;}
    private static Point f32(Point value){return new Point((float)value.x,(float)value.y,(float)value.z);}
    private static Point catmull(Point a,Point b,Point c,Point d,float t){double t2=(double)t*t,t3=t2*t;return f32(a.scale(-.5*t3+t2-.5*t).add(b.scale(1.5*t3-2.5*t2+1)).add(c.scale(-1.5*t3+2*t2+.5*t)).add(d.scale(.5*t3-.5*t2)));}
    public final int pairCount(){return pairCount;}
    public final int tailVertexCount(){return tailVertices;}
    public final int controlCount(){return controlCount;}
    public final int deadVertexCount(){return deadVertices;}
    public final boolean active(){return active;}
    public final Pair pair(int index){if(index<0||index>=pairCount)throw new IndexOutOfBoundsException(index);return buffer[index];}
    public final boolean definedUv(int index){if(index<0||index>=pairCount)throw new IndexOutOfBoundsException(index);return!profile.textured()||definedUv[index];}
    public final int undefinedUvPairCount(){if(!profile.textured())return 0;int count=0;for(int i=0;i<pairCount;i++)if(!definedUv[i])count++;return count;}
    public final boolean renderable(){if(pairCount<2)return false;for(int i=0;i<pairCount;i++)if((buffer[i].centerColor>>>24)!=0||(buffer[i].edgeColor>>>24)!=0)return true;return false;}
    private record Sample(Point center,Point edge){}
    public record Point(double x,double y,double z){
        public static final Point ZERO=new Point(0,0,0);
        public Point scale(double amount){return new Point(x*amount,y*amount,z*amount);}
        public Point add(Point other){return new Point(x+other.x,y+other.y,z+other.z);}
        public double distanceTo(Point other){double dx=x-other.x,dy=y-other.y,dz=z-other.z;return Math.sqrt(dx*dx+dy*dy+dz*dz);}
        public Point normalize(){double length=distanceTo(ZERO);return length==0?ZERO:scale(1.0/length);}
    }
    public record Pair(Point center,Point edge,int centerColor,int edgeColor,float u,float centerV){public float edgeV(){return 0;}}
}
