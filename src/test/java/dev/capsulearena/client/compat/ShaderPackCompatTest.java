package dev.capsulearena.client.compat;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Source contract for the shader-pack compatibility choice (client classes are not on the unit-test classpath).
 * Without Iris, or outside a pack's world pass, every draw keeps this mod's own program and render type.
 */
class ShaderPackCompatTest {
    private static final Path SRC = Path.of("src/main/java/dev/capsulearena");

    private static String read(String file) throws Exception {
        return Files.readString(SRC.resolve(file)).replace("\r\n", "\n");
    }

    @Test
    void irisIsReachedOnlyThroughItsPublicApiByReflection() throws Exception {
        String compat = read("client/compat/ShaderPackCompat.java");
        assertFalse(compat.contains("import net.irisshaders"));
        assertTrue(compat.contains("Class.forName(\"net.irisshaders.iris.api.v0.IrisApi\")"));
        assertTrue(compat.contains("\"isShaderPackInUse\""));
        assertTrue(compat.contains("\"isRenderingShadowPass\""));
        // A missing Iris, or any failure to ask it, means no shader pack.
        assertTrue(compat.contains("} catch (Throwable absent) {\n            api = null;"));
        assertTrue(compat.contains("if (API == null || query == null) return false;"));
    }

    @Test
    void outsideAPacksWorldPassTheOwnChoiceIsReturnedUnchanged() throws Exception {
        String compat = read("client/compat/ShaderPackCompat.java");
        assertTrue(compat.contains("return active() && !dev.capsulearena.client.camera.ArenaSpecialCameraController.active();"));
        assertTrue(compat.contains("if (!worldPass()) return own;"));
        assertTrue(compat.contains("return worldPass() ? DefaultVertexFormat.POSITION_TEX_COLOR : DefaultVertexFormat.PARTICLE;"));
        assertTrue(compat.contains("return worldPass() || shadowPass();"));
    }

    @Test
    void everyOwnWorldProgramGoesThroughTheCompatibilityChoice() throws Exception {
        String[] sites = {
                "client/hud/ArenaUnitHealthRenderer.java", "client/hud/ArenaLeaderMarkerRenderer.java",
                "client/hud/ArenaHitWordRenderer.java", "client/hud/ArenaPersonaHudRenderer.java",
                "client/hud/ArenaTargetReticleRenderer.java", "vfx/ArenaEffectRenderer.java",
                "vfx/ArenaSwordLightRuntime.java"};
        for (String site : sites) {
            String text = read(site);
            assertTrue(text.contains("ShaderPackCompat.world("), site);
            assertFalse(text.contains("RenderSystem.setShader(ArenaShaders::"), site);
        }
        String effects = read("vfx/ArenaEffectRenderer.java");
        assertTrue(effects.contains("shader != null ? dev.capsulearena.client.compat.ShaderPackCompat.effectFormat() : DefaultVertexFormat.PARTICLE"));
        String types = read("client/render/ArenaRenderTypes.java");
        // Vanilla path: the material program is returned unchanged; packs take the vanilla entity type first.
        assertTrue(types.contains("if(dev.capsulearena.client.compat.ShaderPackCompat.packDrawsWorld())return shaderPackModel("));
        assertTrue(types.contains("shader.safeGetUniform(\"MaterialEmission\").set(key.r(),key.g(),key.b());\n                        return shader;"));
    }
}
