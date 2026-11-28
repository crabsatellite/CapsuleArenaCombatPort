package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaEmitterStateContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void spawnKeepsSampledSizeForExactlyOnePostBirthSizeUpdate() throws IOException {
        String source = readEmitter();

        int textureFrame = source.indexOf("particle.textureFrame = initialTextureFrame();");
        int alive = source.indexOf("particle.alive = true;", textureFrame);

        assertTrue(textureFrame > 0);
        assertTrue(alive > textureFrame);
        assertFalse(source.substring(textureFrame, alive).contains("evaluateSourceSize("));
        assertFalse(source.substring(textureFrame, alive).contains("evaluateSourceColour("));
        int update = source.indexOf("evaluateSourceSize(particle);");
        assertTrue(update > 0 && update < textureFrame);
        assertEquals(update, source.lastIndexOf("evaluateSourceSize(particle);"));
    }

    @Test
    void sizeZeroTimeUsesLiteralNativeBranchNotTheOldEpsilon() throws IOException {
        String source = readEmitter();

        String colour = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/vfx/SourceParticleColourState.java"));
        assertTrue(colour.contains("key.time() == 0 ? 1"));
        assertFalse(colour.contains("0.0001"));
        String size = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/vfx/SourceParticleSizeState.java"));
        assertTrue(size.contains("next.time() == 0 ? 1"));
        assertFalse(size.contains("0.0001"));
    }

    @Test
    void textureSubdivisionFramesComeFromEmitterDefinition() throws IOException {
        String source = readEmitter();

        assertTrue(source.contains("private void updateTextureFrame"));
        assertTrue(source.contains("if(!def.useRandomSubdivision)particle.textureFrame=-1;"));
        assertTrue(source.contains("if(end!=0)return (int)(value*(end-start)+start);"));
        assertTrue(source.contains("return clampedTextureFrame(Math.round(lerp(start, end, t)));"));
        assertTrue(source.contains("def.textureUSubdivisions > 1 || def.textureVSubdivisions > 1"));
    }

    @Test
    void boostTrailUsesOriginalInitialAndSustainSpawnRates() throws IOException {
        ByteBuffer buf = ByteBuffer.wrap(Files.readAllBytes(
                ROOT.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/0143.zfx"))))
                .order(ByteOrder.LITTLE_ENDIAN);

        assertEquals(5, buf.get(0x0B) & 0xFF);
        assertEquals(0, buf.getInt(0x69));
        int emitterStart = 0x71;
        assertEquals(1, buf.getInt(0x6D));
        assertEquals(5, buf.getInt(emitterStart + 0x042)); // maxParticles
        assertFalse(buf.get(emitterStart + 0x036) != 0); // automaticInitialSpawning
        assertEquals(0, buf.get(emitterStart + 0x040) & 0xFF); // GetVelocityDirectionFrom
        assertEquals(15.0f, buf.getFloat(emitterStart + 0x06A), 0.0001f);
        assertEquals(0.0f, buf.getFloat(emitterStart + 0x06E), 0.0001f);
        assertEquals(0.8f, buf.getFloat(emitterStart + 0x0E6), 0.0001f);
        assertEquals(0.8f, buf.getFloat(emitterStart + 0x0EA), 0.0001f);

        String defSource = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/vfx/ArenaEmitterDef.java"));
        assertTrue(defSource.contains("return automaticInitialSpawning ? automaticInitialSpawnRate() : initialParticlesPerSecond;"));
        assertTrue(defSource.contains("return particlesPerSecond;"));
    }

    @Test
    void effectTrailer39ControlsWorldBakeAtBirth() throws IOException {
        String source = readEmitter();
        String effectDef = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/vfx/ArenaEffectDef.java"));
        String renderer = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java"));

        assertTrue(effectDef.contains("return trailerFlag39 != 2;"));
        assertTrue(effectDef.contains("return trailerFlag39 == 2;"));
        assertTrue(source.contains("sourceSpatial.worldBaked"));
        assertTrue(renderer.contains("effect.usesEffectTransformForSpriteRender()"));
        assertFalse(source.contains("def.coordinateSystem != ArenaEmitterDef.CoordinateSystem.RELATIVE"));
        assertFalse(source.contains("if (def.coordinateSystem == ArenaEmitterDef.CoordinateSystem.ABSOLUTE)"));
    }

    @Test
    void boneAttachedEffectsScaleEmitterLocalUnitsBeforeWorldBake() throws IOException {
        String effect = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/vfx/ArenaEffect.java"));
        String emitter = readEmitter();

        int spawnPosition = emitter.indexOf("spawnPosition(particle);");
        int sourceState = emitter.indexOf("particle.sourceSpatial=SourceParticleSpatialState.birth", spawnPosition);
        int unitBoundary = emitter.indexOf("publishSourceSpatial(particle);", sourceState);

        assertTrue(effect.contains("STANDALONE_SOURCE_WORLD_UNIT_SCALE"));
        assertTrue(effect.contains("this.scale = defaultParticleScale();"));
        assertTrue(effect.contains("this.scale = particleScaleForModelScale(boneModelScale)"));
        assertTrue(effect.contains("* maximumSourceAttachmentScale();"));
        assertTrue(effect.contains("return modelScale;"));
        assertTrue(emitter.contains("var sampledVelocity=rng.vector"));
        assertTrue(sourceState > spawnPosition && unitBoundary > sourceState);
        assertFalse(emitter.contains("particle.posX *= currentEffectScale;"));
        assertTrue(effect.contains("sourceParticleFrame()"));
    }

    @Test
    void boostTrailParticleScaleUsesParentModelAndSeparateObsChildScale() throws IOException {
        String effectSource = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/vfx/ArenaEffect.java"));
        ByteBuffer buf = ByteBuffer.wrap(Files.readAllBytes(
                ROOT.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/0143.zfx"))))
                .order(ByteOrder.LITTLE_ENDIAN);
        int emitterStart = 0x71;
        int startSizeRange = emitterStart + 0x1A6;
        float startSizeXMax = buf.getFloat(startSizeRange + 4);
        float startSizeYMax = buf.getFloat(startSizeRange + 12);
        float startSizeZMax = buf.getFloat(startSizeRange + 20);
        float maxSourceSize = Math.max(startSizeXMax, Math.max(startSizeYMax, startSizeZMax));
        float particleScale = 0.15f;

        assertTrue(effectSource.contains("STANDALONE_SOURCE_WORLD_UNIT_SCALE"));
        assertTrue(effectSource.contains("return modelScale;"));
        assertTrue(effectSource.contains("* maximumSourceAttachmentScale();"));
        assertEquals(100.0f, maxSourceSize, 0.0001f);
        assertEquals(0.15f, particleScale, 0.0001f);
        assertEquals(15.0f, maxSourceSize * particleScale, 0.0001f,
                "raw attached extent precedes the independent OBS child scale");
    }

    private static String readEmitter() throws IOException {
        return Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/vfx/ArenaEmitter.java"));
    }

    @Test
    void corpusBirthWaitsForRealEffectFrameInsteadOfInventingAParent() throws IOException {
        String emitter = readEmitter();
        String harness = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/test/ArenaBareMetalMeshParticleTest.java"));
        assertTrue(emitter.contains("if (!hasSourceParticleFrame())"));
        assertTrue(harness.contains("!emitter.hasSourceParticleFrame()"));
        assertTrue(harness.indexOf("!emitter.hasSourceParticleFrame()")
                < harness.indexOf("emitter.forceOneTestParticle()"));
    }
}
