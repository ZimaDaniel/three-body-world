package cz.labros.threebody;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.TntBlock;
import net.minecraft.entity.TntEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

/** FIRESTORM heat sets off TNT that is not buried deep enough, one at a time. */
final class FirestormTntController {
    private static final int CHUNK_RADIUS = 3;
    /** This many solid blocks above keep TNT cool. */
    private static final int SHELTER_BLOCKS = 3;
    private static final double CHAIN_RADIUS = 16.0;

    private FirestormTntController() {
    }

    static void tick(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players,
            ClimateEra mechanics,
            long serverTick
    ) {
        if (mechanics != ClimateEra.FIRESTORM
                || serverTick % 20L != 0L
                || !ClimateMobController.isScorching(world)) {
            return;
        }
        for (ServerPlayerEntity player : players) {
            if (player.getEntityWorld() != world || player.isSpectator()) {
                continue;
            }
            BlockPos tnt = findExposedTnt(world, player.getBlockPos());
            // Returns false when the tntExplodes game rule is off.
            if (tnt != null && TntBlock.primeTnt(world, tnt)) {
                world.setBlockState(tnt, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            }
        }
    }

    /** Nearest exposed TNT that has no already lit TNT around it. */
    private static BlockPos findExposedTnt(ServerWorld world, BlockPos center) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int chunkX = (center.getX() >> 4) - CHUNK_RADIUS;
                chunkX <= (center.getX() >> 4) + CHUNK_RADIUS; chunkX++) {
            for (int chunkZ = (center.getZ() >> 4) - CHUNK_RADIUS;
                    chunkZ <= (center.getZ() >> 4) + CHUNK_RADIUS; chunkZ++) {
                if (!world.isChunkLoaded(chunkX, chunkZ)) {
                    continue;
                }
                WorldChunk chunk = world.getChunk(chunkX, chunkZ);
                ChunkSection[] sections = chunk.getSectionArray();
                for (int index = 0; index < sections.length; index++) {
                    // The palette check skips practically every section at once.
                    if (!sections[index].hasAny(state -> state.isOf(Blocks.TNT))) {
                        continue;
                    }
                    int baseY = chunk.sectionIndexToCoord(index) << 4;
                    for (int cell = 0; cell < 4096; cell++) {
                        int x = cell & 15;
                        int z = (cell >> 4) & 15;
                        int y = cell >> 8;
                        if (!sections[index].getBlockState(x, y, z).isOf(Blocks.TNT)) {
                            continue;
                        }
                        BlockPos pos = new BlockPos(
                                (chunkX << 4) + x, baseY + y, (chunkZ << 4) + z);
                        double distance = pos.getSquaredDistance(center);
                        if (distance < bestDistance && isExposed(world, pos)
                                && world.getEntitiesByClass(
                                TntEntity.class,
                                new Box(pos).expand(CHAIN_RADIUS),
                                entity -> true).isEmpty()) {
                            best = pos;
                            bestDistance = distance;
                        }
                    }
                }
            }
        }
        return best;
    }

    private static boolean isExposed(ServerWorld world, BlockPos tnt) {
        int top = world.getTopY(Heightmap.Type.MOTION_BLOCKING, tnt.getX(), tnt.getZ());
        int cover = 0;
        BlockPos.Mutable pos = tnt.mutableCopy();
        for (int y = tnt.getY() + 1; y < top && cover < SHELTER_BLOCKS; y++) {
            pos.setY(y);
            if (world.getBlockState(pos).isSolidBlock(world, pos)) {
                cover++;
            }
        }
        return cover < SHELTER_BLOCKS;
    }
}
