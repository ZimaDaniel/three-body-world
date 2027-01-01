package cz.labros.threebody;

import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.FallingBlockEntity;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.block.LeveledCauldronBlock;
import net.minecraft.block.CropBlock;
import net.minecraft.block.SnowBlock;
import net.minecraft.block.SnowyBlock;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.WorldChunk;

/**
 * Server-authoritative environmental block effects.
 *
 * Handles exposed water freezing, ice transformations, crop damage and snow removal.
 * A bounded server-side sampler visits only already-loaded surface columns and
 * supplements vanilla snow accumulation without modifying chunk random-tick flags.
 */
public final class ClimateEnvironmentController {
    private static final int ENVIRONMENT_INTERVAL_TICKS = 20;
    private static final int BASE_SURFACE_SAMPLES_PER_SECOND = 256;
    private static final int BASE_SURFACE_SAMPLE_RADIUS = 32;
    private static final int MAX_SURFACE_SAMPLES_PER_TICK = 128;
    // Ice and snow pass for loaded terrain beyond the full climate sampler.
    private static final int DISTANT_SAMPLES_PER_TICK = 96;
    private static final int DISTANT_SAMPLES_ALL_PLAYERS = 288;
    private static final int MAX_DISTANT_CHUNKS = 12;
    private static final int WEATHER_REFRESH_TICKS = 100;
    // A sample also changes its neighbors: 1 means a 3x3 patch.
    private static final int PATCH_RADIUS = 1;
    private static final int THAW_DEPTH = 12;
    /** Three to six minutes. */
    private static final int STORM_MIN_TICKS = 3_600;
    /** In HEAT an ice spikes column loses one layer or block this rarely per sweep. */
    private static final int SPIKES_HEAT_ONE_IN = 4;
    private static final int MAX_CHANGED_BLOCKS_PER_TICK = 192;
    private static final int SWEEP_MAX_CHUNKS_PER_TICK = 3;
    private static final int SWEEP_ICE_BUDGET = 1024;
    private static final Map<java.util.UUID, Integer> SWEEP_POSITIONS = new HashMap<>();
    private static int sweepRadius = -1;
    private static int[][] sweepOrder;
    private static long budgetTick = Long.MIN_VALUE;
    private static int blockBudget;
    private static final int CROP_COLUMN_SCAN_DEPTH = 32;
    private static final int MAX_EVAPORATION_POOL = 64;
    private static final int MAX_POOL_SEARCHES_PER_TICK = 4;
    /** FIRESTORM: sampled running water per search for its source block. */
    private static final int SPRING_ONE_IN = 4;
    private static final int MAX_SPRING_SEARCHES_PER_TICK = 8;
    private static final int MAX_SPRING_DISTANCE = 32;
    /** Widest gap in a water surface that STABLE closes again. */
    private static final int MAX_SURFACE_GAP = 48;
    private static final int FIRESTORM_MAX_NEW_FIRES_PER_SECOND = 2;
    private static final int FIRESTORM_BED_PROTECTION_RADIUS = 16;
    // The surface sampler examines only a bounded number of columns per second.
    // These rates keep ignition observable at low view distances while preserving
    // a substantially rarer ignition rate for player-built wood and wool.
    private static final int FIRESTORM_NATURAL_VEGETATION_CHANCE = 4_000;
    private static final int FIRESTORM_WOOD_WOOL_CHANCE = 40_000;
    private static final Set<Long> LARGE_POOL_CACHE = new HashSet<>();
    private static long fireBudgetWindow = Long.MIN_VALUE;
    private static int newFiresThisWindow;

    private static final int FORCED_SNOW_WEATHER_DURATION_TICKS = 1_200;
    private static final long DEEP_FREEZE_SNOW_COOLDOWN_TICKS = 100L;
    private static final long COLD_SNOW_COOLDOWN_TICKS = 400L;
    private static final Map<Long, Long> LAST_SNOW_ACCUMULATION = new HashMap<>();

    private static ServerWorld activeWorld;
    private static ClimateEra activeEra = ClimateEra.STABLE;

    private ClimateEnvironmentController() {
    }

    static void tick(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players,
            ClimateEra era,
            long serverTick,
            int serverViewDistanceChunks
    ) {
        if (activeWorld != world) {
            if (activeWorld != null && isSnowEra(activeEra)) {
                clearWeather(activeWorld);
            }
            activeWorld = world;
            activeEra = ClimateEra.STABLE;
            resetFireBudget();
        }

        // Great heat is followed by a storm, after FIRESTORM even if a cold era, a
        // cold CHAOS phase or a server restart came in between.
        boolean startStorm = era == ClimateEra.STABLE
                && (activeEra == ClimateEra.HEAT || ClimateStorm.isDue(world));
        if (activeEra != era) {
            if (!isSnowEra(era) && isSnowEra(activeEra)) {
                clearWeather(world);
            }
            if (era == ClimateEra.FIRESTORM) {
                ClimateStorm.setDue(world, true);
            }
            if (era != ClimateEra.FIRESTORM) {
                resetFireBudget();
            }
            activeEra = era;
            LARGE_POOL_CACHE.clear();
            // A new era starts thawing next to the players again.
            SWEEP_POSITIONS.clear();
        }
        if (startStorm) {
            ClimateStorm.setDue(world, false);
            int duration = STORM_MIN_TICKS + world.getRandom().nextInt(STORM_MIN_TICKS);
            world.setWeather(0, duration, true, true);
        }

        if (era == ClimateEra.FIRESTORM) {
            long currentFireWindow = serverTick / 20L;
            if (fireBudgetWindow != currentFireWindow) {
                fireBudgetWindow = currentFireWindow;
                newFiresThisWindow = 0;
            }
        }

        maintainSnowWeather(world, era, serverTick);
        maintainHeatWeather(world, era, serverTick);
        if (serverTick % 6_000L == 0L) {
            Iterator<Map.Entry<Long, Long>> iterator = LAST_SNOW_ACCUMULATION.entrySet().iterator();
            while (iterator.hasNext()) {
                if (serverTick - iterator.next().getValue() > 12_000L) {
                    iterator.remove();
                }
            }
        }

        int viewDistance = Math.max(2, Math.min(8, serverViewDistanceChunks));
        int sampleRadius = viewDistance * 16;
        int samplesPerSecond = (int) Math.ceil(
                BASE_SURFACE_SAMPLES_PER_SECOND
                        * Math.pow((double) sampleRadius / BASE_SURFACE_SAMPLE_RADIUS, 2.0)
        );
        int samplesPerTick = Math.min(
                MAX_SURFACE_SAMPLES_PER_TICK,
                Math.max(1, (samplesPerSecond + ENVIRONMENT_INTERVAL_TICKS - 1)
                        / ENVIRONMENT_INTERVAL_TICKS)
        );

        Random random = world.getRandom();
        for (ServerPlayerEntity player : players) {
            if (player.getEntityWorld() != world || player.isSpectator()) {
                continue;
            }

            for (int attempt = 0; attempt < samplesPerTick; attempt++) {
                int x = player.getBlockX()
                        + random.nextInt(sampleRadius * 2 + 1) - sampleRadius;
                int z = player.getBlockZ()
                        + random.nextInt(sampleRadius * 2 + 1) - sampleRadius;
                processSurfaceColumn(world, x, z, era, random, serverTick);
            }

            // In hot eras the sweep below already thaws the whole view distance.
            if (era != ClimateEra.HEAT && era != ClimateEra.FIRESTORM) {
                processDistantColumns(world, player, sampleRadius,
                        serverViewDistanceChunks, era, random, serverTick);
            }
        }

        if (era == ClimateEra.HEAT || era == ClimateEra.FIRESTORM) {
            sweepThaw(world, players, era, serverViewDistanceChunks, random, serverTick);
        }
    }

