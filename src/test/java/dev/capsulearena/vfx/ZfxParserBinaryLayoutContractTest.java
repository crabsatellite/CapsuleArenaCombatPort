package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZfxParserBinaryLayoutContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void nativePropertyNamesKeepVelocityColorAndSpatialRangesSeparate() throws IOException {
        String source = read("src/main/java/dev/capsulearena/vfx/ZfxParser.java");
        assertTrue(source.contains("b.colorMultiplierRange(readRangeVec3(buf));"));
        assertTrue(source.contains("// +0x1D6 StartVelocityRange (em+0x248)"));
        assertTrue(source.contains("b.colorScaleRepeats(buf.getFloat());"));
        assertTrue(source.contains("b.sizeScaleRepeats(sizeRepeats).unknown194(sizeRepeats);"));
        assertTrue(source.contains(".colorMultiplierRange(src.colorMultiplierRange)"));
        assertTrue(source.contains(".colorScaleRepeats(src.colorScaleRepeats)"));
        String emitter = read("src/main/java/dev/capsulearena/vfx/ArenaEmitter.java");
        assertTrue(emitter.contains("var colourScale=rng.vector(def.colorMultiplierRange);"));
        String sampler = read("src/main/java/dev/capsulearena/vfx/SourceParticleLocationSampler.java");
        assertTrue(sampler.contains("def.colorRangeE4"));
        assertTrue(sampler.contains("def.colorRangeCc"));
    }

    @Test
    void parserUsesOriginalColorTimingAndVectorArrays() throws IOException {
        String source = read("src/main/java/dev/capsulearena/vfx/ZfxParser.java");

        assertTrue(source.contains("int colorTimeCount = buf.getInt();"));
        assertTrue(source.contains("colorTimes[kfIdx] = buf.getFloat();"));
        assertTrue(source.contains("int colorVectorCount = buf.getInt();"));
        assertTrue(source.contains("sourceKeyframeColor(buf.getFloat())"));
        assertTrue(source.contains(
                "b.addSourceColorKeyframe(colorTimes[kfIdx], color[0], color[1], color[2], color[3]);"));
    }

    @Test
    void parserReadsSizeKeyframesAsValueThenTime() throws IOException {
        String source = read("src/main/java/dev/capsulearena/vfx/ZfxParser.java");

        assertTrue(source.contains(
                "// 3. SizeScale keyframes (em+0x184, 8 bytes/entry: {relativeSize, relativeTime})"));
        assertTrue(source.contains("float relativeSize = buf.getFloat();"));
        assertTrue(source.contains("float relativeTime = buf.getFloat();"));
        assertTrue(source.contains("b.addSizeKeyframe(relativeTime, relativeSize);"));
    }

    @Test
    void drawStyleComesFromRenderSwitchField() throws IOException {
        String parser = read("src/main/java/dev/capsulearena/vfx/ZfxParser.java");
        String def = read("src/main/java/dev/capsulearena/vfx/ArenaEmitterDef.java");

        assertTrue(parser.contains("int drawStyleValue = buf.get() & 0xFF;"));
        assertTrue(parser.contains("b.drawStyle(ArenaEmitterDef.DrawStyle.fromInt(drawStyleValue));"));
        assertTrue(def.contains("ALPHA_MODULATE(4)"));
        assertTrue(def.contains("DARKEN(5)"));
        assertTrue(def.contains("BRIGHTEN(6)"));
    }

    @Test
    void parserReadsEmitterStateFromConfirmedStructOffsets() throws IOException {
        String parser = read("src/main/java/dev/capsulearena/vfx/ZfxParser.java");
        String effectDef = read("src/main/java/dev/capsulearena/vfx/ArenaEffectDef.java");
        String def = read("src/main/java/dev/capsulearena/vfx/ArenaEmitterDef.java");

        assertTrue(parser.contains("b.spinParticles(buf.get() != 0);           // +0x032 em+0x111"));
        assertTrue(parser.contains("b.alphaTest(buf.get() != 0);               // +0x02E em+0x10D"));
        assertTrue(parser.contains("b.zTest(buf.get() != 0);                   // +0x02F em+0x10E"));
        assertTrue(parser.contains("b.zWrite(buf.get() != 0);                  // +0x030 em+0x10F"));
        assertTrue(parser.contains("b.dampRotation(buf.get() != 0);            // +0x031 em+0x110"));
        assertTrue(parser.contains("b.uniformSize(buf.get() != 0);             // +0x033 em+0x1B0"));
        assertTrue(parser.contains("b.useRegularSizeScale(buf.get() != 0);     // +0x034 em+0x1B1"));
        assertTrue(parser.contains("b.useSizeScale(buf.get() != 0);            // +0x035 em+0x1B2"));
        assertTrue(parser.contains("b.automaticInitialSpawning(buf.get() != 0); // +0x036 em+0x1B3"));
        assertTrue(parser.contains("b.blendBetweenSubdivisions(buf.get() != 0); // +0x037 em+0x1BC"));
        assertTrue(parser.contains("b.useRandomSubdivision(buf.get() != 0);    // +0x038 em+0x1BD"));
        assertTrue(parser.contains("b.useSubdivisionScale(buf.get() != 0);     // +0x039 em+0x1BE"));
        assertTrue(parser.contains("int coordinateSystemValue = buf.get() & 0xFF; // +0x03C em+0x0A1"));
        assertTrue(parser.contains("b.coordinateSystem(ArenaEmitterDef.CoordinateSystem.fromInt(coordinateSystemValue));"));
        assertTrue(parser.contains("int velocityDirectionValue = buf.get() & 0xFF; // +0x040 em+0x230"));
        assertTrue(parser.contains("b.getVelocityDirectionFrom(ArenaEmitterDef.VelocityDirection.fromInt(velocityDirectionValue));"));
        assertTrue(parser.contains("b.alphaRef(buf.getInt());                  // +0x046 em+0x108 alpha ref"));
        assertTrue(parser.contains("b.subdivisionStart(buf.getInt());          // +0x04A em+0x1C0"));
        assertTrue(parser.contains("b.subdivisionEnd(buf.getInt());            // +0x04E em+0x1C4"));
        assertTrue(parser.contains("b.textureUSubdivisions(buf.getInt());      // +0x052 em+0x1C8"));
        assertTrue(parser.contains("b.textureVSubdivisions(buf.getInt());      // +0x056 em+0x1CC"));
        assertTrue(parser.contains("b.initialParticlesPerSecond(buf.getFloat()); // +0x06A em+0x1B4"));
        assertTrue(parser.contains("b.particlesPerSecond(buf.getFloat());      // +0x06E em+0x1B8"));
        assertTrue(parser.contains("effectBuilder.trailerFlag39(buf.get() & 0xFF);"));
        assertTrue(effectDef.contains("usesEffectTransformForSpriteRender()"));
        assertTrue(effectDef.contains("bakesParticleTransformAtSpawn()"));
        assertTrue(def.contains("INDEPENDENT(0)"));
        assertTrue(def.contains("RELATIVE(1)"));
        assertTrue(def.contains("ABSOLUTE(2)"));
        assertTrue(def.contains("public final boolean automaticInitialSpawning;"));
        assertTrue(def.contains("public final float initialParticlesPerSecond;"));
        assertTrue(def.contains("public final float particlesPerSecond;"));
        assertTrue(def.contains("public final int alphaRef;"));
        assertTrue(def.contains("public final boolean zTest;"));
        assertTrue(def.contains("public final boolean zWrite;"));
    }

    @Test
    void beamSwordZfxKeepsEffectTrailer39SeparateFromEmitterCoordinateByte() throws IOException {
        Path beamSword = ROOT.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/0020.zfx"));
        ByteBuffer buf = ByteBuffer.wrap(Files.readAllBytes(beamSword)).order(ByteOrder.LITTLE_ENDIAN);
        int version = buf.get(0x0B) & 0xFF;
        buf.position(0x69);
        int effectSizeKeyframes = buf.getInt();
        buf.position(buf.position() + effectSizeKeyframes * 8);
        int emitterCount = buf.getInt();

        int[] emitterTypes = new int[emitterCount];
        int[] emitterCoordinateBytes = new int[emitterCount];
        for (int emIdx = 0; emIdx < emitterCount; emIdx++) {
            int emitterStart = buf.position();
            emitterTypes[emIdx] = buf.getInt(emitterStart);
            emitterCoordinateBytes[emIdx] = buf.get(emitterStart + 0x03C) & 0xFF;
            skipEmitterPayload(buf, emitterStart, version);
        }

        int trailerFlag38 = version > 1 ? buf.get() & 0xFF : 0;
        if (version > 2) {
            for (int emitterType : emitterTypes) {
                if (emitterType == 2) {
                    buf.position(buf.position() + 35);
                }
            }
        }
        int trailerFlag39 = version > 3 ? buf.get() & 0xFF : 0;

        assertEquals(5, version);
        assertEquals(2, emitterCount);
        assertEquals(3, trailerFlag38);
        assertEquals(0, trailerFlag39);
        assertEquals(0, emitterCoordinateBytes[0]);
        assertEquals(0, emitterCoordinateBytes[1]);
    }

    @Test
    void parserReadsSpinRangesInOriginalOrder() throws IOException {
        String parser = read("src/main/java/dev/capsulearena/vfx/ZfxParser.java");
        String def = read("src/main/java/dev/capsulearena/vfx/ArenaEmitterDef.java");

        assertTrue(parser.contains("// +0x15E SpinsPerSecondRange (em+0x138)"));
        assertTrue(parser.contains("float[] spinsPerSecRange = readRangeVec3(buf);"));
        assertTrue(parser.contains(
                "b.spinsPerSecRange(spinsPerSecRange[0], spinsPerSecRange[1], spinsPerSecRange[2], spinsPerSecRange[3], spinsPerSecRange[4], spinsPerSecRange[5]);"));
        assertTrue(parser.contains("// +0x176 StartSpinRange (em+0x150)"));
        assertTrue(parser.contains("float[] spinRange = readRangeVec3(buf);"));
        assertTrue(parser.contains(
                "b.startSpinRange(spinRange[0], spinRange[1], spinRange[2], spinRange[3], spinRange[4], spinRange[5]);"));
        assertTrue(def.contains("Start spin range: { xMin, xMax, yMin, yMax, zMin, zMax } (em+0x150)."));
        assertTrue(def.contains("Spins-per-second range: { xMin, xMax, yMin, yMax, zMin, zMax } (em+0x138)."));
    }

    @Test
    void parserPreservesSpinCcwOrCwVectorAt12C() throws IOException {
        String parser = read("src/main/java/dev/capsulearena/vfx/ZfxParser.java");
        String def = read("src/main/java/dev/capsulearena/vfx/ArenaEmitterDef.java");

        assertTrue(parser.contains("// +0x0B2 SpinCCWorCW sign-flip probabilities (em+0x12C)"));
        assertTrue(parser.contains("Vec3 spinCcwOrCw = readVec3(buf);"));
        assertTrue(parser.contains("float[] spinCcwOrCwValues = new float[]{(float)spinCcwOrCw.x, (float)spinCcwOrCw.y, (float)spinCcwOrCw.z};"));
        assertTrue(parser.contains("b.spinCcwOrCw(spinCcwOrCwValues);"));
        assertTrue(def.contains("public final float[] spinCcwOrCw;"));
        assertTrue(def.contains("public Builder spinCcwOrCw(float[] v)"));
    }

    @Test
    void runtimeUsesRgbaColorKeyframesAndOriginalAdditiveBlend() throws IOException {
        String def = read("src/main/java/dev/capsulearena/vfx/ArenaEmitterDef.java");
        String emitter = read("src/main/java/dev/capsulearena/vfx/ArenaEmitter.java");
        String renderer = read("src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java");
        String sourceState = read(
                "src/main/java/dev/capsulearena/vfx/SourceMeshParticleRenderState.java");

        assertTrue(def.contains("ColorKeyframe(float time, float r, float g, float b, float alpha,"));
        assertTrue(def.contains("float sourceR, float sourceG, float sourceB, float sourceAlpha"));
        assertTrue(emitter.contains("sourceColourState.packed("));
        String colour = read("src/main/java/dev/capsulearena/vfx/SourceParticleColourState.java");
        assertTrue(colour.contains("profile.style() == 1 ? lerp(previous.a()"));
        assertTrue(colour.contains("k.sourceR(), k.sourceG(), k.sourceB(), k.sourceAlpha()"));
        assertTrue(sourceState.contains(
                "case TRANSLUCENT -> new BlendFactors(GL_ONE, GL_ONE, true)"));
        assertTrue(sourceState.contains("case ALPHA_MODULATE"));
        assertTrue(renderer.contains("applyDepthState(def);"));
        assertTrue(renderer.contains("RenderSystem.depthMask(def.zWrite);"));
        assertTrue(renderer.contains("shader.safeGetUniform(\"AlphaRef\").set(alphaRefThreshold(def));"));
        assertTrue(renderer.contains("Math.clamp(def.alphaRef, 0, 255) / 255f"));
        assertTrue(emitter.contains("float spawnRate = sourceSpawnRate()"));
        assertTrue(emitter.contains("highWaterMark < particles.length"));
        assertTrue(emitter.contains("sourceControl.minimum() + sourceControl.maximum()"));
    }

    private static String read(String path) throws IOException {
        return Files.readString(ROOT.resolve(path));
    }

    private static void skipEmitterPayload(ByteBuffer buf, int emitterStart, int version) {
        buf.position(emitterStart + 550);
        int colorTimeCount = buf.getInt();
        buf.position(buf.position() + colorTimeCount * 8);
        int colorVectorCount = buf.getInt();
        buf.position(buf.position() + colorVectorCount * 16);
        int sizeKeyframeCount = buf.getInt();
        buf.position(buf.position() + sizeKeyframeCount * 8);
        int subdivisionKeyframeCount = buf.getInt();
        buf.position(buf.position() + subdivisionKeyframeCount * 4);
        if (version > 4) {
            buf.get();
            int extraKeyframeCount = buf.getInt();
            buf.position(buf.position() + extraKeyframeCount * 16);
        }
    }
}
