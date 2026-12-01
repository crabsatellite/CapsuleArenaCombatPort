package dev.capsulearena.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.capsulearena.client.model.BakedArenaModel;

/**
 * Shared vertex emission for original baked mesh groups.
 * <p>
 * Source meshes are triangles in DirectX row-vector space. Minecraft entity
 * render types consume quads, so each triangle is submitted as a degenerate
 * quad: {@code v0, v1, v2, v2}. Position and normal Z are negated at emission
 * time to convert from DirectX left-handed space to Minecraft render space.
 */
public final class ArenaVertexEmitter {

    private ArenaVertexEmitter() {}

    /** Scratch belongs to one active group call, not to a baked mesh/entity.
     * Nested consumers lease a different workspace; no model references survive. */
    private static final class NormalWorkspace {
        float[] values=new float[0];
        int[] stamps=new int[0];
        int generation;
        final float[] source=new float[3];
        final org.joml.Vector3f posed=new org.joml.Vector3f();
        void begin(int vertices) {
            if(vertices>stamps.length) {
                int capacity=Math.min(65536,Math.max(vertices,Math.max(16,stamps.length*2)));
                values=new float[capacity*3];stamps=new int[capacity];
            }
            if(++generation==0) {java.util.Arrays.fill(stamps,0);generation=1;}
        }
    }
    private static final class NormalWorkspaces {
        final java.util.ArrayList<NormalWorkspace> entries=new java.util.ArrayList<>();
        int depth;
        NormalWorkspace acquire(int vertices) {
            if(depth==entries.size())entries.add(new NormalWorkspace());
            var result=entries.get(depth);result.begin(Math.min(vertices,65536));depth++;
            return result;
        }
        void release() {depth--;}
    }
    private static final class NormalWorkspacesHolder {
        static final ThreadLocal<NormalWorkspaces> NORMALS=ThreadLocal.withInitial(NormalWorkspaces::new);
    }

    /** A group-local normal transform, shared by its vertices without scratch
     * allocation in the inner emission loop. Position matrices stay separate. */
    public record SourceNormalTransform(double m00, double m01, double m02,
                                        double m10, double m11, double m12,
                                        double m20, double m21, double m22,
                                        boolean singular) {
        public void transform(float x, float y, float z, float[] destination) {
            double nx=x*m00+y*m10+z*m20, ny=x*m01+y*m11+z*m21, nz=x*m02+y*m12+z*m22;
            double lengthSquared=nx*nx+ny*ny+nz*nz;
            if (!(lengthSquared>0) || !Double.isFinite(lengthSquared)) {
                destination[0]=destination[1]=destination[2]=0;
                return;
            }
            double inverseLength=1/Math.sqrt(lengthSquared);
            destination[0]=(float)(nx*inverseLength);
            destination[1]=(float)(ny*inverseLength);
            destination[2]=(float)(nz*inverseLength);
        }
    }

    public static SourceNormalTransform sourceNormalTransform(float[] worldTM) {
        if (worldTM == null || worldTM.length < 16)
            throw new IllegalArgumentException("source affine matrix required");
        return sourceNormalTransform(worldTM[0],worldTM[1],worldTM[2],
                worldTM[4],worldTM[5],worldTM[6],worldTM[8],worldTM[9],worldTM[10]);
    }

    private static SourceNormalTransform sourceNormalTransform(
            float m00,float m01,float m02,float m10,float m11,float m12,float m20,float m21,float m22) {
        if (!(Float.isFinite(m00)&&Float.isFinite(m01)&&Float.isFinite(m02)
                &&Float.isFinite(m10)&&Float.isFinite(m11)&&Float.isFinite(m12)
                &&Float.isFinite(m20)&&Float.isFinite(m21)&&Float.isFinite(m22)))
            throw new IllegalArgumentException("nonfinite source normal matrix");
        // D3D9 fixed-function normal = normalize(n * inverse(world)^T).
        // BF7A00 sets NORMALIZENORMALS=TRUE; C17830 submits the actual mesh
        // world matrix. Translation never belongs to the normal transform.
        double a=m00,b=m01,c=m02,d=m10,e=m11,f=m12,g=m20,h=m21,i=m22;
        double c00=e*i-f*h,c01=f*g-d*i,c02=d*h-e*g;
        double c10=c*h-b*i,c11=a*i-c*g,c12=b*g-a*h;
        double c20=b*f-c*e,c21=c*d-a*f,c22=a*e-b*d;
        double determinant=a*c00+b*c01+c*c02;
        if (determinant==0) {
            // A collapsed authored transform has no defined inverse. Keep the
            // MC safety result zero rather than inventing a lit up-normal or
            // claiming the unspecified native singular-driver behavior.
            return new SourceNormalTransform(0,0,0,0,0,0,0,0,0,true);
        }
        double maximum=Math.max(Math.max(Math.max(Math.abs(c00),Math.abs(c01)),Math.abs(c02)),
                Math.max(Math.max(Math.max(Math.abs(c10),Math.abs(c11)),Math.abs(c12)),
                         Math.max(Math.max(Math.abs(c20),Math.abs(c21)),Math.abs(c22))));
        // Unit normalization cancels any positive common factor. Retain det's
        // SIGN for mirrored source nodes, while avoiding large inverse values.
        double factor=Math.copySign(1/maximum,determinant);
        return new SourceNormalTransform(c00*factor,c01*factor,c02*factor,
                c10*factor,c11*factor,c12*factor,c20*factor,c21*factor,c22*factor,false);
    }