    private static boolean isThawEra(ClimateEra era) {
        return era == ClimateEra.STABLE
                || era == ClimateEra.HEAT
                || era == ClimateEra.FIRESTORM;
    }

    /**
     * In hot eras all snow and ice must be gone within a minute, which random
     * sampling cannot promise. Every chunk around a player is visited in turn,
     * nearest first: up to 12 chunks of view distance take about half a minute.
     */
    private static void sweepThaw(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players,
            ClimateEra era,
            int viewDistanceChunks,
            Random random,
            long serverTick
    ) {
        int radius = Math.max(2, Math.min(MAX_DISTANT_CHUNKS, viewDistanceChunks));
        if (radius != sweepRadius) {
            sweepRadius = radius;
            sweepOrder = buildSweepOrder(radius);
        }
        budgetTick = serverTick;
        blockBudget = SWEEP_ICE_BUDGET;

        List<ServerPlayerEntity> sweepers = new ArrayList<>();
        for (ServerPlayerEntity player : players) {
            if (player.getEntityWorld() == world && !player.isSpectator()) {
                sweepers.add(player);
            }
        }

        // The first player rotates, so that with more players than chunks per
        // tick nobody is left out.
        int count = Math.min(SWEEP_MAX_CHUNKS_PER_TICK, sweepers.size());
        for (int turn = 0; turn < count; turn++) {
            ServerPlayerEntity player = sweepers.get(
                    (int) Math.floorMod(serverTick + turn, (long) sweepers.size()));
            int index = SWEEP_POSITIONS.getOrDefault(player.getUuid(), 0) % sweepOrder.length;
            SWEEP_POSITIONS.put(player.getUuid(), index + 1);

            int chunkX = (player.getBlockX() >> 4) + sweepOrder[index][0];
            int chunkZ = (player.getBlockZ() >> 4) + sweepOrder[index][1];
            if (!world.isChunkLoaded(chunkX, chunkZ)) {
                continue;
            }
            for (int x = chunkX << 4; x < (chunkX << 4) + 16; x++) {
                for (int z = chunkZ << 4; z < (chunkZ << 4) + 16; z++) {
                    sweepColumn(world, x, z, era, random);
                }
            }
        }
    }

