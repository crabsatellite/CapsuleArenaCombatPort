package dev.capsulearena.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MultiPlayerGameMode.class)
public interface CarriedItemSynchronizer {
    @Invoker("ensureHasSentCarriedItem")
    void capsulearena$flushCarriedItem();
}
