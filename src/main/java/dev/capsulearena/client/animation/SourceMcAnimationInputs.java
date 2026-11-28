package dev.capsulearena.client.animation;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;
import java.util.Optional;

/** Minecraft resource view at the client boundary; CPU source inputs remain Minecraft-free. */
public final class SourceMcAnimationInputs {
    private static ResourceProvider previous;
    private static SourceAniCurveInputs.ByteResources adapted;
    private SourceMcAnimationInputs() { }
    public static synchronized SourceAniCurveInputs.ByteResources adapt(ResourceProvider provider){
        if(previous!=provider){previous=provider;adapted=key->{var resource=provider.getResource(ResourceLocation.parse(key));return resource.isEmpty()?Optional.empty():Optional.of(resource.get().open());};}
        return adapted;
    }
}