    private static void sweepColumn(
            ServerWorld world,
            int x,
            int z,
            ClimateEra era,
            Random random
    ) {
        BlockPos.Mutable pos = new BlockPos.Mutable(
                x, world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z), z);
        if (isIceSpikes(world, pos)) {
            sublimateSpikes(world, pos, era, random);
            return;
        }
        BlockState state = world.getBlockState(pos);
        // A single snow layer sits at the top position, everything else below it.
        if (state.isAir()) {
            pos.move(Direction.DOWN);
            state = world.getBlockState(pos);
        }
        while ((state.isOf(Blocks.SNOW) || state.isOf(Blocks.SNOW_BLOCK))
                && pos.getY() > world.getBottomY()) {
            sublimateSnow(world, pos);
            pos.move(Direction.DOWN);
            state = world.getBlockState(pos);
        }
        if (isIceBlock(state) || state.isOf(Blocks.WATER)) {
            thawColumn(world, x, pos.getY(), z, era, random);
        }
        changeCauldron(world, pos, state, era);
    }

    private static int[][] buildSweepOrder(int radius) {
        java.util.List<int[]> offsets = new java.util.ArrayList<>();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                offsets.add(new int[]{x, z});
            }
        }
        offsets.sort(java.util.Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
        return offsets.toArray(new int[0][]);
    }

    /** Freezes or thaws between the sampler radius and the view distance. */
    private static void processDistantColumns(
            ServerWorld world,
            ServerPlayerEntity player,
            int innerRadius,
            int viewDistanceChunks,
            ClimateEra era,
            Random random,
            long serverTick
    ) {
        int outerRadius = Math.min(MAX_DISTANT_CHUNKS, viewDistanceChunks) * 16;
        if (outerRadius <= innerRadius) {
            return;
        }

        int playerCount = Math.max(1, world.getPlayers().size());
        int samples = Math.max(16, Math.min(DISTANT_SAMPLES_PER_TICK,
                DISTANT_SAMPLES_ALL_PLAYERS / playerCount));
        for (int attempt = 0; attempt < samples; attempt++) {
            int dx = random.nextInt(outerRadius * 2 + 1) - outerRadius;
            int dz = random.nextInt(outerRadius * 2 + 1) - outerRadius;
            if (Math.max(Math.abs(dx), Math.abs(dz)) <= innerRadius) {
                continue;
            }

            int x = player.getBlockX() + dx;
            int z = player.getBlockZ() + dz;
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }

            BlockPos.Mutable surface = new BlockPos.Mutable(
                    x, world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z), z);
            for (int depth = 0; depth < 5
                    && surface.getY() > world.getBottomY()
                    && world.getBlockState(surface).isAir(); depth++) {
                surface.move(Direction.DOWN);
            }

            BlockState state = world.getBlockState(surface);
            if (!world.isSkyVisible(surface.up())) {
                continue;
            }
            boolean snow = state.isOf(Blocks.SNOW) || state.isOf(Blocks.SNOW_BLOCK);
            if (isThawEra(era)) {
                if (snow) {
                    thawSnowPatch(world, surface, era, random, serverTick);
                } else if (isIceBlock(state) || state.isOf(Blocks.WATER)) {
                    thawPatch(world, surface, era, random, serverTick);
                } else if (era == ClimateEra.STABLE) {
                    ClimateSoil.recover(world, surface, random);
                }
            } else if (state.isOf(Blocks.WATER)) {
                freezePatch(world, surface, era, random, serverTick);
            } else if (!snow) {
                snowPatch(world, surface, era, random, serverTick);
            }
        }
    }

    private static boolean hasBlockBudget(long serverTick) {
        if (budgetTick != serverTick) {
            budgetTick = serverTick;
            blockBudget = MAX_CHANGED_BLOCKS_PER_TICK;
        }
        return blockBudget > 0;
    }

    private static void freezePatch(
            ServerWorld world,
            BlockPos surface,
            ClimateEra era,
            Random random,
            long serverTick
    ) {
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dx = -PATCH_RADIUS; dx <= PATCH_RADIUS; dx++) {
            for (int dz = -PATCH_RADIUS; dz <= PATCH_RADIUS; dz++) {
                pos.set(surface.getX() + dx, surface.getY(), surface.getZ() + dz);
                if (!hasBlockBudget(serverTick)
                        || !world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                    continue;
                }
                BlockState state = world.getBlockState(pos);
                if (state.isOf(Blocks.WATER)) {
                    handleExposedWater(world, pos, state, era, random, serverTick);
                    if (world.getBlockState(pos).isOf(Blocks.ICE)) {
                        blockBudget--;
                    }
                }
            }
        }
    }

    /**
     * First snow layer on distant ground. Vanilla snowfall does not reach
     * there, so layers do not stack.
     */
    private static void snowPatch(
            ServerWorld world,
            BlockPos surface,
            ClimateEra era,
            Random random,
            long serverTick
    ) {
        if (!world.isRaining()) {
            return;
        }
        for (int dx = -PATCH_RADIUS; dx <= PATCH_RADIUS; dx++) {
            for (int dz = -PATCH_RADIUS; dz <= PATCH_RADIUS; dz++) {
                int x = surface.getX() + dx;
                int z = surface.getZ() + dz;
                if (!hasBlockBudget(serverTick) || !world.isChunkLoaded(x >> 4, z >> 4)
                        || (era == ClimateEra.COLD && random.nextInt(4) != 0)) {
                    continue;
                }
                BlockPos snowPos = new BlockPos(
                        x, world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z), z);
                BlockPos supportPos = snowPos.down();
                BlockState support = world.getBlockState(supportPos);
                if (!world.getBlockState(snowPos).isAir()
                        || !world.isSkyVisible(snowPos)
                        || !support.getFluidState().isEmpty()
                        || !(support.isSideSolidFullSquare(world, supportPos, Direction.UP)
                        || support.isIn(BlockTags.LEAVES)
                        || isIceBlock(support))
                        || world.getPrecipitation(snowPos)
                        != net.minecraft.world.biome.Biome.Precipitation.SNOW) {
                    continue;
                }
                world.setBlockState(snowPos,
                        Blocks.SNOW.getDefaultState().with(SnowBlock.LAYERS, 1),
                        Block.NOTIFY_ALL);
                blockBudget--;
            }
        }
    }

    private static void thawSnowPatch(
            ServerWorld world,
            BlockPos surface,
            ClimateEra era,
            Random random,
            long serverTick
    ) {
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dx = -PATCH_RADIUS; dx <= PATCH_RADIUS; dx++) {
            for (int dz = -PATCH_RADIUS; dz <= PATCH_RADIUS; dz++) {
                int x = surface.getX() + dx;
                int z = surface.getZ() + dz;
                if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                    continue;
                }
                // Terrain around the sample may be one block higher or lower.
                for (int dy = 1; dy >= -1 && hasBlockBudget(serverTick); dy--) {
                    pos.set(x, surface.getY() + dy, z);
                    BlockState state = world.getBlockState(pos);
                    if (!state.isOf(Blocks.SNOW) && !state.isOf(Blocks.SNOW_BLOCK)) {
                        continue;
                    }
                    if (world.isSkyVisible(pos.up())
                            && !(era == ClimateEra.HEAT && isIceSpikes(world, pos))
                            && (era != ClimateEra.STABLE || !isNaturallyColdBiome(world, pos))) {
                        sublimateSnow(world, pos);
                        blockBudget--;
                        if (era == ClimateEra.STABLE) {
                            ClimateSoil.restore(world, pos.down(), random);
                        }
                    }
                    break;
                }
            }
        }
    }

    /**
     * Thaws the ice in a sampled column, including ice hidden under water, and
     * then the neighboring columns. Returns false if the column held no ice.
     */
    private static boolean thawPatch(
            ServerWorld world,
            BlockPos surface,
            ClimateEra era,
            Random random,
            long serverTick
    ) {
        hasBlockBudget(serverTick);
        if (!thawColumn(world, surface.getX(), surface.getY(), surface.getZ(), era, random)) {
            return false;
        }

        for (int dx = -PATCH_RADIUS; dx <= PATCH_RADIUS; dx++) {
            for (int dz = -PATCH_RADIUS; dz <= PATCH_RADIUS; dz++) {
                int x = surface.getX() + dx;
                int z = surface.getZ() + dz;
                if ((dx != 0 || dz != 0)
                        && world.isChunkLoaded(x >> 4, z >> 4)
                        && world.isSkyVisible(new BlockPos(x, surface.getY() + 2, z))) {
                    thawColumn(world, x, surface.getY() + 1, z, era, random);
                }
            }
        }
        return true;
    }

    /** Walks down through water and ice, melting from the top. */
    private static boolean thawColumn(
            ServerWorld world,
            int x,
            int topY,
            int z,
            ClimateEra era,
            Random random
    ) {
        BlockPos.Mutable pos = new BlockPos.Mutable(x, topY, z);
        // Ice spikes never melt; in hot eras the sweep sublimates them.
        if (isIceSpikes(world, pos)) {
            return false;
        }
        boolean thawed = false;
        for (int depth = 0; depth < THAW_DEPTH && blockBudget > 0
                && pos.getY() > world.getBottomY(); depth++, pos.move(Direction.DOWN)) {
            BlockState state = world.getBlockState(pos);
            if (isIceBlock(state)) {
                Block block = state.getBlock();
                if (era == ClimateEra.STABLE
                        && (isNaturallyColdBiome(world, pos)
                        || (block != Blocks.ICE && block != Blocks.FROSTED_ICE))) {
                    break;
                }
                if (world.getFluidState(pos.up()).isIn(FluidTags.WATER)) {
                    // Under water nothing sublimates, which would leave a hole.
                    world.setBlockState(pos, Blocks.WATER.getDefaultState(), Block.NOTIFY_ALL);
                } else {
                    thawIce(world, pos, block, random);
                }
                thawed = true;
                blockBudget--;
            } else if (!state.isOf(Blocks.WATER) && !(state.isAir() && depth < 2)) {
                break;
            }
        }
        return thawed;
    }

    /**
     * In the ice spikes biome ice and water vanish without ever turning into
     * running water. HEAT takes one layer or block now and then, FIRESTORM the
     * whole column. Terrain left without ice under it falls down.
     */
    private static void sublimateSpikes(
            ServerWorld world,
            BlockPos.Mutable pos,
            ClimateEra era,
            Random random
    ) {
        boolean slow = era == ClimateEra.HEAT;
        for (int depth = 0; depth < THAW_DEPTH + 1 && pos.getY() > world.getBottomY();
                depth++, pos.move(Direction.DOWN)) {
            BlockState state = world.getBlockState(pos);
            if (state.isOf(Blocks.WATER)) {
                // No neighbor updates, so that the water around stays put.
                sublimateSnow(world, pos);
                continue;
            }
            boolean layer = state.isOf(Blocks.SNOW);
            if (layer || state.isOf(Blocks.SNOW_BLOCK) || isIceBlock(state)) {
                if (slow && random.nextInt(SPIKES_HEAT_ONE_IN) != 0) {
                    return;
                }
                if (slow && (layer && state.get(SnowBlock.LAYERS) > 1
                        || state.isOf(Blocks.SNOW_BLOCK))) {
                    int layers = layer ? state.get(SnowBlock.LAYERS) : SnowBlock.MAX_LAYERS;
                    world.setBlockState(pos, Blocks.SNOW.getDefaultState()
                            .with(SnowBlock.LAYERS, layers - 1), Block.NOTIFY_LISTENERS);
                    return;
                }
                if (isIceBlock(state)) {
                    if (blockBudget <= 0) {
                        return;
                    }
                    blockBudget--;
                }
                boolean ice = isIceBlock(state);
                sublimateSnow(world, pos);
                if (ice) {
                    dropUnsupported(world, pos);
                }
                if (slow) {
                    return;
                }
                continue;
            }
            // Look below a stray block or an air gap only if ice or water follows.
            BlockState below = world.getBlockState(pos.down());
            if (!(state.isAir() && depth < 2)
                    && !isIceBlock(below) && !below.isOf(Blocks.WATER)) {
                return;
            }
        }
    }

    /** Lets natural blocks above a vanished one fall to the ground. */
    private static void dropUnsupported(ServerWorld world, BlockPos removed) {
        BlockPos.Mutable pos = removed.up().mutableCopy();
        for (int i = 0; i < 4; i++, pos.move(Direction.UP)) {
            BlockState state = world.getBlockState(pos);
            if (!(state.isOf(Blocks.MAGMA_BLOCK)
                    || state.isOf(Blocks.STONE)
                    || state.isOf(Blocks.ANDESITE)
                    || state.isOf(Blocks.DIORITE)
                    || state.isOf(Blocks.GRANITE)
                    || state.isOf(Blocks.DIRT)
                    || state.isOf(Blocks.COARSE_DIRT)
                    || state.isOf(Blocks.GRAVEL))) {
                return;
            }
            FallingBlockEntity.spawnFromBlock(world, pos.toImmutable(), state);
        }
    }

    private static boolean isIceSpikes(ServerWorld world, BlockPos pos) {
        return world.getBiome(pos).matchesKey(BiomeKeys.ICE_SPIKES);
    }

    private static void processSurfaceColumn(
            ServerWorld world,
            int x,
            int z,
            ClimateEra era,
            Random random,
            long serverTick
    ) {
        // Never load chunks as a side effect of climate processing.
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return;
        }

        int topY = world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z);

        // Mature crops and gourd fruit can sit below a roof and therefore never
        // appear in the surface-only part of this sampler. Inspect a bounded
        // vertical band so greenhouse lighting is evaluated consistently.
        if (era == ClimateEra.DEEP_FREEZE
                || era == ClimateEra.HEAT
                || era == ClimateEra.FIRESTORM
                || era == ClimateEra.CHAOS) {
            int cropScanBottom = Math.max(world.getBottomY(), topY - CROP_COLUMN_SCAN_DEPTH);
            BlockPos.Mutable cropPos = new BlockPos.Mutable(x, topY, z);
            // One chunk lookup for the whole column instead of one per block.
            WorldChunk chunk = world.getChunk(x >> 4, z >> 4);
            for (int y = topY; y >= cropScanBottom; y--) {
                cropPos.setY(y);
                BlockState cropState = chunk.getBlockState(cropPos);
                if (cropState.getBlock() instanceof CropBlock
                        || cropState.isOf(Blocks.PUMPKIN)
                        || cropState.isOf(Blocks.MELON)
                        || cropState.isOf(Blocks.SWEET_BERRY_BUSH)) {
                    ClimateEffects.handleSurfaceCropBlock(world, cropState, cropPos, random);
                }
            }
        }

        BlockPos.Mutable surface = new BlockPos.Mutable(x, topY, z);
        boolean foundSurface = false;

        // A short bounded descent handles heightmaps that omit thin snow layers.
        for (int depth = 0; depth < 5; depth++) {
            if (surface.getY() <= world.getBottomY()) {
                return;
            }
            if (!world.getBlockState(surface).isAir()) {
                foundSurface = true;
                break;
            }
            surface.move(Direction.DOWN);
        }

        if (!foundSurface) {
            return;
        }

        BlockState state = world.getBlockState(surface);
        if (!world.isSkyVisible(surface.up())) {
            return;
        }

        if (changeCauldron(world, surface, state, era)) {
            return;
        }

        if (isSnowEra(era)
                && world.isRaining()
                && world.getPrecipitation(surface.up()) == net.minecraft.world.biome.Biome.Precipitation.SNOW) {
            addSnowDuringPrecipitation(world, surface, era, random, serverTick);
        }

        if (isThawEra(era) && (isIceBlock(state) || state.isOf(Blocks.WATER))
                && thawPatch(world, surface, era, random, serverTick)) {
            return;
        }

        if (state.isOf(Blocks.WATER)) {
            if (era == ClimateEra.DEEP_FREEZE) {
                freezePatch(world, surface, era, random, serverTick);
            } else {
                handleExposedWater(world, surface, state, era, random, serverTick);
            }
            return;
        }

        if (isThawEra(era) && (state.isOf(Blocks.SNOW) || state.isOf(Blocks.SNOW_BLOCK))) {
            thawSnowPatch(world, surface, era, random, serverTick);
            return;
        }

        if (isIceBlock(state)) {
            handleExposedIce(world, surface, state, era, random);
            return;
        }

        if (state.isOf(Blocks.SNOW) || state.isOf(Blocks.SNOW_BLOCK)) {
            // Snowfall itself handles stacking; thawing happens above.
            return;
        }

        if (era == ClimateEra.STABLE) {
            ClimateSoil.recover(world, surface, random);
            ForestRegrowth.tryPlant(world, surface, random);
            return;
        }

        if (era == ClimateEra.FIRESTORM) {
            handleFirestormSoil(world, surface, state, random);
            handleFirestormIgnition(
                    world,
                    surface,
                    world.getBlockState(surface),
                    random
            );
        }
    }

    /**
     * Water in open cauldrons freezes to powder snow, thaws again and boils away
     * in FIRESTORM.
     *
     * @return true when the block is a filled cauldron
     */
    private static boolean changeCauldron(
            ServerWorld world,
            BlockPos pos,
            BlockState state,
            ClimateEra era
    ) {
        boolean water = state.isOf(Blocks.WATER_CAULDRON);
        if (!water && !state.isOf(Blocks.POWDER_SNOW_CAULDRON)) {
            return false;
        }
        if (era == ClimateEra.FIRESTORM) {
            world.setBlockState(pos, Blocks.CAULDRON.getDefaultState(), Block.NOTIFY_ALL);
        } else if (water == isSnowEra(era)) {
            Block filled = water ? Blocks.POWDER_SNOW_CAULDRON : Blocks.WATER_CAULDRON;
            world.setBlockState(pos, filled.getDefaultState().with(
                    LeveledCauldronBlock.LEVEL, state.get(LeveledCauldronBlock.LEVEL)),
                    Block.NOTIFY_ALL);
        }
        return true;
    }

    private static void handleFirestormSoil(
            ServerWorld world,
            BlockPos surfacePos,
            BlockState surfaceState,
            Random random
    ) {
        BlockPos soilPos = surfacePos;
        BlockState soilState = surfaceState;

        // Heightmap sampling can land on short grass, flowers, or another
        // non-solid surface plant. In that case inspect exactly one block below
        // so the exposed soil is still considered without scanning the column.
        if (!isFirestormSoil(soilState)) {
            soilPos = surfacePos.down();
            if (soilPos.getY() < world.getBottomY()) {
                return;
            }
            soilState = world.getBlockState(soilPos);
            if (!isFirestormSoil(soilState)) {
                return;
            }
        }

        if (!world.isSkyVisible(soilPos.up())) {
            return;
        }

        if (soilState.isOf(Blocks.GRASS_BLOCK) || soilState.isOf(Blocks.PODZOL)) {
            // Exposed fertile surface slowly dries into ordinary dirt.
            if (random.nextInt(8) == 0) {
                if (soilState.isOf(Blocks.PODZOL)) {
                    ClimateSoil.rememberPodzol(world, soilPos);
                }
                world.setBlockState(soilPos, Blocks.DIRT.getDefaultState(), Block.NOTIFY_ALL);
            }
            return;
        }

        if (soilState.isOf(Blocks.DIRT) && random.nextInt(96) == 0) {
            // Coarse dirt is uncommon; it is remembered so STABLE can restore it.
            ClimateSoil.rememberCoarse(world, soilPos);
            world.setBlockState(soilPos, Blocks.COARSE_DIRT.getDefaultState(), Block.NOTIFY_ALL);
        }
    }


    /**
     * Starts rare, server-authoritative FIRESTORM fires on exposed natural
     * vegetation and, much less often, on exposed wood or wool structures.
     * They need direct sunlight, so none start at night, not even in CHAOS.
     * Only the initial fire placement is budgeted; vanilla fire spread remains
     * unchanged and is intentionally outside this limit.
     */
    private static void handleFirestormIgnition(
            ServerWorld world,
            BlockPos surfacePos,
            BlockState surfaceState,
            Random random
    ) {
        if (newFiresThisWindow >= FIRESTORM_MAX_NEW_FIRES_PER_SECOND
                || !SunLight.isDirectSun(world)) {
            return;
        }

        BlockPos ignitionSourcePos = surfacePos;
        BlockState ignitionSourceState = surfaceState;
        boolean naturalVegetation = isNaturalFirestormVegetation(ignitionSourceState);

        // MOTION_BLOCKING heightmaps usually return the soil below short grass
        // and flowers. Inspect exactly one block above the sampled surface so
        // ordinary ground vegetation is not skipped by the sampler.
        if (!naturalVegetation) {
            BlockPos aboveSurface = surfacePos.up();
            BlockState aboveState = world.getBlockState(aboveSurface);
            if (isNaturalFirestormVegetation(aboveState)) {
                ignitionSourcePos = aboveSurface;
                ignitionSourceState = aboveState;
                naturalVegetation = true;
            }
        }

        boolean woodOrWool = !naturalVegetation && isFirestormWoodOrWool(ignitionSourceState);
        if (!naturalVegetation && !woodOrWool) {
            return;
        }

        int chance = naturalVegetation
                ? FIRESTORM_NATURAL_VEGETATION_CHANCE
                : FIRESTORM_WOOD_WOOL_CHANCE;
        if (random.nextInt(chance) != 0) {
            return;
        }

        BlockPos firePos = naturalVegetation ? ignitionSourcePos : ignitionSourcePos.up();
        if (!world.getBlockState(firePos).isAir()
                && !firePos.equals(ignitionSourcePos)) {
            return;
        }
        if (isProtectedByNearbyBed(world, firePos)) {
            return;
        }

        // Do not create a climate fire where vanilla fire spread is disabled
        // or the position is outside the world's active fire-spread range.
        // Otherwise the placed fire could remain indefinitely without ticking out.
        if (!world.canFireSpread(firePos)) {
            return;
        }

        BlockState fireState = Blocks.FIRE.getDefaultState();
        if (!fireState.canPlaceAt(world, firePos)) {
            return;
        }

        if (newFiresThisWindow >= FIRESTORM_MAX_NEW_FIRES_PER_SECOND) {
            return;
        }

        if (world.setBlockState(firePos, fireState, Block.NOTIFY_ALL)) {
            newFiresThisWindow++;
        }
    }

    private static boolean isNaturalFirestormVegetation(BlockState state) {
        return state.isIn(BlockTags.LEAVES)
                || state.isIn(BlockTags.FLOWERS)
                || state.isIn(BlockTags.SAPLINGS)
                || state.isOf(Blocks.SHORT_GRASS)
                || state.isOf(Blocks.TALL_GRASS)
                || state.isOf(Blocks.FERN)
                || state.isOf(Blocks.LARGE_FERN)
                || state.isOf(Blocks.DEAD_BUSH)
                || state.isOf(Blocks.SHORT_DRY_GRASS)
                || state.isOf(Blocks.TALL_DRY_GRASS)
                || state.isOf(Blocks.BUSH)
                || state.isOf(Blocks.VINE);
    }

    private static boolean isFirestormWoodOrWool(BlockState state) {
        return state.isIn(BlockTags.LOGS)
                || state.isIn(BlockTags.PLANKS)
                || state.isIn(BlockTags.WOODEN_SLABS)
                || state.isIn(BlockTags.WOODEN_STAIRS)
                || state.isIn(BlockTags.WOODEN_DOORS)
                || state.isIn(BlockTags.WOODEN_TRAPDOORS)
                || state.isIn(BlockTags.WOODEN_FENCES)
                || state.isIn(BlockTags.WOODEN_PRESSURE_PLATES)
                || state.isIn(BlockTags.WOODEN_BUTTONS)
                || state.isIn(BlockTags.WOOL)
                || state.isIn(BlockTags.WOOL_CARPETS);
    }

    /**
     * Checks a 16-block spherical radius for beds without loading any chunks.
     * Beds are block entities in this Minecraft version, so only the few block
     * entities of the nearby chunks have to be looked at.
     */
    static boolean isProtectedByNearbyBed(ServerWorld world, BlockPos center) {
        int radius = FIRESTORM_BED_PROTECTION_RADIUS;
        int radiusSquared = radius * radius;
        for (int chunkX = (center.getX() - radius) >> 4;
                chunkX <= (center.getX() + radius) >> 4; chunkX++) {
            for (int chunkZ = (center.getZ() - radius) >> 4;
                    chunkZ <= (center.getZ() + radius) >> 4; chunkZ++) {
                int dx = center.getX() - MathHelper.clamp(
                        center.getX(), chunkX << 4, (chunkX << 4) + 15);
                int dz = center.getZ() - MathHelper.clamp(
                        center.getZ(), chunkZ << 4, (chunkZ << 4) + 15);
                if (dx * dx + dz * dz > radiusSquared) {
                    continue;
                }
                if (!world.isChunkLoaded(chunkX, chunkZ)) {
                    // Unknown terrain is treated conservatively as protected;
                    // never load a chunk just to decide whether to ignite it.
                    return true;
                }
                WorldChunk chunk = world.getChunk(chunkX, chunkZ);
                for (BlockPos pos : chunk.getBlockEntityPositions()) {
                    if (pos.getSquaredDistance(center) <= radiusSquared
                            && chunk.getBlockState(pos).isIn(BlockTags.BEDS)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static void resetFireBudget() {
        fireBudgetWindow = Long.MIN_VALUE;
        newFiresThisWindow = 0;
    }

    private static boolean isFirestormSoil(BlockState state) {
        return state.isOf(Blocks.GRASS_BLOCK)
                || state.isOf(Blocks.PODZOL)
                || state.isOf(Blocks.DIRT);
    }

    private static void handleExposedWater(
            ServerWorld world,
            BlockPos pos,
            BlockState state,
            ClimateEra era,
            Random random,
            long serverTick
    ) {
        if (era == ClimateEra.STABLE) {
            closeSurfaceGap(world, pos, state, serverTick);
            return;
        }
        if (era == ClimateEra.HEAT || era == ClimateEra.FIRESTORM) {
            if (era == ClimateEra.FIRESTORM
                    && random.nextInt(SPRING_ONE_IN) == 0
                    && trySublimateSpring(world, pos, serverTick)) {
                return;
            }
            if (random.nextInt(16) == 0) {
                tryEvaporatePool(world, pos, era, serverTick);
            }
            return;
        }
        if (era != ClimateEra.DEEP_FREEZE && era != ClimateEra.COLD) {
            return;
        }

        // Only source water at the exposed surface freezes. This includes ocean
        // surfaces while leaving underwater currents and waterlogged blocks alone.
        if (!state.getFluidState().isStill()
                || !world.getBlockState(pos.up()).isAir()
                || !world.isSkyVisible(pos.up())) {
            return;
        }

        // DEEP_FREEZE freezes each sampled exposed source. COLD is deliberately slower.
        int freezeChance = era == ClimateEra.DEEP_FREEZE ? 1 : 8;
        if (random.nextInt(freezeChance) == 0) {
            world.setBlockState(pos, Blocks.ICE.getDefaultState(), Block.NOTIFY_ALL);
        }
    }

    /**
     * FIRESTORM: a single source block that feeds running water vanishes and the
     * stream dries up by itself. Sources next to other still water or ice stay.
     */
    private static boolean trySublimateSpring(
            ServerWorld world, BlockPos start, long serverTick) {
        if (springSearchTick != serverTick) {
            springSearchTick = serverTick;
            springSearches = 0;
        }
        if (!world.getFluidState(start).isStill()
                && ++springSearches > MAX_SPRING_SEARCHES_PER_TICK) {
            return false;
        }
        BlockPos source = findSpring(world, start);
        if (source == null) {
            return false;
        }

        boolean exposed = world.isSkyVisible(source.up());
        for (Direction direction : Direction.values()) {
            BlockPos next = source.offset(direction);
            if (!world.isChunkLoaded(next.getX() >> 4, next.getZ() >> 4)) {
                return false;
            }
            BlockState neighbor = world.getBlockState(next);
            FluidState fluid = neighbor.getFluidState();
            if (isIceBlock(neighbor) || (fluid.isIn(FluidTags.WATER) && fluid.isStill())) {
                return false;
            }
            // Springs in a cliff are open only to the side.
            exposed |= direction.getAxis().isHorizontal() && world.isSkyVisible(next.up());
        }
        if (!exposed || nearFarmland(world, source)) {
            return false;
        }
        return world.setBlockState(source, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
    }

    /** Follows running water upstream; null if no source block is reached. */
    private static BlockPos findSpring(ServerWorld world, BlockPos start) {
        BlockPos pos = start.toImmutable();
        for (int step = 0; step <= MAX_SPRING_DISTANCE; step++) {
            BlockState state = world.getBlockState(pos);
            if (!state.isOf(Blocks.WATER)) {
                return null;
            }
            FluidState fluid = state.getFluidState();
            if (fluid.isStill()) {
                return pos;
            }
            if (world.getFluidState(pos.up()).isIn(FluidTags.WATER)) {
                pos = pos.up();
                continue;
            }
            BlockPos upstream = null;
            int highest = fluid.getLevel();
            for (Direction direction : Direction.Type.HORIZONTAL) {
                BlockPos next = pos.offset(direction);
                if (!world.isChunkLoaded(next.getX() >> 4, next.getZ() >> 4)) {
                    return null;
                }
                FluidState nextFluid = world.getFluidState(next);
                if (nextFluid.isIn(FluidTags.WATER) && nextFluid.getLevel() > highest) {
                    highest = nextFluid.getLevel();
                    upstream = next;
                }
            }
            if (upstream == null) {
                return null;
            }
            pos = upstream;
        }
        return null;
    }

    /**
     * Running water never closes a straight gap in the top layer of a lake by
     * itself. STABLE refills one row between two opposite shores of still water;
     * from there vanilla water closes the rest.
     */
    private static void closeSurfaceGap(
            ServerWorld world, BlockPos start, BlockState state, long serverTick) {
        if (state.getFluidState().isStill() || !hasBlockBudget(serverTick)) {
            return;
        }
        for (Direction direction : new Direction[]{Direction.EAST, Direction.SOUTH}) {
            List<BlockPos> gap = new ArrayList<>();
            if (collectGap(world, start, direction, gap)
                    && collectGap(world, start.offset(direction.getOpposite()),
                    direction.getOpposite(), gap)) {
                for (BlockPos pos : gap) {
                    world.setBlockState(pos, Blocks.WATER.getDefaultState(), Block.NOTIFY_ALL);
                }
                blockBudget -= gap.size();
                return;
            }
        }
    }

    /** Collects the gap up to still water on the same level; false if there is none. */
    private static boolean collectGap(
            ServerWorld world, BlockPos start, Direction direction, List<BlockPos> gap) {
        BlockPos pos = start.toImmutable();
        while (gap.size() <= MAX_SURFACE_GAP) {
            if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                return false;
            }
            BlockState state = world.getBlockState(pos);
            boolean water = state.isOf(Blocks.WATER);
            if (water && state.getFluidState().isStill()) {
                return true;
            }
            FluidState below = world.getFluidState(pos.down());
            if (!(water || state.isAir()) || !below.isIn(FluidTags.WATER) || !below.isStill()) {
                return false;
            }
            gap.add(pos);
            pos = pos.offset(direction);
        }
        return false;
    }

    private static void tryEvaporatePool(
            ServerWorld world, BlockPos start, ClimateEra era, long serverTick) {
        if (world.getBiome(start).isIn(BiomeTags.IS_OCEAN)
                || world.getBiome(start).isIn(BiomeTags.IS_RIVER)) {
            return;
        }
        long key = start.asLong();
        if (LARGE_POOL_CACHE.contains(key)) {
            return;
        }
        if (poolSearchTick != serverTick) {
            poolSearchTick = serverTick;
            poolSearches = 0;
        }
        if (++poolSearches > MAX_POOL_SEARCHES_PER_TICK) {
            return;
        }

        java.util.LinkedHashSet<BlockPos> pool = new java.util.LinkedHashSet<>();
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        BlockPos immutableStart = start.toImmutable();
        pool.add(immutableStart);
        queue.add(immutableStart);

        while (!queue.isEmpty()) {
            BlockPos pos = queue.poll();
            if (!world.getFluidState(pos.down()).isEmpty()
                    || !world.isSkyVisible(pos.up())
                    || nearFarmland(world, pos)) {
                return;
            }
            for (Direction direction : Direction.Type.HORIZONTAL) {
                BlockPos next = pos.offset(direction);
                if (!world.isChunkLoaded(next.getX() >> 4, next.getZ() >> 4)) {
                    return;
                }
                if (world.getFluidState(next).isEmpty()) {
                    continue;
                }
                if (!world.getBlockState(next).isOf(Blocks.WATER)) {
                    return;
                }
                if (pool.add(next)) {
                    if (pool.size() > MAX_EVAPORATION_POOL) {
                        for (BlockPos member : pool) {
                            LARGE_POOL_CACHE.add(member.asLong());
                        }
                        return;
                    }
                    queue.add(next);
                }
            }
        }
        for (BlockPos member : pool) {
            world.setBlockState(member, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        }
    }

    private static long poolSearchTick = Long.MIN_VALUE;
    private static int poolSearches;
    private static long springSearchTick = Long.MIN_VALUE;
    private static int springSearches;

    /** Unloaded terrain counts as farmland, so no chunk is loaded for the check. */
    static boolean nearFarmland(ServerWorld world, BlockPos pos) {
        for (int x = (pos.getX() - 4) >> 4; x <= (pos.getX() + 4) >> 4; x++) {
            for (int z = (pos.getZ() - 4) >> 4; z <= (pos.getZ() + 4) >> 4; z++) {
                if (!world.isChunkLoaded(x, z)) {
                    return true;
                }
            }
        }
        for (BlockPos candidate : BlockPos.iterate(
                pos.add(-4, -1, -4), pos.add(4, 0, 4))) {
            if (world.getBlockState(candidate).isOf(Blocks.FARMLAND)) {
                return true;
            }
        }
        return false;
    }

    /** COLD only hardens frosted ice; hot and stable eras thaw through thawPatch(). */
    private static void handleExposedIce(
            ServerWorld world,
            BlockPos pos,
            BlockState state,
            ClimateEra era,
            Random random
    ) {
        if (era == ClimateEra.COLD
                && state.isOf(Blocks.FROSTED_ICE)
                && random.nextInt(4) == 0) {
            world.setBlockState(pos, Blocks.ICE.getDefaultState(), Block.NOTIFY_ALL);
        }
    }

    private static void thawIce(ServerWorld world, BlockPos pos, Block block, Random random) {
        BlockState below = world.getBlockState(pos.down());
        boolean contained = !below.isAir();
        int waterSides = 0;
        for (Direction dir : Direction.Type.HORIZONTAL) {
            BlockPos next = pos.offset(dir);
            if (!world.isChunkLoaded(next.getX() >> 4, next.getZ() >> 4)) {
                return;
            }
            BlockState neighbor = world.getBlockState(next);
            contained &= !neighbor.getFluidState().isEmpty()
                    || neighbor.isSideSolidFullSquare(world, next, dir.getOpposite());
            if (neighbor.isOf(Blocks.ICE) || neighbor.isOf(Blocks.FROSTED_ICE)
                    || (neighbor.getFluidState().isIn(FluidTags.WATER)
                    && neighbor.getFluidState().isStill())) {
                waterSides++;
            }
        }
        // The surface of a lake always melts back to water. Otherwise a single
        // open spot would spread: every block turned to air uncovers the next one.
        boolean lake = (below.getFluidState().isIn(FluidTags.WATER)
                && below.getFluidState().isStill())
                || (waterSides >= 2 && !isIceBlock(below)
                && below.isSideSolidFullSquare(world, pos.down(), Direction.UP));
        boolean ordinary = block == Blocks.ICE || block == Blocks.FROSTED_ICE;
        // Other ordinary ice becomes water only where it cannot run out. Exposed
        // packed ice remains sublimated.
        boolean melt = ordinary && (lake || contained);

        world.setBlockState(pos,
                (melt ? Blocks.WATER : Blocks.AIR).getDefaultState(), Block.NOTIFY_ALL);
    }

    private static void addSnowDuringPrecipitation(
            ServerWorld world,
            BlockPos supportPos,
            ClimateEra era,
            Random random,
            long serverTick
    ) {
        // The custom sampler supplements vanilla snowfall. DEEP_FREEZE uses
        // one successful roll in eight; COLD is deliberately half as likely.
        int chance = era == ClimateEra.DEEP_FREEZE ? 8 : 16;
        if (random.nextInt(chance) != 0) {
            return;
        }

        if (!world.isRaining()
                || world.getPrecipitation(supportPos.up())
                != net.minecraft.world.biome.Biome.Precipitation.SNOW) {
            return;
        }

        long positionKey = supportPos.asLong();
        Long lastAccumulation = LAST_SNOW_ACCUMULATION.get(positionKey);
        long cooldown = era == ClimateEra.DEEP_FREEZE
                ? DEEP_FREEZE_SNOW_COOLDOWN_TICKS
                : COLD_SNOW_COOLDOWN_TICKS;
        if (lastAccumulation != null && serverTick - lastAccumulation < cooldown) {
            return;
        }

        BlockState support = world.getBlockState(supportPos);
        BlockPos snowPos = supportPos.up();
        if (!world.isSkyVisible(snowPos) || !world.getBlockState(snowPos).isAir()) {
            return;
        }

        // One full snow block is the DEEP_FREEZE accumulation ceiling. Vanilla
        // precipitation can leave a fresh layer on top of that block, so remove
        // that excess cap layer rather than allowing a second snow block to form.
        if (era == ClimateEra.DEEP_FREEZE
                && (support.isOf(Blocks.SNOW_BLOCK)
                || (support.isOf(Blocks.SNOW)
                && world.getBlockState(supportPos.down()).isOf(Blocks.SNOW_BLOCK)))) {
            if (support.isOf(Blocks.SNOW)) {
                world.setBlockState(supportPos, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            }
            return;
        }

        if (support.isOf(Blocks.SNOW)) {
            int layers = support.get(SnowBlock.LAYERS);
            int maximumLayers = era == ClimateEra.COLD ? 2 : SnowBlock.MAX_LAYERS;
            if (layers >= maximumLayers) {
                return;
            }
            int nextLayers = layers + 1;
            world.setBlockState(
                    supportPos,
                    nextLayers >= SnowBlock.MAX_LAYERS
                            ? Blocks.SNOW_BLOCK.getDefaultState()
                            : support.with(SnowBlock.LAYERS, nextLayers),
                    Block.NOTIFY_ALL
            );
            LAST_SNOW_ACCUMULATION.put(positionKey, serverTick);
            return;
        }

        boolean validSupport = support.isSideSolidFullSquare(world, supportPos, Direction.UP)
                || support.isIn(BlockTags.LEAVES)
                || isIceBlock(support);
        if (!validSupport || !support.getFluidState().isEmpty()) {
            return;
        }

        world.setBlockState(
                snowPos,
                Blocks.SNOW.getDefaultState().with(SnowBlock.LAYERS, 1),
                Block.NOTIFY_ALL
        );
        LAST_SNOW_ACCUMULATION.put(positionKey, serverTick);
    }

    /**
     * Removes snow without neighbor shape updates. Those would break unsupported
     * snow above with break particles, which is costly over large areas.
     */
    static void sublimateSnow(ServerWorld world, BlockPos pos) {
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        world.setBlockState(pos, Blocks.AIR.getDefaultState(), flags);

        // Without the shape update, grass would keep its snowy side texture.
        BlockState ground = world.getBlockState(pos.down());
        if (ground.contains(SnowyBlock.SNOWY) && ground.get(SnowyBlock.SNOWY)) {
            world.setBlockState(pos.down(), ground.with(SnowyBlock.SNOWY, false), flags);
        }
    }

    private static boolean isNaturallyColdBiome(ServerWorld world, BlockPos pos) {
        return world.getBiome(pos).value().isCold(pos, world.getSeaLevel());
    }

    private static boolean isIceBlock(BlockState state) {
        return state.isOf(Blocks.ICE)
                || state.isOf(Blocks.FROSTED_ICE)
                || state.isOf(Blocks.PACKED_ICE)
                || state.isOf(Blocks.BLUE_ICE);
    }

    static void reset() {
        if (activeWorld != null && isSnowEra(activeEra)) {
            clearWeather(activeWorld);
        }
        activeWorld = null;
        activeEra = ClimateEra.STABLE;
        LAST_SNOW_ACCUMULATION.clear();
        SWEEP_POSITIONS.clear();
        LARGE_POOL_CACHE.clear();
        poolSearchTick = Long.MIN_VALUE;
        springSearchTick = Long.MIN_VALUE;
        resetFireBudget();
    }

    private static boolean isSnowEra(ClimateEra era) {
        return era == ClimateEra.DEEP_FREEZE || era == ClimateEra.COLD;
    }

    /*
     * The forced weather is renewed long before it runs out. Vanilla toggles
     * rain or thunder the moment such a timer expires, which showed as a short
     * shower in hot eras and a short pause or storm in cold ones.
     */
    private static void maintainHeatWeather(ServerWorld world, ClimateEra era, long serverTick) {
        if (era != ClimateEra.HEAT && era != ClimateEra.FIRESTORM) {
            return;
        }
        if (serverTick % WEATHER_REFRESH_TICKS == 0L
                || world.isRaining() || world.isThundering()) {
            world.setWeather(FORCED_SNOW_WEATHER_DURATION_TICKS, 0, false, false);
        }
    }

    private static void maintainSnowWeather(ServerWorld world, ClimateEra era, long serverTick) {
        if (!isSnowEra(era)) {
            return;
        }
        if (serverTick % WEATHER_REFRESH_TICKS == 0L
                || !world.isRaining() || world.isThundering()) {
            world.setWeather(0, FORCED_SNOW_WEATHER_DURATION_TICKS, true, false);
        }
    }

    private static void clearWeather(ServerWorld world) {
        int clearDuration = 20 * 60 * 10;
        world.setWeather(clearDuration, 0, false, false);
    }

}
