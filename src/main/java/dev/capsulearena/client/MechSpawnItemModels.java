package dev.capsulearena.client;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ModelEvent;

/** Binds external head previews to existing mech items on every model reload. */
public final class MechSpawnItemModels {
    private static final String HEAD_MODEL_PATH = "item/mech_head_models/";
    private static final FileToIdConverter HEAD_MODELS =
            new FileToIdConverter("models/item/mech_head_models", ".json");

    private MechSpawnItemModels() {}

    public static void register(ModelEvent.RegisterAdditional event) {
        var resources = Minecraft.getInstance().getResourceManager();
        for (var path : HEAD_MODELS.listMatchingResourcesFromNamespace(resources, CapsuleArena.MODID).keySet()) {
            var id = ModelBakery.MODEL_LISTER.fileToId(path);
            event.register(ModelResourceLocation.standalone(id));
        }
    }

    public static void bind(ModelEvent.ModifyBakingResult event) {
        var models = event.getModels();
        var missing = models.get(ModelBakery.MISSING_MODEL_VARIANT);
        var itemIds = java.util.stream.Stream.concat(
                java.util.stream.Stream.of(ModItems.UNIT_SPAWNER.getId()),
                ModItems.PACKAGED_MECH_ITEMS.values().stream().map(item -> item.getId()));
        itemIds.forEach(itemId -> {
            var source = headModel(itemId);
            var head = models.get(source);
            if (head != null && head != missing) {
                models.put(ModelResourceLocation.inventory(itemId), head);
            }
        });
    }

    /** The same baked head sprite that the mech's inventory item uses. */
    public static TextureAtlasSprite headSprite(String unitId) {
        var manager = Minecraft.getInstance().getModelManager();
        var itemId = ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "mech_" + unitId);
        var head = manager.getModel(headModel(itemId));
        return head == manager.getMissingModel() ? null : head.getParticleIcon();
    }

    private static ModelResourceLocation headModel(ResourceLocation itemId) {
        return ModelResourceLocation.standalone(
                ResourceLocation.fromNamespaceAndPath(itemId.getNamespace(), HEAD_MODEL_PATH + itemId.getPath()));
    }
}
