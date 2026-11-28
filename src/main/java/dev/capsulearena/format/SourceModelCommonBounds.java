package dev.capsulearena.format;

import java.util.List;

/** BEBBA0 ->4015B0 ->BE9F80, and the6703D0 missing-node consumer.
 * These are serialized static node bounds, not animated mesh/collision bounds. */
public final class SourceModelCommonBounds {
    private SourceModelCommonBounds() {}

    public record Bounds(float minX,float minY,float minZ,float maxX,float maxY,float maxZ) {
        /** Literal BF21A0 constructor state; a model with no admitted node
         * retains this state. Do not replace it with a plausible mech height. */
        public static Bounds initial() { return new Bounds(1e6f,1e6f,1e6f,-1e6f,-1e6f,-1e6f); }
        public static Bounds of(float[] words) {
            if(words.length!=6)throw new IllegalArgumentException("six native bounds words required");
            return new Bounds(words[0],words[1],words[2],words[3],words[4],words[5]);
        }
        public float[] words() { return new float[]{minX,minY,minZ,maxX,maxY,maxZ}; }
        public Bounds merge(Bounds other) {
            // Preserve native <=/< choices, including signed-zero ties.
            return new Bounds(other.minX<=minX?other.minX:minX,minY<other.minY?minY:other.minY,
                    minZ<other.minZ?minZ:other.minZ,other.maxX<maxX?maxX:other.maxX,
                    other.maxY<maxY?maxY:other.maxY,other.maxZ<maxZ?maxZ:other.maxZ);
        }
    }

    public static Bounds fromNodes(List<ZoaBone> nodes) {
        Bounds result=Bounds.initial();
        for(var node:nodes)if(node.getSourceNodeType()!=0)
            result=result.merge(transform(node.getSourceBounds(),node.getWorldTM()));
        return result;
    }

    /** The original transforms four adjacent corners, subtracts their edges
     * then enumerates combinations. Preserve that arithmetic, even for an
     * inverted sentinel or non-affine input; do not scan render vertices. */
    public static Bounds transform(Bounds box,float[] matrix) {
        if(matrix.length!=16)throw new IllegalArgumentException("native WorldTM required");
        float[] a=coordinate(box.minX,box.minY,box.minZ,matrix);
        float[] b=coordinate(box.maxX,box.minY,box.minZ,matrix);
        float[] c=coordinate(box.minX,box.maxY,box.minZ,matrix);
        float[] d=coordinate(box.minX,box.minY,box.maxZ,matrix);
        float[] words=new float[6];
        for(int axis=0;axis<3;axis++) {
            float dx=b[axis]-a[axis],dy=c[axis]-a[axis],dz=d[axis]-a[axis];
            float x=dx+a[axis],y=dy+a[axis],z=dz+a[axis];
            float xy=dy+x,xz=dz+x,yz=dz+y,xyz=dz+xy;
            float lo=a[axis],hi=xyz;
            for(float value:new float[]{x,y,z,xy,xz,yz}) {
                if(value<=lo)lo=value;if(hi<=value)hi=value;
            }
            words[axis]=lo;words[axis+3]=hi;
        }
        return Bounds.of(words);
    }

    private static float[] coordinate(float x,float y,float z,float[] m) {
        float w=x*m[3]+y*m[7]+z*m[11]+m[15];
        return new float[]{(x*m[0]+y*m[4]+z*m[8]+m[12])/w,
                (x*m[1]+y*m[5]+z*m[9]+m[13])/w,(x*m[2]+y*m[6]+z*m[10]+m[14])/w};
    }

    /** Exact source-domain scene position and scalar CUnit+C88. maxY is NOT
     * maxY-minY, bounding-box centre, a floor anchor or renderer modelScale. */
    public static float[] fallbackPoint(Bounds common,float[] scenePosition,float unitScale) {
        if(scenePosition.length!=3)throw new IllegalArgumentException("native scene position required");
        return new float[]{scenePosition[0],(float)(scenePosition[1]+common.maxY*.5*(double)unitScale),scenePosition[2]};
    }
    /**670420 is the different hit-word point: maxY*C88*1.1, not*.5. */
    public static double wordOffsetY(Bounds common,float unitScale){
        return common.maxY()*unitScale*1.1;
    }
}
