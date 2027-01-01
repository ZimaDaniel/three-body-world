package cz.labros.threebody;

import net.minecraft.util.math.Box;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.TntEntity;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateType;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * During FIRESTORM a few exposed stone blocks glow into magma and a few enclosed
 * sand blocks melt into lava. Every change is saved and undone afterwards.
 */
final class MoltenTerrainController {
    private static final int ATTEMPTS_PER_SECOND = 40;
    private static final int RADIUS = 40;
    private static final int COUNT_RADIUS = 48;
    private static final int MAX_MAGMA_NEARBY = 24;
    private static final int MAX_LAVA_NEARBY = 6;
    private static final int MAGMA_PLAYER_DISTANCE = 4;
    private static final int LAVA_PLAYER_DISTANCE = 10;
    private static final double CREEPER_CLEARANCE = 32.0;
    private static final double BLAST_RADIUS = 8.0;

    private MoltenTerrainController() {
    }

    static void tick(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players,
            ClimateEra mechanics,
            long serverTick
    ) {
        if (serverTick % 10L != 0L) {
            return;
        }
        State state = world.getPersistentStateManager().getOrCreate(State.TYPE);
        if (mechanics != ClimateEra.FIRESTORM) {
            restore(world, state);
            return;
        }
        // A blast next to a pool would let the lava run out.
        coolBeforeBlast(world, state, state.sand, Blocks.SAND);
        coolBeforeBlast(world, state, state.redSand, Blocks.RED_SAND);
        if (serverTick % 20L != 0L) {
            return;
        }
        for (ServerPlayerEntity player : players) {
            if (player.getEntityWorld() == world && !player.isSpectator()) {
                melt(world, player, state);
            }
        }
    }

    /** At most one magma block and one lava block per player and second. */
    private static void melt(ServerWorld world, ServerPlayerEntity player, State state) {
        BlockPos center = player.getBlockPos();
        boolean magma = countNearby(state.magma, center) < MAX_MAGMA_NEARBY;
        boolean lava = countNearby(state.sand, center)
                + countNearby(state.redSand, center) < MAX_LAVA_NEARBY;
        Random random = world.getRandom();

        for (int attempt = 0; attempt < ATTEMPTS_PER_SECOND && (magma || lava); attempt++) {
            int x = center.getX() + random.nextInt(RADIUS * 2 + 1) - RADIUS;
            int z = center.getZ() + random.nextInt(RADIUS * 2 + 1) - RADIUS;
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            BlockPos pos = new BlockPos(
                    x, world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
            if (!world.isSkyVisible(pos.up())) {
                continue;
            }
            BlockState block = world.getBlockState(pos);
            if (magma && block.isOf(Blocks.STONE)
                    && canHeat(world, pos, MAGMA_PLAYER_DISTANCE)
                    && !ClimateTerrain.touchesWaterOrIce(world, pos)) {
                state.add(state.magma, pos);
                BlockState cover = world.getBlockState(pos.up());
                if (cover.isOf(Blocks.SNOW) || cover.isOf(Blocks.SNOW_BLOCK)) {
                    ClimateEnvironmentController.sublimateSnow(world, pos.up());
                }
                world.setBlockState(pos, Blocks.MAGMA_BLOCK.getDefaultState(), Block.NOTIFY_ALL);
                magma = false;
            } else if (lava && (block.isOf(Blocks.SAND) || block.isOf(Blocks.RED_SAND))
                    && isEnclosed(world, pos)
                    && canHeat(world, pos, LAVA_PLAYER_DISTANCE)
                    && !hasBurnableNearby(world, pos)
                    && !hasCreeperNearby(world, pos)
                    && !ClimateTerrain.hasWaterOrIceNearby(world, pos, 3)) {
                state.add(block.isOf(Blocks.SAND) ? state.sand : state.redSand, pos);
                world.setBlockState(pos, Blocks.LAVA.getDefaultState(), Block.NOTIFY_ALL);
                lava = false;
            }
        }
    }

    /** New lava waits until the creepers on the surface nearby have exploded. */
    private static boolean hasCreeperNearby(ServerWorld world, BlockPos pos) {
        return !world.getEntitiesByClass(
                CreeperEntity.class,
                new Box(pos).expand(CREEPER_CLEARANCE),
                creeper -> creeper.isAlive()
                        && creeper.getBlockY() >= world.getTopY(
                        Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                        creeper.getBlockX(),
                        creeper.getBlockZ())).isEmpty();
    }

    /** Turns lava back into sand while a lit creeper or TNT is close to it. */
    private static void coolBeforeBlast(
            ServerWorld world,
            State state,
            Set<Long> positions,
            Block original
    ) {
        if (positions.isEmpty()) {
            return;
        }
        positions.removeIf(key -> {
            BlockPos pos = BlockPos.fromLong(key);
            if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                return false;
            }
            Box area = new Box(pos).expand(BLAST_RADIUS);
            boolean blast = !world.getEntitiesByClass(CreeperEntity.class, area,
                    creeper -> creeper.isIgnited() || creeper.getFuseSpeed() > 0).isEmpty()
                    || !world.getEntitiesByClass(TntEntity.class, area, tnt -> true).isEmpty();
            if (!blast) {
                return false;
            }
            if (world.getBlockState(pos).isOf(Blocks.LAVA)) {
                world.setBlockState(pos, original.getDefaultState(), Block.NOTIFY_ALL);
            }
            state.markDirty();
            return true;
        });
    }

