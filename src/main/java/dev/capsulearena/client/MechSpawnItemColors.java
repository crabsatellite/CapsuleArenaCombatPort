package dev.capsulearena.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModItems;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.hud.SourceUnitCatalog;
import dev.capsulearena.item.MechSpawnItem;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Two spawn-egg tints sampled once per unit from the active content resources. */
public final class MechSpawnItemColors {
    private record Palette(int base, int accent) {}
    private static final Map<String, Palette> PALETTES = new HashMap<>();
    private static final Palette UNTINTED = new Palette(-1, -1);

    private MechSpawnItemColors() {}

    public static void register(RegisterColorHandlersEvent.Item event) {
        event.register(MechSpawnItemColors::getColor, ModItems.UNIT_SPAWNER.get());
        event.register(MechSpawnItemColors::getColor,
                ModItems.PACKAGED_MECH_ITEMS.values().stream().map(item -> item.get()).toArray(ItemLike[]::new));
    }

    static void clearCache() {
        PALETTES.clear();
    }

    private static int getColor(ItemStack stack, int layer) {
        if (layer != 0 && layer != 1) return -1;
        String unit = stack.getItem() instanceof MechSpawnItem item ? item.unitId() : UnitRegistry.DEFAULT_UNIT_ID;
        Palette palette = PALETTES.computeIfAbsent(unit, MechSpawnItemColors::load);
        return layer == 0 ? palette.base() : palette.accent();
    }

    private static Palette load(String unit) {
        var customIcon = ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "textures/item/mech_" + unit + ".png");
        if (Minecraft.getInstance().getResourceManager().getResource(customIcon).isPresent()) return UNTINTED;
        var definition = UnitRegistry.getUnit(unit);
        if (definition != null && definition.getTextureIds().length > 0) {
            Palette texture = sample(definition.getTextureLocation(), 0, 0, 1, 1);
            if (texture != null) return texture;
        }
        // Some models own their textures through material bindings. For those,
        // sample the catalogue's actual portrait rectangle, including its alpha mask.
        var catalog = SourceUnitCatalog.world();
        var entry = catalog.entry(Integer.parseInt(unit));
        if (entry != null) {
            var frame = catalog.library().sprite(entry.nonzeroNodeFlagSprite()).frames().getFirst();
            var texture = catalog.library().texture(frame.texturePath());
            if (texture != null) {
                Palette portrait = sample(ResourceLocation.parse(texture.resource()),
                        frame.u0(), frame.v0(), frame.u1(), frame.v1());
                if (portrait != null) return portrait;
            }
        }
        return UNTINTED;
    }

    private static Palette sample(ResourceLocation location, float u0, float v0, float u1, float v1) {
        var resource = Minecraft.getInstance().getResourceManager().getResource(location);
        if (resource.isEmpty()) return null;
        try (var stream = resource.get().open(); var image = NativeImage.read(stream)) {
            int x0 = Math.clamp(Math.round(Math.min(u0, u1) * image.getWidth()), 0, image.getWidth());
            int x1 = Math.clamp(Math.round(Math.max(u0, u1) * image.getWidth()), 0, image.getWidth());
            int y0 = Math.clamp(Math.round(Math.min(v0, v1) * image.getHeight()), 0, image.getHeight());
            int y1 = Math.clamp(Math.round(Math.max(v0, v1) * image.getHeight()), 0, image.getHeight());
            int step = Math.max(1, Math.max(x1 - x0, y1 - y0) / 64);
            int[] counts = new int[4096];
            for (int y = y0; y < y1; y += step) {
                for (int x = x0; x < x1; x += step) {
                    int abgr = image.getPixelRGBA(x, y);
                    if ((abgr >>> 24) < 128) continue;
                    int red = abgr >>> 4 & 15;
                    int green = abgr >>> 12 & 15;
                    int blue = abgr >>> 20 & 15;
                    counts[red << 8 | green << 4 | blue]++;
                }
            }
            return palette(counts);
        } catch (IOException error) {
            CapsuleArena.LOGGER.warn("Could not sample mech item texture {}", location, error);
            return null;
        }
    }

    private static Palette palette(int[] counts) {
        int base = 0;
        for (int bin = 1; bin < counts.length; bin++) {
            if (counts[bin] > counts[base]) base = bin;
        }
        if (counts[base] == 0) return null;
        int accent = base;
        int bestScore = 0;
        for (int bin = 0; bin < counts.length; bin++) {
            int difference = Math.abs((base >>> 8) - (bin >>> 8))
                    + Math.abs((base >>> 4 & 15) - (bin >>> 4 & 15)) + Math.abs((base & 15) - (bin & 15));
            int score = difference >= 7 ? counts[bin] * difference : 0;
            if (score > bestScore) {
                bestScore = score;
                accent = bin;
            }
        }
        int baseColor = expand(base);
        int accentColor = accent == base ? ((baseColor & 0xfefefe) >>> 1) : expand(accent);
        return new Palette(0xff000000 | baseColor, 0xff000000 | accentColor);
    }

    private static int expand(int bin) {
        return ((bin >>> 8) * 17) << 16 | ((bin >>> 4 & 15) * 17) << 8 | (bin & 15) * 17;
    }
}