    public static void emitGroup(VertexConsumer vc,
                                 PoseStack.Pose pose,
                                 BakedArenaModel.BakedMeshGroup group,
                                 float[] worldTM,
                                 int packedColor,
                                 int light,
                                 int overlay) {
        emitGroup(vc, pose, group, worldTM, packedColor, 1.0f, light, overlay);
    }

    public static void emitGroup(VertexConsumer vc,
                                 PoseStack.Pose pose,
                                 BakedArenaModel.BakedMeshGroup group,
                                 float[] worldTM,
                                 int packedColor,
                                 float alphaMultiplier,
                                 int light,
                                 int overlay) {
        emitGroup(vc, pose, group, worldTM, packedColor, alphaMultiplier, light, overlay, true);
    }

    /** Emit one group as native 3-vertex triangles (for VertexFormat.Mode.TRIANGLES). */
    public static void emitTriangleGroup(VertexConsumer vc,
                                         PoseStack.Pose pose,
                                         BakedArenaModel.BakedMeshGroup group,
                                         float[] worldTM,
                                         int packedColor,
                                         float alphaMultiplier,
                                         int light,
                                         int overlay) {
        emitGroup(vc, pose, group, worldTM, packedColor, alphaMultiplier, light, overlay, false);
    }

    private static void emitGroup(VertexConsumer vc,
                                  PoseStack.Pose pose,
                                  BakedArenaModel.BakedMeshGroup group,
                                  float[] worldTM,
                                  int packedColor,
                                  float alphaMultiplier,
                                  int light,
                                  int overlay,
                                  boolean quad) {
        emitGroup(vc, pose, group,
                worldTM[0], worldTM[1], worldTM[2],
                worldTM[4], worldTM[5], worldTM[6],
                worldTM[8], worldTM[9], worldTM[10],
                worldTM[12], worldTM[13], worldTM[14],
                red(packedColor), green(packedColor), blue(packedColor),
                multipliedAlpha(packedColor, alphaMultiplier),
                light, overlay, quad);
    }

    public static void emitGroup(VertexConsumer vc,
                                 PoseStack.Pose pose,
                                 BakedArenaModel.BakedMeshGroup group,
                                 float m00, float m01, float m02,
                                 float m10, float m11, float m12,
                                 float m20, float m21, float m22,
                                 float tx, float ty, float tz,
                                 int r, int g, int b, int a,
                                 int light,
                                 int overlay) {
        emitGroup(vc, pose, group,
                m00, m01, m02, m10, m11, m12, m20, m21, m22, tx, ty, tz,
                r, g, b, a, light, overlay, true);
    }

    /** Test-only toggle simulating flat per-face normals on triangle primitives. */
    public static volatile boolean forceFlatTriangleNormalsForTest;

