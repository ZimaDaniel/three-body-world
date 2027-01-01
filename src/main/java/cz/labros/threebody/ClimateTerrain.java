package cz.labros.threebody;

import net.minecraft.block.BlockState;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/** Shared water and ice checks for the climate and CHAOS effects. */
public final class ClimateTerrain {
    private ClimateTerrain() {
    }

    public static boolean isWaterOrIce(BlockState state) {
        return state.getFluidState().isIn(FluidTags.WATER) || state.isIn(BlockTags.ICE);
    }

    /** The block itself or one of its six neighbors is water or ice. */
    public static boolean touchesWaterOrIce(BlockView world, BlockPos pos) {
        if (isWaterOrIce(world.getBlockState(pos))) {
            return true;
        }
        for (Direction direction : Direction.values()) {
            if (isWaterOrIce(world.getBlockState(pos.offset(direction)))) {
                return true;
            }
        }
        return false;
    }

    /** Unloaded terrain counts as water, so no chunk is loaded for the check. */
    public static boolean hasWaterOrIceNearby(World world, BlockPos center, int radius) {
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int x = center.getX() + dx;
                int z = center.getZ() + dz;
                if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                    return true;
                }
                for (int dy = -radius; dy <= 1; dy++) {
                    if (isWaterOrIce(world.getBlockState(pos.set(x, center.getY() + dy, z)))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Whether the first thing below the position is water or ice. */
    public static boolean isOverWaterOrIce(World world, double x, double y, double z) {
        BlockPos.Mutable pos = BlockPos.ofFloored(x, y + 0.1, z).mutableCopy();
        for (int depth = 0; depth < 24; depth++, pos.move(Direction.DOWN)) {
            BlockState state = world.getBlockState(pos);
            if (isWaterOrIce(state)) {
                return true;
            }
            if (!state.getCollisionShape(world, pos).isEmpty()) {
                return false;
            }
        }
        return false;
    }
}
