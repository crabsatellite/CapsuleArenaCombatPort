package dev.capsulearena.mixin;

import net.minecraft.gametest.framework.StructureGridSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Physical isolation of long-range GameTests; never changes gameplay target filtering. */
@Mixin(StructureGridSpawner.class)
public abstract class GameTestSpacingMixin {
    @ModifyConstant(method="spawnStructure",constant=@Constant(intValue=5))
    private int capsulearena$columnSpacing(int vanilla) {
        return Boolean.getBoolean("capsulearena.tests.isolatedWorld")?1024:vanilla;
    }
    @ModifyConstant(method="spawnStructure",constant=@Constant(intValue=6))
    private int capsulearena$rowSpacing(int vanilla) {
        return Boolean.getBoolean("capsulearena.tests.isolatedWorld")?1024:vanilla;
    }
}
