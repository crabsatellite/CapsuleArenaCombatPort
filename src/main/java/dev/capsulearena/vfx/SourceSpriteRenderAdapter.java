package dev.capsulearena.vfx;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Actual renderer world-vertex adapter for the source-native sprite consumer. */
public final class SourceSpriteRenderAdapter {
    private static final float[] IDENTITY_MAT = {1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};
    private static final ThreadLocal<float[]> UV_SCRATCH = ThreadLocal.withInitial(() -> new float[4]);
    private SourceSpriteRenderAdapter() {}
    public record Vertex(Vec3 position,float u,float v,int argb) {}
    public record Context(Vec3 cameraPosition,Quaternionf cameraRotation,float partialTick,
                          SourceSpriteGeometry.V ownerPosition,SourceSpriteGeometry.V customDirection) {}
    public static Context context(ArenaEffect effect,ArenaEmitterDef def,Vec3 cameraPosition,Quaternionf rotation,float partialTick) {
        var sourceOwner=effect.sourceParticleFrame().owner();
        SourceSpriteGeometry.V owner=new SourceSpriteGeometry.V(sourceOwner.x(),sourceOwner.y(),sourceOwner.z());
        var axis=SourceSpriteGeometry.normalize(new SourceSpriteGeometry.V((float)def.unknown284.x,(float)def.unknown284.y,(float)def.unknown284.z),1e-8);
        return new Context(cameraPosition,rotation,partialTick,owner,axis);
    }
    public record Prepared(boolean local,float[] world,float[] view,Context context,float[] subdivisionTimes,SourceSpriteGeometry.Basis basis){}
    public static Prepared prepare(ArenaEffect effect,ArenaEmitterDef def,Context context) {
        boolean local=effect.usesEffectTransformForSpriteRender();
        float[] world=effect.sourceParticleFrame().world();
        float[] view=sourceView(context.cameraPosition(),context.cameraRotation());
        float[] times=def.cachedSubdivisionScaleArray();
        return new Prepared(local,world,view,context,times,SourceSpriteGeometry.prepare(def.coordinateSystem.value,local?0:2,world,view,context.ownerPosition()));
    }
    /** Zero-allocation production emission directly into BufferBuilder (quad corner order 1, 3, 2, 0). */
    public static void emitQuad(BufferBuilder vertexBuf, ArenaEmitterDef def, ArenaLiveParticle p,
                                Prepared frame, float[] draw, double camX, double camY, double camZ, int light) {
        if (p.sourceSpatial == null) throw new IllegalStateException("renderable source sprite lacks native spatial carriers");
        var pos = p.sourceSpatial.position;
        var prev = p.sourceSpatial.previous;
        float px = pos.x(), py = pos.y(), pz = pos.z();
        var basis = frame.basis();
        int facing = def.facingDirection.value;
        float vx = 0, vy = 0, vz = 0;
        float hx = 0, hy = 0, hz = 0;
        float sx = 0, sy = 0, sz = 0;
        if (facing == 0) {
            var cu = basis.up();
            var cr = basis.right();
            float szX = p.sourceSizeX;
            vx = cu.x() * szX; vy = cu.y() * szX; vz = cu.z() * szX;
            hx = cr.x() * szX; hy = cr.y() * szX; hz = cr.z() * szX;
            var cf = basis.forward();
            sx = cf.x(); sy = cf.y(); sz = cf.z();
        } else if (facing >= 1 && facing <= 6) {
            float dx, dy, dz;
            if (facing == 4) {
                var cd = frame.context().customDirection();
                dx = cd.x(); dy = cd.y(); dz = cd.z();
            } else {
                float ox = px - prev.x(), oy = py - prev.y(), oz = pz - prev.z();
                double lenSq = (double) ox * ox + (double) oy * oy + (double) oz * oz;
                if (lenSq == 0.0) { dx = 0; dy = 0; dz = 0; }
                else { double inv = 1.0 / Math.sqrt(lenSq); dx = (float) (ox * inv); dy = (float) (oy * inv); dz = (float) (oz * inv); }
            }
            if (facing == 3 || facing == 4) {
                float seedX, seedY, seedZ;
                if (Math.abs(dx) > .57f) { seedX = 0; seedY = 1; seedZ = 0; }
                else if (Math.abs(dy) > .57f) { seedX = 0; seedY = 0; seedZ = 1; }
                else { seedX = 1; seedY = 0; seedZ = 0; }
                float cvx = dy * seedZ - dz * seedY;
                float cvy = dz * seedX - dx * seedZ;
                float cvz = dx * seedY - dy * seedX;
                vx = cvx * p.sourceSizeY; vy = cvy * p.sourceSizeY; vz = cvz * p.sourceSizeY;
                float chx = dy * vz - dz * vy;
                float chy = dz * vx - dx * vz;
                float chz = dx * vy - dy * vx;
                double hLenSq = (double) chx * chx + (double) chy * chy + (double) chz * chz;
                if (hLenSq > 0.0 && hLenSq >= 1e-8) {
                    double invH = 1.0 / Math.sqrt(hLenSq);
                    hx = (float) (chx * invH) * p.sourceSizeX;
                    hy = (float) (chy * invH) * p.sourceSizeX;
                    hz = (float) (chz * invH) * p.sourceSizeX;
                }
                sx = dx; sy = dy; sz = dz;
            } else {
                var ref = facing >= 5 ? frame.context().customDirection() : basis.cameraVector();
                float rx = ref.x(), ry = ref.y(), rz = ref.z();
                float cx = dy * rz - dz * ry;
                float cy = dz * rx - dx * rz;
                float cz = dx * ry - dy * rx;
                if (facing < 5) {
                    double lenSq = (double) cx * cx + (double) cy * cy + (double) cz * cz;
                    if (lenSq == 0.0) { cx = 0; cy = 0; cz = 0; }
                    else { double inv = 1.0 / Math.sqrt(lenSq); cx = (float) (cx * inv); cy = (float) (cy * inv); cz = (float) (cz * inv); }
                }
                if (facing == 1 || facing == 5) {
                    vx = dx * p.sourceSizeY; vy = dy * p.sourceSizeY; vz = dz * p.sourceSizeY;
                    hx = cx * p.sourceSizeX; hy = cy * p.sourceSizeX; hz = cz * p.sourceSizeX;
                } else {
                    vx = cx * p.sourceSizeY; vy = cy * p.sourceSizeY; vz = cz * p.sourceSizeY;
                    hx = dx * p.sourceSizeX; hy = dy * p.sourceSizeX; hz = dz * p.sourceSizeX;
                }
                var cf = basis.forward();
                sx = cf.x(); sy = cf.y(); sz = cf.z();
            }
        }
        if (def.spinParticles) {
            int angle = SourceSpriteGeometry.spinAngle(p.sourceSpinStartX, p.sourceSpinRateX, p.age);
            float s = SourceSpriteGeometry.sinByQuarterIndex(angle >> 2);
            float c = SourceSpriteGeometry.sinByQuarterIndex((angle + 0x4000) >> 2);
            float t = 1f - c;
            float nx = vx, ny = vy, nz = vz;
            vx = (t * sx * sx + c) * nx + (t * sx * sy - s * sz) * ny + (t * sx * sz + s * sy) * nz;
            vy = (t * sx * sy + s * sz) * nx + (t * sy * sy + c) * ny + (t * sy * sz - s * sx) * nz;
            vz = (t * sx * sz - s * sy) * nx + (t * sy * sz + s * sx) * ny + (t * sz * sz + c) * nz;
            float nhx = hx, nhy = hy, nhz = hz;
            hx = (t * sx * sx + c) * nhx + (t * sx * sy - s * sz) * nhy + (t * sx * sz + s * sy) * nhz;
            hy = (t * sx * sy + s * sz) * nhx + (t * sy * sy + c) * nhy + (t * sy * sz - s * sx) * nhz;
            hz = (t * sx * sz - s * sy) * nhx + (t * sy * sz + s * sx) * nhy + (t * sz * sz + c) * nhz;
        }
        float[] uvOut = UV_SCRATCH.get();
        int argb = SourceSpriteGeometry.computeUvAndColor(def.textureUSubdivisions, def.textureVSubdivisions,
                def.useRandomSubdivision ? p.textureFrame : -1, def.subdivisionStart, def.subdivisionEnd,
                def.useSubdivisionScale, frame.subdivisionTimes(), def.blendBetweenSubdivisions,
                p.age, p.lifetime, packColour(p), uvOut);
        float u0 = uvOut[0], u1 = uvOut[1], v0 = uvOut[2], v1 = uvOut[3];
        int cr = (argb >>> 16) & 255, cg = (argb >>> 8) & 255, cb = argb & 255, ca = argb >>> 24;
        boolean local = draw != null;
        // Corner 1: pos - vertical + horizontal (u1, v1)
        emitCorner(vertexBuf, local, draw, px - vx + hx, py - vy + hy, pz - vz + hz, u1, v1, cr, cg, cb, ca, camX, camY, camZ, light);
        // Corner 3: pos + vertical + horizontal (u1, v0)
        emitCorner(vertexBuf, local, draw, px + vx + hx, py + vy + hy, pz + vz + hz, u1, v0, cr, cg, cb, ca, camX, camY, camZ, light);
        // Corner 2: pos + vertical - horizontal (u0, v0)
        emitCorner(vertexBuf, local, draw, px + vx - hx, py + vy - hy, pz + vz - hz, u0, v0, cr, cg, cb, ca, camX, camY, camZ, light);
        // Corner 0: pos - vertical - horizontal (u0, v1)
        emitCorner(vertexBuf, local, draw, px - vx - hx, py - vy - hy, pz - vz - hz, u0, v1, cr, cg, cb, ca, camX, camY, camZ, light);
    }

