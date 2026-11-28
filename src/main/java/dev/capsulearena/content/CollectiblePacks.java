package dev.capsulearena.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.combat.SourceFormDeployment;
import dev.capsulearena.collectible.FigureItem;
import dev.capsulearena.collectible.FigurineEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Bootstrap registries from local collectible packs, preserving their declared identities. */
public final class CollectiblePacks {
    public static final String MANIFEST = "capsulearena-collectibles.json";
    private static List<Path> folders = List.of();
    private static final Map<ResourceLocation, FigureGroup> GROUPS = new LinkedHashMap<>();
    private static final Map<ResourceLocation, Disc> DISCS = new LinkedHashMap<>();
    private static final Set<ResourceLocation> ITEM_IDS = new LinkedHashSet<>();
    private static final Set<ResourceLocation> SOUNDS = new LinkedHashSet<>();
    private static String fingerprint = "";

    public record Figure(ResourceLocation item, int unit, String name, String rank, boolean ready,
                         AABB bounds, ResourceLocation mesh) {
        public double baseWidth() { return Math.min(.30, Math.max(.18, bounds.getXsize() * .65)); }
        public double baseDepth() { return Math.min(.26, Math.max(.16, bounds.getZsize() * .65)); }
        public AABB fullBounds() {
            return bounds.minmax(new AABB(-baseWidth() / 2, 0, -baseDepth() / 2,
                    baseWidth() / 2, .018, baseDepth() / 2));
        }
        public ResourceLocation baseTexture() {
            return ResourceLocation.fromNamespaceAndPath(mesh.getNamespace(), "textures/figures/base.png");
        }
    }

    public static final class FigureGroup {
        private final LinkedHashMap<Integer, Figure> figures = new LinkedHashMap<>();
        private EntityType<FigurineEntity> type;

        private FigureGroup() {}
        public EntityType<FigurineEntity> type() { return type; }
        public Figure get(int unit) { return figures.get(unit); }
        public int defaultUnit() { return figures.firstEntry().getKey(); }
    }

    private record Disc(ResourceLocation song, int stackSize, Rarity rarity, boolean foil) {}

    private CollectiblePacks() {}

    public static void register(IEventBus bus) {
        Path root = FMLPaths.GAMEDIR.get().resolve("capsulearena/collectibles");
        if (!Files.exists(root)) return;
        try (var children = Files.list(root)) {
            folders = children.filter(path -> Files.isRegularFile(path.resolve(MANIFEST))).sorted().toList();
            var digest = ContentCache.sha256();
            for (Path folder : folders) {
                try {
                    byte[] manifest = Files.readAllBytes(folder.resolve(MANIFEST));
                    read(folder, manifest);
                    digest.update(ContentCache.sha256().digest(manifest));
                } catch (Exception invalid) {
                    throw new IllegalStateException("Invalid collectible pack " + folder, invalid);
                }
            }
            if (!folders.isEmpty()) fingerprint = HexFormat.of().formatHex(digest.digest());
        } catch (IOException error) {
            throw new IllegalStateException("Could not enumerate collectible packs at " + root, error);
        }
        if (folders.isEmpty()) return;
        bus.addListener(CollectiblePacks::registerContent);
        bus.addListener(CollectiblePacks::registerResources);
    }

    private static void read(Path folder, byte[] manifest) {
        if (!Files.isRegularFile(folder.resolve("pack.mcmeta"))) throw new IllegalArgumentException("pack.mcmeta required");
        if (!folder.getFileName().toString().matches("[a-z0-9_-]+")) throw new IllegalArgumentException("invalid pack folder name");
        {
            var pack = JsonParser.parseString(new String(manifest, StandardCharsets.UTF_8)).getAsJsonObject();
            if (pack.get("schemaVersion").getAsInt() != 1) throw new IllegalArgumentException("unsupported schema version");
            JsonArray figures = pack.getAsJsonArray("figures");
            if (figures != null && !figures.isEmpty()) {
                var id = id(pack, "figureEntity");
                requireFreeNamespace(id);
                var group = new FigureGroup();
                for (var element : figures) {
                    var row = element.getAsJsonObject();
                    var item = itemId(row);
                    int unit = row.get("unit").getAsInt();
                    var bounds = row.getAsJsonObject("bounds");
                    Vec3 min = point(bounds.getAsJsonArray("min"));
                    Vec3 max = point(bounds.getAsJsonArray("max"));
                    if (unit <= 0 || min.x >= max.x || min.y >= max.y || min.z >= max.z) {
                        throw new IllegalArgumentException("invalid figure bounds or unit " + item);
                    }
                    var figure = new Figure(item, unit, row.get("name").getAsString(), row.get("rank").getAsString(),
                            row.get("ready").getAsBoolean(), new AABB(min, max), id(row, "mesh"));
                    if (group.figures.putIfAbsent(unit, figure) != null) throw new IllegalArgumentException("duplicate unit " + unit);
                }
                if (GROUPS.putIfAbsent(id, group) != null) throw new IllegalArgumentException("duplicate figure entity " + id);
            }
            JsonArray records = pack.getAsJsonArray("records");
            if (records == null) return;
            for (var element : records) {
                var row = element.getAsJsonObject();
                var item = itemId(row);
                var song = row.has("song") ? id(row, "song") : null;
                if (song != null && !Files.isRegularFile(folder.resolve("data").resolve(song.getNamespace())
                        .resolve("jukebox_song").resolve(song.getPath() + ".json"))) {
                    throw new IllegalArgumentException("missing jukebox song " + song);
                }
                if (row.has("sound")) {
                    var sound = id(row, "sound");
                    requireFreeNamespace(sound);
                    SOUNDS.add(sound);
                }
                int stackSize = row.has("stackSize") ? row.get("stackSize").getAsInt() : 1;
                if (stackSize < 1 || stackSize > 99) throw new IllegalArgumentException("invalid stack size for " + item);
                var rarity = row.has("rarity")
                        ? Rarity.valueOf(row.get("rarity").getAsString().toUpperCase(Locale.ROOT)) : Rarity.COMMON;
                DISCS.put(item, new Disc(song, stackSize, rarity, row.has("foil") && row.get("foil").getAsBoolean()));
            }
        }
    }

