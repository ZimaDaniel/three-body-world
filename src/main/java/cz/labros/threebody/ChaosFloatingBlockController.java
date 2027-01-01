package cz.labros.threebody;

import net.minecraft.util.math.Direction;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.FallingBlockEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative surface-block levitation during gravitational anomalies.
 * Only a small, bounded number of ordinary surface blocks is affected per player
 * and anomaly. Floating blocks are released when the gravitational anomaly ends.
 */
public final class ChaosFloatingBlockController {
    private static final int MIN_BLOCKS_PER_PLAYER = 20;
    private static final int RANDOM_BLOCK_COUNT = 11;
    private static final int MAX_SPAWN_ATTEMPTS = 500;
    private static final int ASCENT_DURATION_TICKS = 60;
    private static final int SEARCH_RADIUS_MIN = 3;
    private static final int SEARCH_RADIUS_MAX = 24;
    private static final int MAX_SURFACE_HEIGHT_DIFFERENCE = 8;
    private static final int MIN_BLOCK_SPACING_SQUARED = 9;
    private static final int BED_PROTECTION_RADIUS = 4;
    private static final int UNDERGROUND_DEPTH = 6;
    private static final int CAVE_SCAN_UP = 4;
    private static final int CAVE_SCAN_DOWN = 8;
    public static final String FLOATING_MARKER = "tbw_chaos_float";
    public static final String RELEASED_MARKER = "tbw_chaos_release";

    private static final Set<UUID> processedPlayers = new HashSet<>();
    private static final List<FloatingBlock> floatingBlocks = new ArrayList<>();
    private static boolean previousAnomalyActive;

    private ChaosFloatingBlockController() {
    }

    public static void tick(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players,
            boolean anomalyActive
    ) {
        if (!anomalyActive) {
            if (previousAnomalyActive || !floatingBlocks.isEmpty()) {
                releaseAll();
            }
            previousAnomalyActive = false;
            processedPlayers.clear();
            return;
        }

        if (!previousAnomalyActive) {
            previousAnomalyActive = true;
            processedPlayers.clear();
        }

        for (ServerPlayerEntity player : players) {
            UUID playerId = player.getUuid();
            if (processedPlayers.contains(playerId) || player.age % 20 != 0) {
                continue;
            }
            if (spawnForPlayer(world, player) > 0) {
                processedPlayers.add(playerId);
            }
        }

        Iterator<FloatingBlock> iterator = floatingBlocks.iterator();
        while (iterator.hasNext()) {
            FloatingBlock floating = iterator.next();
            if (floating.entity.isRemoved()) {
                iterator.remove();
                continue;
            }

            floating.ageTicks++;
            drift(world, floating);
        }
    }

    public static void clear() {
        releaseAll();
        processedPlayers.clear();
        previousAnomalyActive = false;
    }

    /**
     * A floating block that was saved with its chunk is no longer tracked after
     * loading and would hang in the air forever. Let it fall instead.
     */
    static void onEntityLoad(Entity entity) {
        if (entity instanceof FallingBlockEntity falling
                && falling.getCustomName() != null
                && FLOATING_MARKER.equals(falling.getCustomName().getString())) {
            release(falling);
        }
    }

