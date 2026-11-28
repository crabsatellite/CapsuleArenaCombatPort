package dev.capsulearena.movement;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Common-side ANI completion domain; never depends on a visible renderer. */
public final class SourceMovementAnimationTimeline {
    private static final Map<ResourceLocation, Integer> TERMINALS = new HashMap<>();
    private static ResourceManager resources;
    private SourceMovementAnimationTimeline() {}

    public static synchronized void bindResources(ResourceManager manager) {
        resources = manager;
        TERMINALS.clear();
    }

    public static synchronized int terminalFrame(ResourceLocation location) {
        if (location == null) throw new IllegalStateException("Movement action has no source ANI");
        Integer cached = TERMINALS.get(location);
        if (cached != null) return cached;
        try (InputStream stream = open(location)) {
            if (stream == null) throw new IllegalStateException("Missing movement ANI: " + location);
            int terminal = SourceMovementPhaseClock.terminalFrame(stream.readNBytes(13));
            TERMINALS.put(location, terminal);
            return terminal;
        } catch (IOException | IllegalArgumentException exception) {
            throw new IllegalStateException("Cannot resolve movement ANI: " + location, exception);
        }
    }

    private static InputStream open(ResourceLocation location) throws IOException {
        var packs = dev.capsulearena.content.ContentPacks.get();
        if (resources != null && (packs == null || !packs.providesClips())) {
            var resource = resources.getResource(location);
            if (resource.isPresent()) return resource.get().open();
        }
        // Dedicated-server data packs do not expose client assets. The same
        // bundled ANI bytes are nevertheless available in the mod classpath.
        return dev.capsulearena.content.PrivateContentStreams.open(
                "assets/" + location.getNamespace() + "/" + location.getPath());
    }
}
