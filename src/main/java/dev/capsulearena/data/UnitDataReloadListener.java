package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.logging.LogUtils;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import dev.capsulearena.movement.SourceCustomMovementSkillRegistry;
import org.slf4j.Logger;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Reloads original unit definitions from the active server/common resource manager. */
public final class UnitDataReloadListener extends SimplePreparableReloadListener<Void> {

    private static final Logger LOGGER = LogUtils.getLogger();

    @Override
    protected Void prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
        return null;
    }

    @Override
    protected void apply(Void nothing, ResourceManager resourceManager, ProfilerFiller profiler) {
        UnitRegistry.loadFromResourceManager(resourceManager);
        reloadCustomMovementSkills(resourceManager);
        LOGGER.info("unit data reload complete: {} unit definitions", UnitRegistry.getUnitCount());
    }

    public static void reloadCustomMovementSkills(ResourceManager resourceManager) {
        var location = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                ContentIdentity.namespace(), (ContentIdentity.root()+"/custom-movement-skills.json"));
        try {
            // Content packs supply the engine tables; the resource pack copy is not consulted then.
            var resource = dev.capsulearena.content.ContentPacks.get() != null
                    ? java.util.Optional.<net.minecraft.server.packs.resources.Resource>empty()
                    : resourceManager.getResource(location);
            if (resource.isPresent()) {
                try (InputStream stream = resource.get().open()) {
                    SourceCustomMovementSkillRegistry.install(
                            new String(stream.readAllBytes(), StandardCharsets.UTF_8));
                    return;
                }
            }
            SourceCustomMovementSkillRegistry.installBundled();
        } catch (Exception exception) {
            LOGGER.error("Failed to reload source custom movement skills", exception);
        }
    }
}