    private static int spawnForPlayer(ServerWorld world, ServerPlayerEntity player) {
        if (player.getEntityWorld() != world || player.isSpectator() || !player.isAlive()) {
            return 0;
        }

        int desiredCount = MIN_BLOCKS_PER_PLAYER
                + world.getRandom().nextInt(RANDOM_BLOCK_COUNT);
        List<BlockPos> selectedPositions = new ArrayList<>(desiredCount);
        BlockPos playerPos = player.getBlockPos();
        boolean underground = playerPos.getY() <= world.getTopY(
                Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                playerPos.getX(),
                playerPos.getZ()) - UNDERGROUND_DEPTH;

        for (int attempt = 0;
                attempt < MAX_SPAWN_ATTEMPTS && selectedPositions.size() < desiredCount;
                attempt++) {
            int dx = world.getRandom().nextInt(SEARCH_RADIUS_MAX * 2 + 1) - SEARCH_RADIUS_MAX;
            int dz = world.getRandom().nextInt(SEARCH_RADIUS_MAX * 2 + 1) - SEARCH_RADIUS_MAX;
            int distanceSquared = dx * dx + dz * dz;
            if (distanceSquared < SEARCH_RADIUS_MIN * SEARCH_RADIUS_MIN
                    || distanceSquared > SEARCH_RADIUS_MAX * SEARCH_RADIUS_MAX) {
                continue;
            }

            BlockPos blockPos = findCandidate(world, playerPos, dx, dz, underground);
            if (blockPos == null) {
                continue;
            }

            boolean tooClose = false;
            for (BlockPos selected : selectedPositions) {
                if (selected.getSquaredDistance(blockPos) < MIN_BLOCK_SPACING_SQUARED) {
                    tooClose = true;
                    break;
                }
            }
            if (tooClose) {
                continue;
            }

            if (hasNearbyBed(world, blockPos)) {
                continue;
            }

            BlockState state = world.getBlockState(blockPos);
            if (!isAllowedSurfaceBlock(state) || world.getBlockEntity(blockPos) != null
                    || ClimateTerrain.touchesWaterOrIce(world, blockPos)
                    || touchesLava(world, blockPos)) {
                continue;
            }

            FallingBlockEntity fallingBlock = FallingBlockEntity.spawnFromBlock(
                    world,
                    blockPos,
                    state
            );
            if (fallingBlock == null || fallingBlock.isRemoved()) {
                continue;
            }

            fallingBlock.setNoGravity(true);
            fallingBlock.setVelocity(0.0, 0.0, 0.0);
            fallingBlock.velocityDirty = true;
            fallingBlock.setCustomName(Text.literal(FLOATING_MARKER));
            fallingBlock.setCustomNameVisible(false);
            FloatingBlock floating = new FloatingBlock(fallingBlock);
            floating.height = 1.5 + world.getRandom().nextDouble() * 4.25;
            floatingBlocks.add(floating);
            selectedPositions.add(new BlockPos(blockPos));
        }
        return selectedPositions.size();
    }

