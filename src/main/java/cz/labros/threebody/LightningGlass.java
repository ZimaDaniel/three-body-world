package cz.labros.threebody;

import net.minecraft.world.World;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LightningEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Any lightning striking sand fuses the hit block into glass. */
final class LightningGlass {
    private LightningGlass() {
    }

    static void onEntityLoad(Entity entity, ServerWorld world) {
        if (!(entity instanceof LightningEntity)
                || !World.OVERWORLD.equals(world.getRegistryKey())) {
            return;
        }
        BlockPos pos = BlockPos.ofFloored(entity.getX(), entity.getY() - 1.0E-6, entity.getZ());
        BlockState state = world.getBlockState(pos);
        if (state.isOf(Blocks.SAND) || state.isOf(Blocks.RED_SAND)) {
            world.setBlockState(pos, Blocks.GLASS.getDefaultState(), Block.NOTIFY_ALL);
        }
    }
}
