package dev.capsulearena.mixin;

import net.minecraft.gametest.framework.StructureUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sparse dedicated test arenas replace the vanilla invisible 16-block cages. */
@Mixin(StructureUtils.class)
public abstract class GameTestEnclosureMixin {
    @Inject(method="encaseStructure",at=@At("HEAD"),cancellable=true)
    private static void capsulearena$openDedicatedArena(AABB bounds,ServerLevel level,boolean roof,CallbackInfo ci) {
        if(Boolean.getBoolean("capsulearena.tests.isolatedWorld"))ci.cancel();
    }
}