    private static void emitCorner(BufferBuilder vertexBuf, boolean local, float[] m,
                                   float x, float y, float z, float u, float v,
                                   int r, int g, int b, int a,
                                   double camX, double camY, double camZ, int light) {
        if (local) {
            float wx = x * m[0] + y * m[4] + z * m[8] + m[12];
            float wy = x * m[1] + y * m[5] + z * m[9] + m[13];
            float wz = x * m[2] + y * m[6] + z * m[10] + m[14];
            vertexBuf.addVertex((float) (wx / 40.0 - camX), (float) (wy / 40.0 - camY), (float) (-wz / 40.0 - camZ))
                    .setUv(u, v).setColor(r, g, b, a).setLight(light);
        } else {
            vertexBuf.addVertex((float) (x / 40.0 - camX), (float) (y / 40.0 - camY), (float) (-z / 40.0 - camZ))
                    .setUv(u, v).setColor(r, g, b, a).setLight(light);
        }
    }

    public static float[] drawMatrix(ArenaEffect effect, Prepared frame) {
        return frame.local() ? SourceParticleSpatialDraw.spriteMatrix(frame.context().ownerPosition(), frame.world()) : null;
    }
    public static Vertex[] build(ArenaEffect effect,ArenaEmitterDef def,ArenaLiveParticle p,Context context) {
        return build(def,p,prepare(effect,def,context));
    }
    public static Vertex[] build(ArenaEmitterDef def,ArenaLiveParticle p,Prepared frame) {
        if(p.sourceSpatial==null)throw new IllegalStateException("renderable source sprite lacks native spatial carriers");
        boolean local=frame.local();
        var input=new SourceSpriteGeometry.Input(def.coordinateSystem.value,local?0:2,def.facingDirection.value,frame.world(),frame.view(),
                vector(p.sourceSpatial.position),vector(p.sourceSpatial.previous),
                new SourceSpriteGeometry.V(p.sourceSizeX,p.sourceSizeY,p.sourceSizeZ),frame.context().ownerPosition(),frame.context().customDirection(),
                def.spinParticles,p.sourceSpinRateX,p.sourceSpinStartX,p.age,p.lifetime,
                def.useRandomSubdivision?p.textureFrame:-1,def.textureUSubdivisions,def.textureVSubdivisions,
                def.subdivisionStart,def.subdivisionEnd,def.useSubdivisionScale,frame.subdivisionTimes(),def.blendBetweenSubdivisions,packColour(p));
        var nativeVertices=SourceSpriteGeometry.build(input,frame.basis()).vertices();
        Vertex[] result=new Vertex[4];
        float[] draw=local?SourceParticleSpatialDraw.spriteMatrix(frame.context().ownerPosition(),frame.world()):SourceSpriteGeometry.identity();
        for(int i=0;i<4;i++){var v=nativeVertices[i];var position=SourceSpriteGeometry.transformPoint(v.position(),draw);
            result[i]=new Vertex(new Vec3(position.x()/40.,position.y()/40.,-position.z()/40.),v.u(),v.v(),v.argb());}
        return result;
    }
    private static SourceSpriteGeometry.V vector(SourceParticleVelocityDirection.Vector p){return new SourceSpriteGeometry.V(p.x(),p.y(),p.z());}
    /** Native view columns: right/up/forward; MC quaternion's +Z faces back toward the camera. */
    public static float[] sourceView(Vec3 position,Quaternionf rotation) {
        Vector3f right=new Vector3f(1,0,0).rotate(rotation),up=new Vector3f(0,1,0).rotate(rotation),back=new Vector3f(0,0,1).rotate(rotation);
        float[] m=SourceSpriteGeometry.identity();
        m[0]=right.x;m[4]=right.y;m[8]=-right.z;
        m[1]=up.x;m[5]=up.y;m[9]=-up.z;
        m[2]=-back.x;m[6]=-back.y;m[10]=back.z;
        float units=dev.capsulearena.combat.ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
        for(int i=0;i<3;i++)m[12+i]=(float)(-position.x*units*m[i]-position.y*units*m[4+i]+position.z*units*m[8+i]);
        return m;
    }
    public static int packColour(ArenaLiveParticle p) {
        return SourceEffectOpacityState.pack(p.colorR,p.colorG,p.colorB,p.colorA);
    }
}
