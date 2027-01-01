package cz.labros.threebody;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;

/**
 * Thunderstorms in STABLE plant new saplings where a biome has lost its trees.
 * The distance to living trees keeps the density natural, so repeated storms
 * do not turn open land into forest.
 */
final class ForestRegrowth {
    /** Sampled surface columns per planting attempt. */
    private static final int ATTEMPT_ONE_IN = 100;
    private static final int SPARSE_ONE_IN = 20;
    private static final int TRUNK_HEIGHT = 3;
    private static final int CROWN_TOP = 8;
    private static final int CROWN_RADIUS = 2;

    private ForestRegrowth() {
    }

    /** Called for sampled surface columns in STABLE. */
    static void tryPlant(ServerWorld world, BlockPos surface, Random random) {
        if (!world.isThundering() || random.nextInt(ATTEMPT_ONE_IN) != 0) {
            return;
        }
        BlockPos soil = isSmallPlant(world.getBlockState(surface))
                ? surface.down()
                : surface.toImmutable();
        if (!world.getBlockState(soil).isIn(BlockTags.DIRT)) {
            return;
        }
        BlockPos pos = soil.up();
        if (world.getPrecipitation(pos) == Biome.Precipitation.NONE) {
            return;
        }
        Planting planting = choose(world.getBiome(pos), random);
        if (planting == null
                || (planting.sparse && random.nextInt(SPARSE_ONE_IN) != 0)
                || !isAreaLoaded(world, pos, Math.max(planting.spacing, CROWN_RADIUS) + 1)) {
            return;
        }

        BlockState sapling = planting.sapling.getDefaultState();
        int width = planting.wide ? 2 : 1;
        for (int dx = 0; dx < width; dx++) {
            for (int dz = 0; dz < width; dz++) {
                BlockPos part = pos.add(dx, 0, dz);
                BlockState current = world.getBlockState(part);
                if (!(current.isAir() || isSmallPlant(current))
                        || !sapling.canPlaceAt(world, part)) {
                    return;
                }
            }
        }
        if (!hasRoomToGrow(world, pos, width)
                || hasTreeNearby(world, pos, planting.spacing)
                || ClimateEnvironmentController.nearFarmland(world, pos)
                || ClimateEnvironmentController.isProtectedByNearbyBed(world, pos)) {
            return;
        }
        for (int dx = 0; dx < width; dx++) {
            for (int dz = 0; dz < width; dz++) {
                world.setBlockState(pos.add(dx, 0, dz), sapling, Block.NOTIFY_ALL);
            }
        }
    }

    /** Free trunk column and free space for the crown, open to the sky. */
    private static boolean hasRoomToGrow(ServerWorld world, BlockPos pos, int width) {
        BlockPos.Mutable check = new BlockPos.Mutable();
        for (int y = 0; y <= CROWN_TOP; y++) {
            int margin = y < TRUNK_HEIGHT ? 0 : CROWN_RADIUS;
            for (int dx = -margin; dx < width + margin; dx++) {
                for (int dz = -margin; dz < width + margin; dz++) {
                    BlockState state = world.getBlockState(
                            check.set(pos.getX() + dx, pos.getY() + y, pos.getZ() + dz));
                    if (!state.isAir() && !isSmallPlant(state)) {
                        return false;
                    }
                }
            }
        }
        return world.isSkyVisible(pos);
    }

