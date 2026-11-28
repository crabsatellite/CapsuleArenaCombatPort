package dev.capsulearena.vfx;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class SourceWorldParticleSamplerPolicyTest {
    @Test void nativeLinearDoesNotMakeSingleLevelTextureIncomplete(){assertEquals(0x2601,SourceWorldParticleSamplerPolicy.minFilter(false));assertEquals(0x2601,SourceWorldParticleSamplerPolicy.magFilter());}
    @Test void existingMipChainUsesNativeLinearMipBlend(){assertEquals(0x2703,SourceWorldParticleSamplerPolicy.minFilter(true));}
    @Test void bothRendererKindsUseScopedPolicyWithoutGlobalTextureChange()throws Exception {
        String renderer=Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java"));
        assertTrue(renderer.contains("WorldParticleTextureSampling.open(texLoc)"));assertTrue(renderer.contains("WorldParticleTextureSampling.open(texture)"));
        String scope=Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/WorldParticleTextureSampling.java"));
        assertTrue(scope.contains("set(GL11.GL_TEXTURE_MIN_FILTER,beforeMin)"));assertTrue(scope.contains("set(GL11.GL_TEXTURE_MAG_FILTER,beforeMag)"));
        assertFalse(scope.contains("GL_TEXTURE_WRAP"));assertFalse(scope.contains("setFilter("));
    }
}