    private static boolean canHeat(ServerWorld world, BlockPos pos, int playerDistance) {
        double minimum = playerDistance * playerDistance;
        for (ServerPlayerEntity player : world.getPlayers()) {
            if (player.getBlockPos().getSquaredDistance(pos) < minimum) {
                return false;
            }
        }
        return !ClimateEnvironmentController.isProtectedByNearbyBed(world, pos);
    }

    /** Solid below and on all sides, open above: the lava cannot flow away. */
    private static boolean isEnclosed(ServerWorld world, BlockPos pos) {
        if (!world.getBlockState(pos.up()).isAir()
                || !world.getBlockState(pos.down())
                .isSideSolidFullSquare(world, pos.down(), Direction.UP)) {
            return false;
        }
        for (Direction direction : Direction.Type.HORIZONTAL) {
            BlockPos next = pos.offset(direction);
            if (!world.isChunkLoaded(next.getX() >> 4, next.getZ() >> 4)
                    || !world.getBlockState(next)
                    .isSideSolidFullSquare(world, next, direction.getOpposite())) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasBurnableNearby(ServerWorld world, BlockPos center) {
        for (BlockPos pos : BlockPos.iterate(center.add(-2, -1, -2), center.add(2, 3, 2))) {
            if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)
                    || world.getBlockState(pos).isBurnable()) {
                return true;
            }
        }
        return false;
    }

    private static int countNearby(Set<Long> positions, BlockPos center) {
        int count = 0;
        for (long key : positions) {
            if (BlockPos.fromLong(key).getSquaredDistance(center)
                    <= COUNT_RADIUS * COUNT_RADIUS) {
                count++;
            }
        }
        return count;
    }

    /** Undoes the changes in loaded chunks; the rest waits until they load. */
    private static void restore(ServerWorld world, State state) {
        restore(world, state, state.magma, Blocks.MAGMA_BLOCK, Blocks.STONE);
        restore(world, state, state.sand, Blocks.LAVA, Blocks.SAND);
        restore(world, state, state.redSand, Blocks.LAVA, Blocks.RED_SAND);
    }

    private static void restore(
            ServerWorld world,
            State state,
            Set<Long> positions,
            Block molten,
            Block original
    ) {
        if (positions.isEmpty()) {
            return;
        }
        positions.removeIf(key -> {
            BlockPos pos = BlockPos.fromLong(key);
            if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                return false;
            }
            BlockState current = world.getBlockState(pos);
            // Scooped-up lava is not replaced, so it cannot be farmed; anything
            // built there since stays.
            if (current.isOf(molten)) {
                world.setBlockState(pos, original.getDefaultState(), Block.NOTIFY_ALL);
            }
            state.markDirty();
            return true;
        });
    }

    private static final class State extends PersistentState {
        private static final Codec<State> CODEC = RecordCodecBuilder.create(instance ->
                instance.group(
                        Codec.LONG.listOf().optionalFieldOf("magma", List.of())
                                .forGetter(state -> List.copyOf(state.magma)),
                        Codec.LONG.listOf().optionalFieldOf("sand", List.of())
                                .forGetter(state -> List.copyOf(state.sand)),
                        Codec.LONG.listOf().optionalFieldOf("red_sand", List.of())
                                .forGetter(state -> List.copyOf(state.redSand))
                ).apply(instance, State::new));
        private static final PersistentStateType<State> TYPE = new PersistentStateType<>(
                "threebodyworld_molten", State::new, CODEC, null);

        private final Set<Long> magma = new LinkedHashSet<>();
        private final Set<Long> sand = new LinkedHashSet<>();
        private final Set<Long> redSand = new LinkedHashSet<>();

        private State() {
        }

        private State(List<Long> magma, List<Long> sand, List<Long> redSand) {
            this.magma.addAll(magma);
            this.sand.addAll(sand);
            this.redSand.addAll(redSand);
        }

        private void add(Set<Long> positions, BlockPos pos) {
            positions.add(pos.asLong());
            markDirty();
        }
    }
}