    private static Vec3 point(JsonArray array) {
        if (array.size() != 3) throw new IllegalArgumentException("expected three bounds coordinates");
        var vector = new Vec3(array.get(0).getAsDouble(), array.get(1).getAsDouble(), array.get(2).getAsDouble());
        if (!Double.isFinite(vector.x) || !Double.isFinite(vector.y) || !Double.isFinite(vector.z))
            throw new IllegalArgumentException("non-finite figure bounds");
        return vector;
    }

    private static ResourceLocation itemId(JsonObject row) {
        var id = id(row, "id");
        requireFreeNamespace(id);
        if (!ITEM_IDS.add(id)) throw new IllegalArgumentException("duplicate collectible item " + id);
        return id;
    }

    private static ResourceLocation id(JsonObject row, String key) {
        String text = row.get(key).getAsString();
        if (!text.contains(":")) throw new IllegalArgumentException("explicit namespace required for " + key);
        var id = ResourceLocation.parse(text);
        for (String part : id.getPath().split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) throw new IllegalArgumentException("invalid resource path " + id);
        }
        return id;
    }

    private static void requireFreeNamespace(ResourceLocation id) {
        String namespace = id.getNamespace();
        if (!namespace.equals("capsulearena") && ModList.get().isLoaded(namespace)
                || namespace.equals("minecraft") || namespace.equals("neoforge")) {
            throw new IllegalArgumentException("collectible ID conflicts with an installed mod: " + id);
        }
    }

    private static void registerContent(RegisterEvent event) {
        if (event.getRegistryKey().equals(Registries.ENTITY_TYPE)) {
            GROUPS.forEach((id, group) -> event.register(Registries.ENTITY_TYPE, id, () -> {
                group.type = EntityType.Builder.<FigurineEntity>of(
                                (type, level) -> new FigurineEntity(type, level, group), MobCategory.MISC)
                        .sized(.4f, .35f).clientTrackingRange(8).updateInterval(10).build(id.toString());
                return group.type;
            }));
        } else if (event.getRegistryKey().equals(Registries.ITEM)) {
            for (var group : GROUPS.values()) {
                for (var figure : group.figures.values()) {
                    event.register(Registries.ITEM, figure.item(), () -> new FigureItem(group, figure));
                }
            }
            DISCS.forEach((id, disc) -> event.register(Registries.ITEM, id, () -> {
                var properties = new Item.Properties().stacksTo(disc.stackSize()).rarity(disc.rarity());
                if (disc.song() != null) properties.jukeboxPlayable(ResourceKey.create(Registries.JUKEBOX_SONG, disc.song()));
                if (disc.foil()) properties.component(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                return new Item(properties);
            }));
        } else if (event.getRegistryKey().equals(Registries.SOUND_EVENT)) {
            for (var sound : SOUNDS) event.register(Registries.SOUND_EVENT, sound, () -> SoundEvent.createVariableRangeEvent(sound));
        }
    }

    private static void registerResources(AddPackFindersEvent event) {
        for (Path folder : folders) {
            OriginalContentPacks.add(event, "capsulearena/collectibles/" + folder.getFileName(),
                    Component.literal(folder.getFileName().toString()), folder);
        }
    }

    public static List<FigureGroup> figureGroups() { return List.copyOf(GROUPS.values()); }
    public static String fingerprint() { return fingerprint; }

    public static List<Item> figureItems() {
        var items = new ArrayList<Item>();
        for (var group : GROUPS.values()) {
            for (var figure : group.figures.values()) items.add(BuiltInRegistries.ITEM.get(figure.item()));
        }
        return items;
    }

    public static void forEachCreativeItem(Consumer<Item> accept) {
        for (Item item : figureItems()) {
            if (item instanceof FigureItem figure && !SourceFormDeployment.alternateAtDeployment(Integer.toString(figure.figure().unit())))
                accept.accept(item);
        }
        DISCS.forEach((id, disc) -> {
            if (disc.song() != null) accept.accept(BuiltInRegistries.ITEM.get(id));
        });
    }
}