    /**
     * On the surface only blocks under open sky are taken. Deep below ground the
     * cave floor around the player is used instead.
     */
    private static BlockPos findCandidate(
            ServerWorld world,
            BlockPos playerPos,
            int dx,
            int dz,
            boolean underground
    ) {
        int x = playerPos.getX() + dx;
        int z = playerPos.getZ() + dz;
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return null;
        }
        if (!underground) {
            BlockPos surface = new BlockPos(
                    x, world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
            return Math.abs(surface.getY() - playerPos.getY()) <= MAX_SURFACE_HEIGHT_DIFFERENCE
                    && world.isSkyVisible(surface.up()) ? surface : null;
        }
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dy = CAVE_SCAN_UP; dy >= -CAVE_SCAN_DOWN; dy--) {
            pos.set(x, playerPos.getY() + dy, z);
            if (isAllowedSurfaceBlock(world.getBlockState(pos))
                    && world.getBlockState(pos.up()).isAir()) {
                return pos.toImmutable();
            }
        }
        return null;
    }

    private static boolean touchesLava(ServerWorld world, BlockPos pos) {
        for (Direction direction : Direction.values()) {
            if (world.getFluidState(pos.offset(direction)).isIn(FluidTags.LAVA)) {
                return true;
            }
        }
        return false;
    }

    private static void drift(ServerWorld world, FloatingBlock floating) {
        FallingBlockEntity entity = floating.entity;
        double x = entity.getX();
        double z = entity.getZ();

        if (floating.lift < floating.height) {
            double nextLift = Math.min(
                    floating.height,
                    floating.lift + floating.height / ASCENT_DURATION_TICKS
            );
            Box above = entity.getBoundingBox().offset(
                    0.0,
                    floating.startY + nextLift - entity.getY(),
                    0.0
            );
            if (world.isSpaceEmpty(entity, above)) {
                floating.lift = nextLift;
            } else {
                floating.height = floating.lift;
            }
        }
        double y = floating.startY + floating.lift;

        if (floating.lift >= floating.height) {
            if (--floating.turnTicks <= 0) {
                double angle = world.getRandom().nextDouble() * Math.PI * 2.0;
                floating.targetVx = Math.cos(angle) * 0.05;
                floating.targetVz = Math.sin(angle) * 0.05;
                floating.turnTicks = 20 + world.getRandom().nextInt(21);
            }

            double dx = floating.startX - x;
            double dz = floating.startZ - z;
            double distance = Math.sqrt(dx * dx + dz * dz);
            if (distance > 4.0) {
                floating.targetVx = dx / distance * 0.05;
                floating.targetVz = dz / distance * 0.05;
            }

            floating.vx += (floating.targetVx - floating.vx) * 0.1;
            floating.vz += (floating.targetVz - floating.vz) * 0.1;
            y += Math.sin((floating.ageTicks - ASCENT_DURATION_TICKS) * 0.1) * 0.25;

            Box next = entity.getBoundingBox().offset(
                    floating.vx,
                    y - entity.getY(),
                    floating.vz
            );
            if (world.isSpaceEmpty(entity, next)) {
                x += floating.vx;
                z += floating.vz;
            } else {
                floating.vx = -floating.vx;
                floating.vz = -floating.vz;
                floating.targetVx = -floating.targetVx;
                floating.targetVz = -floating.targetVz;
            }
        }

        entity.setNoGravity(true);
        entity.setPosition(x, y, z);
        entity.setVelocity(0.0, 0.0, 0.0);
        entity.velocityDirty = true;
    }

    private static boolean isAllowedSurfaceBlock(BlockState state) {
        return state.isOf(Blocks.DIRT)
                || state.isOf(Blocks.GRASS_BLOCK)
                || state.isOf(Blocks.COARSE_DIRT)
                || state.isOf(Blocks.PODZOL)
                || state.isOf(Blocks.SNOW_BLOCK)
                || state.isIn(BlockTags.SAND)
                || state.isOf(Blocks.SOUL_SAND)
                || state.isOf(Blocks.HAY_BLOCK)
                || state.isOf(Blocks.GRAVEL);
    }

    private static boolean hasNearbyBed(ServerWorld world, BlockPos center) {
        for (int dx = -BED_PROTECTION_RADIUS; dx <= BED_PROTECTION_RADIUS; dx++) {
            for (int dz = -BED_PROTECTION_RADIUS; dz <= BED_PROTECTION_RADIUS; dz++) {
                for (int dy = -2; dy <= 3; dy++) {
                    if (world.getBlockState(center.add(dx, dy, dz)).getBlock() instanceof BedBlock) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static void releaseAll() {
        for (FloatingBlock floating : floatingBlocks) {
            if (!floating.entity.isRemoved()) {
                release(floating.entity);
            }
        }
        floatingBlocks.clear();
    }

    private static void release(FallingBlockEntity entity) {
        if (!entity.isRemoved()) {
            entity.setPosition(
                    Math.floor(entity.getX()) + 0.5,
                    entity.getY(),
                    Math.floor(entity.getZ()) + 0.5
            );
            entity.setNoGravity(false);
            entity.velocityDirty = true;
            entity.setCustomName(Text.literal(RELEASED_MARKER));
            entity.setCustomNameVisible(false);
        }
    }

    private static final class FloatingBlock {
        private final FallingBlockEntity entity;
        private final double startX;
        private final double startY;
        private final double startZ;
        private double vx;
        private double vz;
        private double targetVx;
        private double targetVz;
        private double height;
        private double lift;
        private int turnTicks;
        private int ageTicks;

        private FloatingBlock(FallingBlockEntity entity) {
            this.entity = entity;
            this.startX = entity.getX();
            this.startY = entity.getY();
            this.startZ = entity.getZ();
        }
    }
}
