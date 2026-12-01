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
        float[] posValues=new float[0];
        int[] stamps=new int[0];
        int generation;
        final float[] source=new float[3];
        final org.joml.Vector3f posed=new org.joml.Vector3f();
        final org.joml.Vector3f posedPos=new org.joml.Vector3f();
        void begin(int vertices) {
            if(vertices>stamps.length) {
                int capacity=Math.min(65536,Math.max(vertices,Math.max(16,stamps.length*2)));
                values=new float[capacity*3];posValues=new float[capacity*3];stamps=new int[capacity];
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

    public static void emitGroup(VertexConsumer vc,
                                 PoseStack.Pose pose,
                                 BakedArenaModel.BakedMeshGroup group,
                                 float[] worldTM,
                                 SourceNormalTransform normalTransform,
                                 int packedColor,
                                 float alphaMultiplier,
                                 int light,
                                 int overlay) {
        emitGroup(vc, pose, group, worldTM, normalTransform, packedColor, alphaMultiplier, light, overlay, true);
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

    public static void emitTriangleGroup(VertexConsumer vc,
                                         PoseStack.Pose pose,
                                         BakedArenaModel.BakedMeshGroup group,
                                         float[] worldTM,
                                         SourceNormalTransform normalTransform,
                                         int packedColor,
                                         float alphaMultiplier,
                                         int light,
                                         int overlay) {
        emitGroup(vc, pose, group, worldTM, normalTransform, packedColor, alphaMultiplier, light, overlay, false);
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
                light, overlay, quad, null);
    }

    private static void emitGroup(VertexConsumer vc,
                                  PoseStack.Pose pose,
                                  BakedArenaModel.BakedMeshGroup group,
                                  float[] worldTM,
                                  SourceNormalTransform normalTransform,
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
                light, overlay, quad, normalTransform);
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
                r, g, b, a, light, overlay, true, null);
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
                                  boolean quad,
                                  SourceNormalTransform cachedNormalTransform) {
        var normalTransform = cachedNormalTransform != null
                ? cachedNormalTransform
                : sourceNormalTransform(m00,m01,m02,m10,m11,m12,m20,m21,m22);
        var pool=NormalWorkspacesHolder.NORMALS.get();var normals=pool.acquire(group.positions.length/3);
        boolean flatNormals = forceFlatTriangleNormalsForTest;
        try {
        if (flatNormals) {
            for (int faceIdx = 0; faceIdx < group.faceCount; faceIdx++) {
                int vertIdx0 = group.indices[faceIdx * 3] & 0xFFFF;
                int vertIdx1 = group.indices[faceIdx * 3 + 1] & 0xFFFF;
                int vertIdx2 = group.indices[faceIdx * 3 + 2] & 0xFFFF;
                emitFlatTriangle(vc, pose, group, vertIdx0, vertIdx1, vertIdx2,
                        m00, m01, m02, m10, m11, m12, m20, m21, m22, tx, ty, tz,
                        r, g, b, a, light, overlay, quad);
            }
            return;
        }
        // Pre-multiply combined = pose.pose() * diag(1,1,-1) * worldTM once per group.
        org.joml.Matrix4f pm = pose.pose();
        float p00 = pm.m00(), p10 = pm.m10(), p20 = pm.m20(), p30 = pm.m30();
        float p01 = pm.m01(), p11 = pm.m11(), p21 = pm.m21(), p31 = pm.m31();
        float p02 = pm.m02(), p12 = pm.m12(), p22 = pm.m22(), p32 = pm.m32();
        float cm00 = m00 * p00 + m01 * p10 - m02 * p20;
        float cm01 = m00 * p01 + m01 * p11 - m02 * p21;
        float cm02 = m00 * p02 + m01 * p12 - m02 * p22;
        float cm10 = m10 * p00 + m11 * p10 - m12 * p20;
        float cm11 = m10 * p01 + m11 * p11 - m12 * p21;
        float cm12 = m10 * p02 + m11 * p12 - m12 * p22;
        float cm20 = m20 * p00 + m21 * p10 - m22 * p20;
        float cm21 = m20 * p01 + m21 * p11 - m22 * p21;
        float cm22 = m20 * p02 + m21 * p12 - m22 * p22;
        float ctx = tx * p00 + ty * p10 - tz * p20 + p30;
        float cty = tx * p01 + ty * p11 - tz * p21 + p31;
        float ctz = tx * p02 + ty * p12 - tz * p22 + p32;

        org.joml.Matrix3f nm = pose.normal();
        double n00 = nm.m00(), n10 = nm.m10(), n20 = nm.m20();
        double n01 = nm.m01(), n11 = nm.m11(), n21 = nm.m21();
        double n02 = nm.m02(), n12 = nm.m12(), n22 = nm.m22();
        double cn00 = normalTransform.m00() * n00 + normalTransform.m01() * n10 - normalTransform.m02() * n20;
        double cn01 = normalTransform.m00() * n01 + normalTransform.m01() * n11 - normalTransform.m02() * n21;
        double cn02 = normalTransform.m00() * n02 + normalTransform.m01() * n12 - normalTransform.m02() * n22;
        double cn10 = normalTransform.m10() * n00 + normalTransform.m11() * n10 - normalTransform.m12() * n20;
        double cn11 = normalTransform.m10() * n01 + normalTransform.m11() * n11 - normalTransform.m12() * n21;
        double cn12 = normalTransform.m10() * n02 + normalTransform.m11() * n12 - normalTransform.m12() * n22;
        double cn20 = normalTransform.m20() * n00 + normalTransform.m21() * n10 - normalTransform.m22() * n20;
        double cn21 = normalTransform.m20() * n01 + normalTransform.m21() * n11 - normalTransform.m22() * n21;
        double cn22 = normalTransform.m20() * n02 + normalTransform.m21() * n12 - normalTransform.m22() * n22;
        boolean singular = normalTransform.singular();

        float[] positions = group.positions;
        float[] groupNormals = group.normals;
        float[] uvs = group.uvs;
        short[] indices = group.indices;
        float[] posValues = normals.posValues;
        float[] normValues = normals.values;
        int[] stamps = normals.stamps;
        int gen = normals.generation;
        int faceCount = group.faceCount;

        for (int faceIdx = 0; faceIdx < faceCount; faceIdx++) {
            int base = faceIdx * 3;
            int vertIdx0 = indices[base] & 0xFFFF;
            int vertIdx1 = indices[base + 1] & 0xFFFF;
            int vertIdx2 = indices[base + 2] & 0xFFFF;
            emitCombinedVertex(vc, positions, groupNormals, uvs, posValues, normValues, stamps, gen, vertIdx0,
                    cm00, cm01, cm02, cm10, cm11, cm12, cm20, cm21, cm22, ctx, cty, ctz,
                    cn00, cn01, cn02, cn10, cn11, cn12, cn20, cn21, cn22, singular,
                    r, g, b, a, light, overlay);
            emitCombinedVertex(vc, positions, groupNormals, uvs, posValues, normValues, stamps, gen, vertIdx1,
                    cm00, cm01, cm02, cm10, cm11, cm12, cm20, cm21, cm22, ctx, cty, ctz,
                    cn00, cn01, cn02, cn10, cn11, cn12, cn20, cn21, cn22, singular,
                    r, g, b, a, light, overlay);
            emitCombinedVertex(vc, positions, groupNormals, uvs, posValues, normValues, stamps, gen, vertIdx2,
                    cm00, cm01, cm02, cm10, cm11, cm12, cm20, cm21, cm22, ctx, cty, ctz,
                    cn00, cn01, cn02, cn10, cn11, cn12, cn20, cn21, cn22, singular,
                    r, g, b, a, light, overlay);
            if (quad) {
                int off2 = vertIdx2 * 3;
                int uv2 = vertIdx2 * 2;
                vc.addVertex(posValues[off2], posValues[off2 + 1], posValues[off2 + 2])
                        .setColor(r, g, b, a)
                        .setUv(uvs[uv2], uvs[uv2 + 1])
                        .setOverlay(overlay)
                        .setLight(light)
                        .setNormal(normValues[off2], normValues[off2 + 1], normValues[off2 + 2]);
            }
        }
        } finally {pool.release();}
    }

    private static void emitCombinedVertex(VertexConsumer vc,
                                           float[] positions, float[] groupNormals, float[] uvs,
                                           float[] posValues, float[] normValues, int[] stamps, int gen,
                                           int vertexIndex,
                                           float cm00, float cm01, float cm02,
                                           float cm10, float cm11, float cm12,
                                           float cm20, float cm21, float cm22,
                                           float ctx, float cty, float ctz,
                                           double cn00, double cn01, double cn02,
                                           double cn10, double cn11, double cn12,
                                           double cn20, double cn21, double cn22,
                                           boolean singular,
                                           int r, int g, int b, int a, int light, int overlay) {
        int offset = vertexIndex * 3;
        if (stamps[vertexIndex] != gen) {
            float lx = positions[offset];
            float ly = positions[offset + 1];
            float lz = positions[offset + 2];
            posValues[offset] = lx * cm00 + ly * cm10 + lz * cm20 + ctx;
            posValues[offset + 1] = lx * cm01 + ly * cm11 + lz * cm21 + cty;
            posValues[offset + 2] = lx * cm02 + ly * cm12 + lz * cm22 + ctz;
            if (singular) {
                normValues[offset] = 0.0f;
                normValues[offset + 1] = 0.0f;
                normValues[offset + 2] = 0.0f;
            } else {
                float lnx = groupNormals[offset];
                float lny = groupNormals[offset + 1];
                float lnz = groupNormals[offset + 2];
                double pnx = lnx * cn00 + lny * cn10 + lnz * cn20;
                double pny = lnx * cn01 + lny * cn11 + lnz * cn21;
                double pnz = lnx * cn02 + lny * cn12 + lnz * cn22;
                double lengthSq = pnx * pnx + pny * pny + pnz * pnz;
                if (lengthSq > 0 && Double.isFinite(lengthSq)) {
                    double inv = 1.0 / Math.sqrt(lengthSq);
                    normValues[offset] = (float) (pnx * inv);
                    normValues[offset + 1] = (float) (pny * inv);
                    normValues[offset + 2] = (float) (pnz * inv);
                } else {
                    normValues[offset] = 0.0f;
                    normValues[offset + 1] = 0.0f;
                    normValues[offset + 2] = 0.0f;
                }
            }
            stamps[vertexIndex] = gen;
        }
        int uvOff = vertexIndex * 2;
        vc.addVertex(posValues[offset], posValues[offset + 1], posValues[offset + 2])
                .setColor(r, g, b, a)
                .setUv(uvs[uvOff], uvs[uvOff + 1])
                .setOverlay(overlay)
                .setLight(light)
                .setNormal(normValues[offset], normValues[offset + 1], normValues[offset + 2]);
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
        int offset = vertexIndex * 3;
        float u = group.uvs[vertexIndex * 2];
        float v = group.uvs[vertexIndex * 2 + 1];
        if (normals == null) {
            float localX = group.positions[offset];
            float localY = group.positions[offset + 1];
            float localZ = group.positions[offset + 2];
            float worldX = localX * m00 + localY * m10 + localZ * m20 + tx;
            float worldY = localX * m01 + localY * m11 + localZ * m21 + ty;
            float worldZ = localX * m02 + localY * m12 + localZ * m22 + tz;
            normalTransform.transform(group.normals[offset], group.normals[offset + 1], group.normals[offset + 2], normalScratch);
            VertexConsumer submitted = vc.addVertex(pose, worldX, worldY, -worldZ)
                    .setColor(r, g, b, a).setUv(u, v).setOverlay(overlay).setLight(light);
            float worldNX = normalScratch[0], worldNY = normalScratch[1], worldNZ = normalScratch[2];
            if (worldNX == 0 && worldNY == 0 && worldNZ == 0) submitted.setNormal(0, 0, 0);
            else submitted.setNormal(pose, worldNX, worldNY, -worldNZ);
            return;
        }
        if (normals.stamps[vertexIndex] != normals.generation) {
            float localX = group.positions[offset];
            float localY = group.positions[offset + 1];
            float localZ = group.positions[offset + 2];
            float worldX = localX * m00 + localY * m10 + localZ * m20 + tx;
            float worldY = localX * m01 + localY * m11 + localZ * m21 + ty;
            float worldZ = localX * m02 + localY * m12 + localZ * m22 + tz;
            pose.pose().transformPosition(worldX, worldY, -worldZ, normals.posedPos);
            normals.posValues[offset] = normals.posedPos.x;
            normals.posValues[offset + 1] = normals.posedPos.y;
            normals.posValues[offset + 2] = normals.posedPos.z;
            normalTransform.transform(group.normals[offset], group.normals[offset + 1], group.normals[offset + 2], normalScratch);
            float worldNX = normalScratch[0], worldNY = normalScratch[1], worldNZ = normalScratch[2];
            if (worldNX == 0 && worldNY == 0 && worldNZ == 0) normals.posed.set(0, 0, 0);
            else pose.transformNormal(worldNX, worldNY, -worldNZ, normals.posed);
            normals.values[offset] = normals.posed.x;
            normals.values[offset + 1] = normals.posed.y;
            normals.values[offset + 2] = normals.posed.z;
            normals.stamps[vertexIndex] = normals.generation;
        }
        // Primitive addVertex(x, y, z) avoids per-vertex Vector3f allocation inside
        // VertexConsumer.addVertex(Pose, x, y, z) while preserving identical float results.
        vc.addVertex(normals.posValues[offset], normals.posValues[offset + 1], normals.posValues[offset + 2])
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(overlay)
                .setLight(light)
                .setNormal(normals.values[offset], normals.values[offset + 1], normals.values[offset + 2]);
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
