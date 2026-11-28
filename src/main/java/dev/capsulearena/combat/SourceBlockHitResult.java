package dev.capsulearena.combat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Block hit carrying the swept source cross-section contact manifold. */
public final class SourceBlockHitResult extends BlockHitResult {
    private final Vec3 sourceContactNormal;
    private final int sourceContactFaceCount;

    public SourceBlockHitResult(
            Vec3 location, Direction direction, BlockPos blockPos,
            boolean inside, Vec3 sourceContactNormal, int sourceContactFaceCount) {
        super(location, direction, blockPos, inside);
        this.sourceContactNormal = sourceContactNormal;
        this.sourceContactFaceCount = sourceContactFaceCount;
    }

    public Vec3 sourceContactNormal() { return sourceContactNormal; }
    public int sourceContactFaceCount() { return sourceContactFaceCount; }
}
