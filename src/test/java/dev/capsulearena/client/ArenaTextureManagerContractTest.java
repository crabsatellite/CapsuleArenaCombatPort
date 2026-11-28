package dev.capsulearena.client;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class ArenaTextureManagerContractTest {

    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Path MISSING_TEXTURE = ROOT.resolve(
            ("content/original/assets/"+ContentIdentity.namespace()+"/textures/"+ContentIdentity.root()+"/missing.png"));
    private static final Path UNIT_TEXTURE = ROOT.resolve(
            ("content/original/assets/"+ContentIdentity.namespace()+"/textures/"+ContentIdentity.root()+"/0487.png"));
    private static final Path ZFX_TEXTURE = ROOT.resolve(
            ("content/original/assets/"+ContentIdentity.namespace()+"/textures/"+ContentIdentity.root()+"/0022.png"));

    @Test
    void missingTextureIsGeneratedPackagedResource() throws IOException {
        assertTrue(Files.isRegularFile(MISSING_TEXTURE), "missing generated texture");

        BufferedImage image = ImageIO.read(MISSING_TEXTURE.toFile());
        assertNotNull(image, "missing texture must be a readable PNG");
        assertEquals(16, image.getWidth());
        assertEquals(16, image.getHeight());

        Set<Integer> colors = new HashSet<>();
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                colors.add(image.getRGB(x, y));
            }
        }
        assertTrue(colors.contains(0xFFFF00FF), "missing texture should expose magenta checker pixels");
        assertTrue(colors.contains(0xFF000000), "missing texture should expose black checker pixels");
    }

    @Test
    void textureManagerUsesPackagedMissingTextureInsteadOfProceduralGlow() throws IOException {
        String source = Files.readString(
                ROOT.resolve("src/main/java/dev/capsulearena/client/ArenaTextureManager.java"),
                StandardCharsets.UTF_8);

        assertTrue(source.contains("MISSING_TEXTURE"));
        assertTrue(source.contains("registerMissingTextureAlias"));
        assertTrue(source.contains("ensureRegisteredIfAvailable"));
        assertTrue(source.contains("MISSING_ALIASES"));
        assertTrue(source.contains("using packaged missing texture"));
        assertFalse(source.contains("registerFallbackGlow"));
        assertFalse(source.contains("generating fallback glow"));
        assertFalse(source.contains("new NativeImage(NativeImage.Format.RGBA"));
        assertFalse(source.contains("Math.sqrt"));
    }

    @Test
    void importedRuntimeTexturesAreReadablePngResources() throws IOException {
        assertTrue(Files.isRegularFile(UNIT_TEXTURE), "missing generated unit texture");
        assertTrue(Files.isRegularFile(ZFX_TEXTURE), "missing generated ZFX texture");

        BufferedImage unitImage = ImageIO.read(UNIT_TEXTURE.toFile());
        BufferedImage zfxImage = ImageIO.read(ZFX_TEXTURE.toFile());

        assertNotNull(unitImage, "unit texture must be a readable PNG");
        assertNotNull(zfxImage, "ZFX texture must be a readable PNG");
        assertTrue(unitImage.getWidth() > 0);
        assertTrue(unitImage.getHeight() > 0);
        assertTrue(zfxImage.getWidth() > 0);
        assertTrue(zfxImage.getHeight() > 0);
    }

    @Test void admissionChecksNativeResidentAndGpuAndDoesNotCacheDecodeFailureAsSuccess()throws IOException {
        String source=Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/client/ArenaTextureManager.java"));
        assertTrue(source.contains("resident==READY_TEXTURES.get(textureLoc)"));
        assertTrue(source.contains("resident==MissingTextureAtlasSprite.getTexture()"));
        assertTrue(source.contains("uploaded(resident)"));
        assertTrue(source.contains("FAILED.add(textureLoc); // refuse until explicit invalidation/reload, never mark as ready"));
        assertFalse(source.contains("REGISTERED.add(textureLoc); // mark to avoid repeated failures"));
        assertTrue(source.contains("OWNED_DYNAMIC.forEach"));
        assertTrue(source.contains("manager.getTexture(location,null)==texture"));
        int start=source.indexOf("public static boolean ensureRegisteredIfAvailable(");
        int fast=source.indexOf("if (isAdmittedFromCache(textureLoc)) return true;",start);
        int query=source.indexOf("glGetInteger(",start);
        assertTrue(fast>start&&query>fast,"verified native cache hits return before any GL state query");
    }

    @Test
    void assetGeneratorOwnsMissingTextureManifestEntry() throws IOException {
        String manifest = Files.readString(
                ROOT.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/imported-assets.json")),
                StandardCharsets.UTF_8);
        // The generator the manifest records as its producer.
        String generator = Files.readString(
                ROOT.resolve(com.google.gson.JsonParser.parseString(manifest).getAsJsonObject().get("generatedBy").getAsString()),
                StandardCharsets.UTF_8);

        assertTrue(generator.contains("MISSING_TEXTURE_RESOURCE"));
        assertTrue(manifest.contains("\"missingTextures\": 1"));
        assertTrue(manifest.contains("\"kind\": \"missing-texture\""));
        assertFalse(manifest.contains("\"fallbackTextures\""));
        assertFalse(manifest.contains("\"kind\": \"fallback-texture\""));
        assertTrue(manifest.contains(("\""+ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/missing.png\"")));
        var imported=com.google.gson.JsonParser.parseString(manifest).getAsJsonObject();
        assertEquals(1614,imported.getAsJsonObject("counts").get("textures").getAsInt());
        assertEquals(0,imported.getAsJsonObject("counts").get("texturesMissingFromSourceConversion").getAsInt());
        assertTrue(generator.contains("UTF16_TEXTURE_REFERENCE_RE"));
        assertTrue(manifest.contains(("\""+ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/3960.png\"")),
                "literal UTF16 model material dependency cannot be supplied only by developer overrides");
        assertTrue(manifest.contains(("\""+ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/0487.png\"")));
        assertTrue(manifest.contains(("\""+ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/0022.png\"")));
        assertTrue(manifest.contains(("\""+ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/2954.png\"")));
        assertTrue(manifest.contains(("\""+ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/3090.png\"")));
        assertTrue(manifest.contains(("\""+ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/3133.png\"")),
                "ordinary constructor model dependencies must include literal source texture 3133");
        assertTrue(manifest.contains(("\""+ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/2032.png\"")));
    }
}
