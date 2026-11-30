package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.data.SourceSwordLightProfile;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaSwordLightRuntimeTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void bothTrailShadersUseSourceGreaterThanZeroAlphaRule() throws Exception {
        Path shaderRoot = ROOT.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core"));
        for (String kind : new String[]{"textured", "color"}) {
            JsonObject spec = JsonParser.parseString(Files.readString(
                    shaderRoot.resolve((ContentIdentity.root()+"_sword_light_") + kind + ".json"))).getAsJsonObject();
            assertEquals("minecraft:position_" + (kind.equals("textured") ? "tex_color" : "color"),
                    spec.get("vertex").getAsString());
            var alphaUniform = java.util.stream.StreamSupport.stream(
                            spec.getAsJsonArray("uniforms").spliterator(), false)
                    .map(value -> value.getAsJsonObject())
                    .filter(value -> value.get("name").getAsString().equals("AlphaRef"))
                    .findFirst().orElseThrow();
            assertEquals(0.0f, alphaUniform.getAsJsonArray("values").get(0).getAsFloat());
            String fragmentName = spec.get("fragment").getAsString().split(":")[1];
            String fragment = Files.readString(shaderRoot.resolve(fragmentName + ".fsh"));
            assertTrue(fragment.contains("color.a <= AlphaRef"));
            assertFalse(fragment.contains("0.1"));
        }
        String runtime = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaSwordLightRuntime.java"));
        assertTrue(runtime.contains("ArenaShaders.swordLightShader(textured)"));
        assertTrue(runtime.contains("safeGetUniform(\"AlphaRef\").set(0.0f)"));
        assertFalse(runtime.contains("getPositionTexColorShader"));
    }

    @Test
    void unit10001ConsumesLiteralCurrentClientSwordLightProfile() throws Exception {
        String json = Files.readString(ROOT.resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json")));
        JsonObject source = JsonParser.parseString(json).getAsJsonObject()
                .getAsJsonObject("vfxRuntime").getAsJsonObject("swordLightProfile");
        SourceSwordLightProfile profile = new SourceSwordLightProfile(
                source.get("widthRaw").getAsInt(),
                source.get("interpolationDistanceRaw").getAsFloat(),
                (int) source.get("centerColorArgb").getAsLong(),
                (int) source.get("edgeColorArgb").getAsLong(),
                source.get("texturePath").getAsString(),
                source.get("alphaDecayPerRender").getAsFloat(),
                source.get("blendModeRaw").getAsInt());

        assertTrue(profile.enabled());
        assertEquals(90, profile.widthRaw());
        assertEquals(2.25f, profile.widthBlocks(), 1.0E-6f);
        assertEquals(10.0f, profile.interpolationDistanceRaw(), 0.0f);
        assertEquals(0.25f, profile.interpolationDistanceBlocks(), 1.0E-6f);
        assertEquals(0x00AD5AE1, profile.centerColorArgb());
        assertEquals(0x7FFFFFFF, profile.edgeColorArgb());
        assertEquals("", profile.texturePath());
        assertEquals(0.85f, profile.alphaDecayPerRender(), 1.0E-6f);
        assertEquals(0, profile.blendModeRaw());
    }

    @Test
    void runtimeDeclaresSourceCatmullRomTriangleStripAndBothCorpusBlendModes()
            throws Exception {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaSwordLightRuntime.java"));
        assertTrue(source.contains("VertexFormat.Mode.TRIANGLE_STRIP"));
        assertTrue(source.contains("new SourceSwordLightGeometry("));
        assertTrue(source.contains("geometry.update()"));
        assertTrue(source.contains("geometry.push(toSource(sample.center()), toSource(sample.edge()))"));
        assertFalse(source.contains("Math.ceil("));
        assertTrue(source.contains("GlConst.GL_SRC_ALPHA, GlConst.GL_ONE"));
        assertTrue(source.contains("RenderSystem.defaultBlendFunc()"));
    }

    @Test
    void generatedCorpusUsesOnlyRecoveredSwordLightBlendModes() throws Exception {
        Path unitRoot = ROOT.resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));
        int active = 0;
        try (var paths = Files.list(unitRoot)) {
            for (Path path : paths.filter(value -> value.toString().endsWith(".json")).toList()) {
                JsonObject unit = JsonParser.parseString(Files.readString(path))
                        .getAsJsonObject();
                JsonObject vfx = unit.getAsJsonObject("vfxRuntime");
                if (vfx == null || !vfx.has("swordLightProfile")) continue;
                JsonObject profile = vfx.getAsJsonObject("swordLightProfile");
                if (profile.get("widthRaw").getAsInt() <= 0) continue;
                active++;
                int blend = profile.get("blendModeRaw").getAsInt();
                assertTrue(blend == 0 || blend == 7,
                        () -> path.getFileName() + " unsupported blend " + blend);
            }
        }
        assertEquals(827, active);
    }

    @Test
    void runtimeDeclaresAllEightNativeSwordLightBlendModes() throws Exception {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaSwordLightRuntime.java"));
        assertTrue(source.contains("resolveBlendState(int blendModeRaw)"));
        assertTrue(source.contains("GL_ONE_MINUS_DST_COLOR"));
        assertTrue(source.contains("GL_DST_COLOR"));
        assertTrue(source.contains("GL_FUNC_SUBTRACT"));
        assertTrue(source.contains("GL14.GL_MAX"));
        assertTrue(source.contains("GL14.GL_MIN"));
        assertTrue(source.contains("ShaderPackCompat.drawEffect(mesh, blendState.factors(), blendState.equation())"));
    }
}
