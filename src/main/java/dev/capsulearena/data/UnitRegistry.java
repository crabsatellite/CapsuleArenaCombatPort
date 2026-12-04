package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Registry of all available original units, loaded from JSON files.
 * <p>
 * Unit definitions are loaded from two sources, with external files taking priority:
 * <ol>
 *   <li><b>External folder</b>: {@code <game_dir>/<namespace>/units/*.json}. These override
 *       resource pack definitions, allowing modders to edit unit stats without rebuilding the mod.</li>
 *   <li><b>Resource pack</b>: {@code assets/<namespace>/<root>/units/*.json} inside the mod JAR
 *       or any loaded resource pack.</li>
 * </ol>
 * <p>
 * The registry uses lazy loading for external files and accepts the active
 * {@link ResourceManager} from common/server and client reload listeners for full pack data.
 */
public final class UnitRegistry {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Resource-pack subdirectory scanned for unit JSON files. */
    private static final String UNITS_PATH = (ContentIdentity.root()+"/units");
    private static final String MODID = ContentIdentity.namespace();
    private static final String EXTERNAL_ROOT_DIR = ContentIdentity.namespace();
    private static final String EXTERNAL_UNITS_DIR = "units";
    private static final String BUNDLED_UNIT_ROOT = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/");
    private static final String BUNDLED_UNIT_INDEX = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/unit-index.json");

    /** Master map: unit ID (filename without .json) -> parsed definition. */
    private static final Map<String, UnitDefinition> UNITS = new HashMap<>();
    /** Whether the registry has been populated at least once. */
    private static boolean loaded = false;
    private static long contentGeneration;

    /** Changes even for a same-id reload; entity/render owners cannot key only
     * on the unit string. Conservative invalidation also covers empty reloads. */
    public static synchronized long contentGeneration() { return contentGeneration; }

    /** Default unit ID used when no unit is specified (e.g., fresh entity spawn). */
    public static final String DEFAULT_UNIT_ID = "10001";

    private UnitRegistry() {}

    /**
     * Get a unit definition by ID.
     * Triggers lazy external loading if no resource reload has populated the registry yet.
     *
     * @param unitId the unit ID (filename without .json extension)
     * @return the unit definition, or null if not found
     */
    @Nullable
    public static synchronized UnitDefinition getUnit(String unitId) {
        ensureLoaded();
        return UNITS.get(unitId);
    }

    /**
     * Effective default unit ID for the currently loaded pack set. Keeps {@link #DEFAULT_UNIT_ID}
     * whenever external content provides it, otherwise selects the first packaged unit.
     */
    public static synchronized String effectiveDefaultUnitId() {
        ensureLoaded();
        if (UNITS.containsKey(DEFAULT_UNIT_ID)) return DEFAULT_UNIT_ID;
        if (!dev.capsulearena.ModItems.PACKAGED_MECH_ITEMS.isEmpty()) {
            return dev.capsulearena.ModItems.PACKAGED_MECH_ITEMS.keySet().iterator().next();
        }
        if (!UNITS.isEmpty()) return UNITS.keySet().iterator().next();
        return DEFAULT_UNIT_ID;
    }

    /**
     * Get the default unit definition.
     */
    @Nullable
    public static UnitDefinition getDefaultUnit() {
        return getUnit(effectiveDefaultUnitId());
    }

    /**
     * Get all registered unit IDs.
     */
    public static synchronized Collection<String> getUnitIds() {
        ensureLoaded();
        return Collections.unmodifiableCollection(UNITS.keySet());
    }

    /**
     * Get all registered unit definitions.
     */
    public static synchronized Collection<UnitDefinition> getAllUnits() {
        ensureLoaded();
        return Collections.unmodifiableCollection(UNITS.values());
    }

    /**
     * Get the total number of registered units.
     */
    public static synchronized int getUnitCount() {
        ensureLoaded();
        return UNITS.size();
    }

    /**
     * Clear and reload external unit definitions. Resource-pack definitions are
     * installed through {@link #loadFromResourceManager(ResourceManager)}.
     */
    public static synchronized void reload() {
        UNITS.clear();
        loaded = false;
        ensureLoaded();
    }

    /**
     * Clear and reload all unit definitions from external and resource-pack sources.
     * External unit JSON files take priority over resources from packs or the mod JAR.
     */
    public static synchronized void loadFromResourceManager(ResourceManager resourceManager) {
        dev.capsulearena.movement.SourceMovementAnimationTimeline.bindResources(resourceManager);
        Map<String, UnitDefinition> previousUnits = new HashMap<>(UNITS);
        UNITS.clear();
        loaded = true;
        loadAllUnits(resourceManager);
        if (UNITS.isEmpty() && !previousUnits.isEmpty()) {
            UNITS.putAll(previousUnits);
            LOGGER.warn("Ignoring empty unit resource reload; keeping {} existing unit definitions",
                    UNITS.size());
        }
        contentGeneration++;
    }

    /**
     * Triggers lazy loading if not yet done. Safe to call repeatedly; only
     * the first call (per load/reload cycle) actually scans external files.
     */
    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        loadAllUnits(null);
        contentGeneration++;
    }

    /**
     * Load unit definitions from external folder first, then from the supplied resource pack manager.
     * External definitions take priority: if both sources have "10001.json",
     * the external version wins and the resource-pack version is skipped.
     */
    private static void loadAllUnits(@Nullable ResourceManager resourceManager) {
        if (loadUnitsFromPacks()) return;
        for (UnitEntry entry : listExternalUnits()) {
            UnitDefinition def = UnitDefinition.fromJson(entry.unitId(), entry.json());
            if (def != null) {
                UNITS.put(entry.unitId(), def);
                LOGGER.info("Loaded external unit definition: {}", entry.unitId());
            }
        }

        int externalCount = UNITS.size();

        if (resourceManager == null) {
            LOGGER.info("UnitRegistry loaded {} external unit definitions; resource-pack load awaits reload event",
                    UNITS.size());
            return;
        }

        try {
            Map<ResourceLocation, Resource> resources = resourceManager.listResources(
                    UNITS_PATH,
                    loc -> loc.getPath().endsWith(".json") && loc.getNamespace().equals(MODID)
            );

            for (Map.Entry<ResourceLocation, Resource> entry : resources.entrySet()) {
                ResourceLocation loc = entry.getKey();
                String path = loc.getPath();

                String filename = path.substring(path.lastIndexOf('/') + 1);
                String unitId = filename.replace(".json", "");

                if (UNITS.containsKey(unitId)) continue;

                try (InputStream is = entry.getValue().open()) {
                    String json = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                    UnitDefinition def = UnitDefinition.fromJson(unitId, json);
                    if (def != null) {
                        UNITS.put(unitId, def);
                    }
                } catch (Exception e2) {
                    LOGGER.error("Failed to load unit definition '{}': {}", unitId, e2.getMessage());
                }
            }
        } catch (Exception e) {
            LOGGER.error("Failed to scan unit definitions: {}", e.getMessage());
        }

        // A dedicated server reloads data-pack resources and therefore cannot
        // enumerate JSON stored under assets/. The generated classpath index is
        // the deterministic server fallback; entries already loaded from an
        // external folder or client resource pack retain priority.
        loadBundledUnitsFromIndex();

        LOGGER.info("UnitRegistry loaded {} unit definitions ({} external)",
                UNITS.size(),
                externalCount);
    }

    /** With content packs configured, their unit documents are the only unit source. */
    private static boolean loadUnitsFromPacks() {
        var packs = dev.capsulearena.content.ContentPacks.get();
        if (packs == null) return false;
        for (Map.Entry<String, byte[]> entry : packs.units().entrySet()) {
            UnitDefinition definition = UnitDefinition.fromJson(entry.getKey(), new String(entry.getValue(), StandardCharsets.UTF_8));
            if (definition != null) UNITS.put(entry.getKey(), definition);
        }
        LOGGER.info("UnitRegistry loaded {} unit definitions from {} content packs", UNITS.size(), packs.packs());
        return true;
    }

    private static void loadBundledUnitsFromIndex() {
        try (InputStream indexStream = dev.capsulearena.content.PrivateContentStreams.open(BUNDLED_UNIT_INDEX)) {
            if (indexStream == null) {
                LOGGER.error("Missing generated bundled unit index: {}", BUNDLED_UNIT_INDEX);
                return;
            }
            String indexJson = new String(indexStream.readAllBytes(), StandardCharsets.UTF_8);
            JsonObject index = JsonParser.parseString(indexJson).getAsJsonObject();
            if (!index.has("unitIds") || !index.get("unitIds").isJsonArray()) {
                LOGGER.error("Bundled unit index has no unitIds array: {}", BUNDLED_UNIT_INDEX);
                return;
            }
            for (JsonElement element : index.getAsJsonArray("unitIds")) {
                String unitId = element.getAsString();
                if (UNITS.containsKey(unitId)) {
                    continue;
                }
                String resourcePath = BUNDLED_UNIT_ROOT + unitId + ".json";
                try (InputStream unitStream = dev.capsulearena.content.PrivateContentStreams.open(resourcePath)) {
                    if (unitStream == null) {
                        LOGGER.error("Bundled unit index points to missing resource: {}", resourcePath);
                        continue;
                    }
                    String json = new String(unitStream.readAllBytes(), StandardCharsets.UTF_8);
                    UnitDefinition definition = UnitDefinition.fromJson(unitId, json);
                    if (definition != null) {
                        UNITS.put(unitId, definition);
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.error("Failed to load bundled unit index '{}': {}", BUNDLED_UNIT_INDEX, e.getMessage());
        }
    }

    private static Iterable<UnitEntry> listExternalUnits() {
        Map<String, UnitEntry> result = new HashMap<>();
        Path unitsDir = FMLPaths.GAMEDIR.get().resolve(EXTERNAL_ROOT_DIR).resolve(EXTERNAL_UNITS_DIR);
        if (!Files.isDirectory(unitsDir)) {
            return result.values();
        }

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(unitsDir, "*.json")) {
            for (Path path : stream) {
                String filename = path.getFileName().toString();
                int extension = filename.lastIndexOf('.');
                if (extension <= 0) {
                    continue;
                }
                String unitId = filename.substring(0, extension);
                try {
                    result.put(unitId, new UnitEntry(unitId, Files.readString(path, StandardCharsets.UTF_8)));
                } catch (IOException e) {
                    LOGGER.error("Failed to read external unit file: {}", path, e);
                }
            }
        } catch (IOException e) {
            LOGGER.error("Failed to list external units in: {}", unitsDir, e);
        }
        return result.values();
    }

    private record UnitEntry(String unitId, String json) {}
}
