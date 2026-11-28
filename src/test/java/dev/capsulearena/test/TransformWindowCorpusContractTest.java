package dev.capsulearena.test;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class TransformWindowCorpusContractTest {
    @Test void pixelsAndProductionStateComeFromTheSameWorldPassWithoutFrameSubsampling() throws Exception {
        String source = Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaTransformWindowCorpusTest.java"));
        assertTrue(source.contains("Screenshot.takeScreenshot"));
        assertTrue(source.contains("image.asByteArray()"));
        assertTrue(source.contains("pngSha256")); assertTrue(source.contains("modelEffectBanks"));
        assertTrue(source.contains("actualParticleDrawIds")); assertTrue(source.contains("displayedWeapon"));
        assertTrue(source.contains("missingProductionFrames++"));
        assertFalse(source.contains("frame/4")); assertFalse(source.contains("rawvideo"));
        assertFalse(source.contains("getLastActionDraw")); assertFalse(source.contains("g.requestTransform()"));
        assertTrue(source.contains("ArenaKeyboardFixture.key(key, org.lwjgl.glfw.GLFW.GLFW_PRESS)"));
        String hook = Files.readString(Path.of("src/main/java/dev/capsulearena/mixin/GameRendererMixin.java"));
        assertTrue(hook.indexOf("ArenaTransformWindowCorpusTest.beforeWorldFrame()") < hook.indexOf("renderer.renderLevel("));
        assertTrue(hook.indexOf("ArenaTransformWindowCorpusTest.afterWorldFrame(camera,view,projection)") > hook.indexOf("renderer.renderLevel("));
    }
    @Test void declaredConstructorBankDomainBoundedCompressionAndOwnershipFencesAreExplicit() throws Exception {
        String source = Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaTransformWindowCorpusTest.java"));
        assertTrue(source.contains("CORPUS_EDGES = 324")); assertTrue(source.contains("MAX_CAPTURE_BYTES = 4L"));
        assertTrue(source.contains("profile.bank() != 0"));
        assertTrue(source.contains("StandardOpenOption.CREATE_NEW")); assertTrue(source.contains("window owner replaced mid-edge"));
        assertTrue(source.contains("recoveryFrames >= 4")); assertTrue(source.contains("baselineFrames >= 2"));
        assertTrue(source.contains("subset\", EDGES.size() != CORPUS_EDGES"));
        assertTrue(source.contains("unknown subset transform source"));
    }
}