    private static void emitGroup(VertexConsumer vc,
                                  PoseStack.Pose pose,
                                  BakedArenaModel.BakedMeshGroup group,
                                  float m00, float m01, float m02,
                                  float m10, float m11, float m12,
                                  float m20, float m21, float m22,
                                  float tx, float ty, float tz,
                                  int r, int g, int b, int a,
                                  int light,
                                  int overlay,
                                  boolean quad) {
        var normalTransform = sourceNormalTransform(m00,m01,m02,m10,m11,m12,m20,m21,m22);
        var pool=NormalWorkspacesHolder.NORMALS.get();var normals=pool.acquire(group.positions.length/3);
        boolean flatNormals = forceFlatTriangleNormalsForTest;
        try {
        for (int faceIdx = 0; faceIdx < group.faceCount; faceIdx++) {
            int vertIdx0 = group.indices[faceIdx * 3] & 0xFFFF;
            int vertIdx1 = group.indices[faceIdx * 3 + 1] & 0xFFFF;
            int vertIdx2 = group.indices[faceIdx * 3 + 2] & 0xFFFF;
            if (flatNormals) {
                emitFlatTriangle(vc, pose, group, vertIdx0, vertIdx1, vertIdx2,
                        m00, m01, m02, m10, m11, m12, m20, m21, m22, tx, ty, tz,
                        r, g, b, a, light, overlay, quad);
                continue;
            }

            emitVertex(vc, pose, group, vertIdx0,
                    m00, m01, m02, m10, m11, m12, m20, m21, m22, tx, ty, tz,
                    r, g, b, a, light, overlay, normalTransform, normals.source, normals);
            emitVertex(vc, pose, group, vertIdx1,
                    m00, m01, m02, m10, m11, m12, m20, m21, m22, tx, ty, tz,
                    r, g, b, a, light, overlay, normalTransform, normals.source, normals);
            emitVertex(vc, pose, group, vertIdx2,
                    m00, m01, m02, m10, m11, m12, m20, m21, m22, tx, ty, tz,
                    r, g, b, a, light, overlay, normalTransform, normals.source, normals);
            if (quad) {
                emitVertex(vc, pose, group, vertIdx2,
                        m00, m01, m02, m10, m11, m12, m20, m21, m22, tx, ty, tz,
                        r, g, b, a, light, overlay, normalTransform, normals.source, normals);
            }
        }
        } finally {pool.release();}
    }

    private static void emitFlatTriangle(VertexConsumer vc, PoseStack.Pose pose,
                                         BakedArenaModel.BakedMeshGroup group,
                                         int i0, int i1, int i2,
                                         float m00, float m01, float m02,
                                         float m10, float m11, float m12,
                                         float m20, float m21, float m22,
                                         float tx, float ty, float tz,
                                         int r, int g, int b, int a, int light, int overlay, boolean quad) {
        float x0 = group.positions[i0 * 3], y0 = group.positions[i0 * 3 + 1], z0 = group.positions[i0 * 3 + 2];
        float x1 = group.positions[i1 * 3], y1 = group.positions[i1 * 3 + 1], z1 = group.positions[i1 * 3 + 2];
        float x2 = group.positions[i2 * 3], y2 = group.positions[i2 * 3 + 1], z2 = group.positions[i2 * 3 + 2];
        float wx0 = x0 * m00 + y0 * m10 + z0 * m20 + tx, wy0 = x0 * m01 + y0 * m11 + z0 * m21 + ty, wz0 = -(x0 * m02 + y0 * m12 + z0 * m22 + tz);
        float wx1 = x1 * m00 + y1 * m10 + z1 * m20 + tx, wy1 = x1 * m01 + y1 * m11 + z1 * m21 + ty, wz1 = -(x1 * m02 + y1 * m12 + z1 * m22 + tz);
        float wx2 = x2 * m00 + y2 * m10 + z2 * m20 + tx, wy2 = x2 * m01 + y2 * m11 + z2 * m21 + ty, wz2 = -(x2 * m02 + y2 * m12 + z2 * m22 + tz);
        float ax = wx1 - wx0, ay = wy1 - wy0, az = wz1 - wz0;
        float bx = wx2 - wx0, by = wy2 - wy0, bz = wz2 - wz0;
        float fnx = ay * bz - az * by, fny = az * bx - ax * bz, fnz = ax * by - ay * bx;
        float len = (float) Math.sqrt(fnx * fnx + fny * fny + fnz * fnz);
        if (len > 1.0e-7f) { fnx /= len; fny /= len; fnz /= len; }
        else { fnx = 0.0f; fny = 1.0f; fnz = 0.0f; }
        int[] idx = quad ? new int[]{i0, i1, i2, i2} : new int[]{i0, i1, i2};
        float[] wx = quad ? new float[]{wx0, wx1, wx2, wx2} : new float[]{wx0, wx1, wx2};
        float[] wy = quad ? new float[]{wy0, wy1, wy2, wy2} : new float[]{wy0, wy1, wy2};
        float[] wz = quad ? new float[]{wz0, wz1, wz2, wz2} : new float[]{wz0, wz1, wz2};
        for (int k = 0; k < idx.length; k++) {
            int vi = idx[k];
            vc.addVertex(pose, wx[k], wy[k], wz[k])
                    .setColor(r, g, b, a)
                    .setUv(group.uvs[vi * 2], group.uvs[vi * 2 + 1])
                    .setOverlay(overlay).setLight(light)
                    .setNormal(pose, fnx, fny, fnz);
        }
    }

