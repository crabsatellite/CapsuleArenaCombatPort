package dev.capsulearena;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import dev.capsulearena.item.MechSpawnItem;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Deferred registration of all items for Capsule Arena.
 */
public final class ModItems {

    public static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(CapsuleArena.MODID);

    /** Craftable consumable; G opens the source-styled, full packaged-unit catalog. */
    public static final DeferredItem<Item> MECH_ASSEMBLY_KIT =
            ITEMS.registerSimpleItem("mech_assembly_kit", new Item.Properties());

    /**
     * Spawn egg that summons the unit entity (default unit 10001).
     * Primary color: white (unit 10001 body), Secondary color: blue (unit 10001 accent).
     */
    public static final DeferredItem<SpawnEggItem> UNIT_SPAWNER =
            ITEMS.register("unit_spawner", () ->
                    new SpawnEggItem(
                            ModEntities.UNIT_ENTITY.get(),
                            0xE8E8E8, // primary: white (unit 10001 body panels)
                            0x2244AA, // secondary: blue (unit 10001 trim)
                            new Item.Properties()
                    )
            );

    private record PackagedItems(Map<String, DeferredItem<MechSpawnItem>> items, Set<String> initialForms) {}
    private static final PackagedItems PACKAGED = registerPackagedMechItems();

    /** A registered item for each packaged world-catalog unit. */
    public static final Map<String, DeferredItem<MechSpawnItem>> PACKAGED_MECH_ITEMS =
            PACKAGED.items();

    public static Set<String> catalogInitialForms() {
        return PACKAGED.initialForms();
    }

    private static PackagedItems registerPackagedMechItems() {
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(
                ("/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/world-catalog.json"))) {
            if (stream == null) throw new IllegalStateException("missing full world catalog");
            var root = JsonParser.parseReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var result = new LinkedHashMap<String, DeferredItem<MechSpawnItem>>();
            var initialForms = new HashSet<String>();
            var roomOnly=dev.capsulearena.battle.SourceRoomUnitBanks.roomOnlyUnitIds();
            for (var element : root.getAsJsonArray("entries")) {
                var entry = element.getAsJsonObject();
                String unitId = Integer.toString(entry.get("unitId").getAsInt());
                if (roomOnly.contains(unitId)) throw new IllegalStateException("room-only unit appears in the world catalogue "+unitId);
                if (entry.has("catalogEnabledByte5") && entry.get("catalogEnabledByte5").getAsInt() != 0) {
                    initialForms.add(unitId);
                }
                String registryName = "mech_" + unitId;
                String displayName = entry.has("displayedName")
                        ? entry.get("displayedName").getAsString() : entry.get("name").getAsString();
                if (result.put(unitId, ITEMS.register(registryName,
                        () -> new MechSpawnItem(new Item.Properties(), unitId, displayName))) != null) {
                    throw new IllegalStateException("duplicate packaged unit item " + unitId);
                }
            }
            if (result.size() != root.get("entryCount").getAsInt()
                    || result.size() != dev.capsulearena.data.SourceUnitCount.worldCatalogCount()) {
                throw new IllegalStateException("packaged unit item count drift: " + result.size());
            }
            return new PackagedItems(java.util.Collections.unmodifiableMap(result), Set.copyOf(initialForms));
        } catch (Exception exception) {
            throw new IllegalStateException("failed to register packaged mech items", exception);
        }
    }

    private ModItems() {
        // no instances
    }
}
