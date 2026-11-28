package dev.capsulearena.mixin;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(KeyMapping.class)
public interface PilotKeyMappingClicks {
    @Accessor("clickCount")
    int capsulearena$getQueuedClickCount();
}
