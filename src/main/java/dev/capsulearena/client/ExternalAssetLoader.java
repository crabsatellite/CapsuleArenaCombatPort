package dev.capsulearena.client;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads original assets (.mod, .ani, .json, .png) from an external folder
 * in the game directory, bypassing the Minecraft resource system.
 * <p>
 * Expected folder structure:
 * <pre>
 *   &lt;game_dir&gt;/<namespace>/
 *     models/       *.mod files
 *     animations/   *.ani files
 *     textures/     *.png files
 *     units/        *.json unit definitions
 * </pre>
 * <p>
 * The loader checks external files first. Missing external files are resolved
 * by the caller's packaged Minecraft resource layer.
 */
public final class ExternalAssetLoader {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String ROOT_DIR = ContentIdentity.namespace();
    private static final String MODELS_DIR = "models";
    private static final String ANIMATIONS_DIR = "animations";
    private static final String TEXTURES_DIR = "textures";
    private static final String UNITS_DIR = "units";

    private static Path rootPath;
    private static boolean initialized;
    private static boolean packagedTestLaneReported;

    private ExternalAssetLoader() {}

    /**
     * Get the root external assets directory, creating it if it doesn't exist.
     */
    public static Path getRootPath() {
        // Release-like unattended tests must not silently depend on developer
        // junctions to extracted models/animations/textures. Normal players keep
        // their existing external resource override behavior unchanged.
        if(Boolean.getBoolean("capsulearena.tests.enabled")&&Boolean.getBoolean("capsulearena.tests.unattended")) {
            if(!packagedTestLaneReported) {
                LOGGER.info("[Arena packaged-assets] PASS externalModelAnimationTextureUnitOverridesDisabled=true");
                packagedTestLaneReported=true;
            }
            return null;
        }
        if (!initialized) {
            initialized = true;
            rootPath = FMLPaths.GAMEDIR.get().resolve(ROOT_DIR);
            if (!Files.isDirectory(rootPath)) {
                try {
                    Files.createDirectories(rootPath);
                    Files.createDirectories(rootPath.resolve(MODELS_DIR));
                    Files.createDirectories(rootPath.resolve(ANIMATIONS_DIR));
                    Files.createDirectories(rootPath.resolve(TEXTURES_DIR));
                    Files.createDirectories(rootPath.resolve(UNITS_DIR));
                    LOGGER.info("Created external assets directory: {}", rootPath);
                } catch (IOException e) {
                    LOGGER.error("Failed to create assets directory: {}", rootPath, e);
                    rootPath = null;
                }
            } else {
                LOGGER.info("external assets directory: {}", rootPath);
            }
        }
        return rootPath;
    }

    /**
     * Try to load a .mod model file from the external folder.
     *
     * @param modelId the model ID (e.g. "0000")
     * @return raw file bytes, or null if not found externally
     */
    public static byte[] loadModelBytes(String modelId) {
        return loadFile(MODELS_DIR, modelId + ".mod");
    }

    /**
     * Try to load a .ani animation file from the external folder.
     *
     * @param animId the animation ID (e.g. "0001")
     * @return raw file bytes, or null if not found externally
     */
    public static byte[] loadAnimationBytes(String animId) {
        return loadFile(ANIMATIONS_DIR, animId + ".ani");
    }

    /**
     * Try to load a texture file from the external folder.
     *
     * @param textureId the texture ID (e.g. "0445")
     * @return raw file bytes, or null if not found externally
     */
    public static byte[] loadTextureBytes(String textureId) {
        return loadFile(TEXTURES_DIR, textureId + ".png");
    }

    /**
     * List all unit definition JSON files in the external units folder.
     *
     * @return list of (unitId, jsonContent) pairs
     */
    public static List<UnitEntry> listExternalUnits() {
        List<UnitEntry> result = new ArrayList<>();
        Path root = getRootPath();
        if (root == null) return result;

        Path unitsDir = root.resolve(UNITS_DIR);
        if (!Files.isDirectory(unitsDir)) return result;

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(unitsDir, "*.json")) {
            for (Path p : stream) {
                String filename = p.getFileName().toString();
                String unitId = filename.substring(0, filename.lastIndexOf('.'));
                try {
                    String json = Files.readString(p);
                    result.add(new UnitEntry(unitId, json));
                } catch (IOException e) {
                    LOGGER.error("Failed to read external unit file: {}", p, e);
                }
            }
        } catch (IOException e) {
            LOGGER.error("Failed to list external units in: {}", unitsDir, e);
        }

        return result;
    }

    /**
     * Get the path to an external texture file (for dynamic texture registration).
     *
     * @param textureId the texture ID (e.g. "0445")
     * @return the path, or null if not found
     */
    public static Path getTexturePath(String textureId) {
        Path root = getRootPath();
        if (root == null) return null;
        Path texPath = root.resolve(TEXTURES_DIR).resolve(textureId + ".png");
        return Files.isRegularFile(texPath) ? texPath : null;
    }

    // --- Internal ---

    private static byte[] loadFile(String subdir, String filename) {
        Path root = getRootPath();
        if (root == null) return null;

        Path filePath = root.resolve(subdir).resolve(filename);
        if (!Files.isRegularFile(filePath)) return null;

        try {
            byte[] bytes = Files.readAllBytes(filePath);
            LOGGER.debug("Loaded external asset: {}", filePath);
            return bytes;
        } catch (IOException e) {
            LOGGER.error("Failed to read external asset: {}", filePath, e);
            return null;
        }
    }

    /**
     * A unit definition entry loaded from external files.
     */
    public static record UnitEntry(String unitId, String json) {}
}