    /** Living trees and saplings count; bare burnt trunks do not. */
    private static boolean hasTreeNearby(ServerWorld world, BlockPos center, int radius) {
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int x = center.getX() + dx;
                int z = center.getZ() + dz;
                int top = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (world.getBlockState(pos.set(x, top, z)).isIn(BlockTags.SAPLINGS)) {
                    return true;
                }
                if (world.getBlockState(pos.set(x, top - 1, z)).isIn(BlockTags.LOGS)
                        && world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z) > top) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isAreaLoaded(ServerWorld world, BlockPos center, int radius) {
        for (int x = (center.getX() - radius) >> 4; x <= (center.getX() + radius) >> 4; x++) {
            for (int z = (center.getZ() - radius) >> 4; z <= (center.getZ() + radius) >> 4; z++) {
                if (!world.isChunkLoaded(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isSmallPlant(BlockState state) {
        return state.isOf(Blocks.SHORT_GRASS)
                || state.isOf(Blocks.FERN)
                || state.isOf(Blocks.SHORT_DRY_GRASS)
                || state.isOf(Blocks.DEAD_BUSH);
    }

    /** The tree that belongs to the biome, or null where none should appear. */
    private static Planting choose(RegistryEntry<Biome> biome, Random random) {
        if (biome.matchesKey(BiomeKeys.CHERRY_GROVE)) {
            return new Planting(Blocks.CHERRY_SAPLING, 6, false, false);
        }
        if (biome.matchesKey(BiomeKeys.MANGROVE_SWAMP)) {
            return new Planting(Blocks.MANGROVE_PROPAGULE, 4, false, false);
        }
        if (biome.matchesKey(BiomeKeys.DARK_FOREST)) {
            return new Planting(Blocks.DARK_OAK_SAPLING, 5, true, false);
        }
        if (biome.matchesKey(BiomeKeys.PALE_GARDEN)) {
            return new Planting(Blocks.PALE_OAK_SAPLING, 5, true, false);
        }
        if (biome.matchesKey(BiomeKeys.BIRCH_FOREST)
                || biome.matchesKey(BiomeKeys.OLD_GROWTH_BIRCH_FOREST)) {
            return new Planting(Blocks.BIRCH_SAPLING, 4, false, false);
        }
        if (biome.matchesKey(BiomeKeys.SPARSE_JUNGLE)) {
            return new Planting(Blocks.JUNGLE_SAPLING, 7, false, false);
        }
        if (biome.isIn(BiomeTags.IS_JUNGLE)) {
            return new Planting(Blocks.JUNGLE_SAPLING, 4, false, false);
        }
        if (biome.isIn(BiomeTags.IS_SAVANNA)) {
            return new Planting(Blocks.ACACIA_SAPLING, 6, false, false);
        }
        if (biome.isIn(BiomeTags.IS_TAIGA) || biome.matchesKey(BiomeKeys.GROVE)) {
            return new Planting(Blocks.SPRUCE_SAPLING, 4, false, false);
        }
        if (biome.matchesKey(BiomeKeys.WINDSWEPT_FOREST)) {
            return new Planting(
                    random.nextInt(3) == 0 ? Blocks.OAK_SAPLING : Blocks.SPRUCE_SAPLING,
                    5, false, false);
        }
        if (biome.matchesKey(BiomeKeys.SWAMP)) {
            return new Planting(Blocks.OAK_SAPLING, 6, false, false);
        }
        if (biome.isIn(BiomeTags.IS_FOREST)) {
            return new Planting(
                    random.nextInt(5) == 0 ? Blocks.BIRCH_SAPLING : Blocks.OAK_SAPLING,
                    4, false, false);
        }
        if (biome.matchesKey(BiomeKeys.PLAINS)
                || biome.matchesKey(BiomeKeys.SUNFLOWER_PLAINS)) {
            return new Planting(Blocks.OAK_SAPLING, 24, false, true);
        }
        if (biome.matchesKey(BiomeKeys.SNOWY_PLAINS)
                || biome.matchesKey(BiomeKeys.WINDSWEPT_HILLS)) {
            return new Planting(Blocks.SPRUCE_SAPLING, 24, false, true);
        }
        return null;
    }

    /**
     * @param spacing free distance to the next living tree
     * @param wide    the tree only grows from four saplings
     * @param sparse  open land with a few single trees
     */
    private record Planting(Block sapling, int spacing, boolean wide, boolean sparse) {
    }
}