    public static void emitVertex(VertexConsumer vc,
                                  PoseStack.Pose pose,
                                  BakedArenaModel.BakedMeshGroup group,
                                  int vertexIndex,
                                  float m00, float m01, float m02,
                                  float m10, float m11, float m12,
                                  float m20, float m21, float m22,
                                  float tx, float ty, float tz,
                                  int r, int g, int b, int a,
                                  int light,
                                  int overlay) {
        emitVertex(vc,pose,group,vertexIndex,m00,m01,m02,m10,m11,m12,m20,m21,m22,tx,ty,tz,
                r,g,b,a,light,overlay,sourceNormalTransform(m00,m01,m02,m10,m11,m12,m20,m21,m22),new float[3],null);
    }

    private static void emitVertex(VertexConsumer vc, PoseStack.Pose pose,
                                  BakedArenaModel.BakedMeshGroup group, int vertexIndex,
                                  float m00, float m01, float m02,
                                  float m10, float m11, float m12,
                                  float m20, float m21, float m22,
                                  float tx, float ty, float tz,
                                  int r, int g, int b, int a, int light, int overlay,
                                  SourceNormalTransform normalTransform, float[] normalScratch,
                                  NormalWorkspace normals) {
        float localX = group.positions[vertexIndex * 3];
        float localY = group.positions[vertexIndex * 3 + 1];
        float localZ = group.positions[vertexIndex * 3 + 2];

        float worldX = localX * m00 + localY * m10 + localZ * m20 + tx;
        float worldY = localX * m01 + localY * m11 + localZ * m21 + ty;
        float worldZ = localX * m02 + localY * m12 + localZ * m22 + tz;

        int offset=vertexIndex*3;
        boolean unresolved=normals==null || normals.stamps[vertexIndex]!=normals.generation;
        if(unresolved)
            normalTransform.transform(group.normals[offset],group.normals[offset+1],group.normals[offset+2],normalScratch);

        float u = group.uvs[vertexIndex * 2];
        float v = group.uvs[vertexIndex * 2 + 1];

        VertexConsumer submitted=vc.addVertex(pose, worldX, worldY, -worldZ)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(overlay)
                .setLight(light);
        if(unresolved) {
            float worldNX=normalScratch[0],worldNY=normalScratch[1],worldNZ=normalScratch[2];
            if(normals==null) {
                if(worldNX==0&&worldNY==0&&worldNZ==0)submitted.setNormal(0,0,0);
                else submitted.setNormal(pose, worldNX, worldNY, -worldNZ);
                return;
            }
            if(worldNX==0&&worldNY==0&&worldNZ==0)normals.posed.set(0,0,0);
            else pose.transformNormal(worldNX,worldNY,-worldNZ,normals.posed);
            normals.values[offset]=normals.posed.x;normals.values[offset+1]=normals.posed.y;normals.values[offset+2]=normals.posed.z;
            normals.stamps[vertexIndex]=normals.generation;
        }
        // The returned consumer and every attribute call remain per occurrence,
        // including the degenerate fourth vertex. Only pure normal math is reused.
        submitted.setNormal(normals.values[offset],normals.values[offset+1],normals.values[offset+2]);
    }

    private static int red(int argb) {
        return (argb >> 16) & 0xFF;
    }

    private static int green(int argb) {
        return (argb >> 8) & 0xFF;
    }

    private static int blue(int argb) {
        return argb & 0xFF;
    }

    private static int alpha(int argb) {
        int a = (argb >> 24) & 0xFF;
        return a;
    }

    static int multipliedAlpha(int argb, float multiplier) {
        float clamped = Float.isFinite(multiplier)
                ? Math.clamp(multiplier, 0.0f, 1.0f) : 1.0f;
        return Math.clamp(Math.round(alpha(argb) * clamped), 0, 255);
    }
}
