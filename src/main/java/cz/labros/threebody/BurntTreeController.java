package cz.labros.threebody;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.entity.FallingBlockEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Logs that lost their connection to the ground in a fire fall down. Only
 * places where fire has just consumed a block are checked.
 */
public final class BurntTreeController {
    private static final int CHECK_DELAY_TICKS = 40;
    private static final int MAX_PENDING = 4_096;
    private static final int MAX_CHECKS_PER_TICK = 24;
    private static final int MAX_LOGS_SEARCHED_PER_TICK = 192;
    /** Larger groups of logs are left alone. */
    private static final int MAX_LOGS = 96;
    private static final int MAX_LEAF_PATH = 40;

    /** Burnt positions and the tick in which they are checked, oldest first. */
    private static final Map<BlockPos, Long> PENDING = new LinkedHashMap<>();
    private static long currentTick;

    private BurntTreeController() {
    }

    /** Called on the server thread when fire consumes a block or burns out. */
    public static void onBurnt(World world, BlockPos pos) {
        if (!world.isClient()
                && World.OVERWORLD.equals(world.getRegistryKey())
                && PENDING.size() < MAX_PENDING) {
            PENDING.putIfAbsent(pos.toImmutable(), currentTick + CHECK_DELAY_TICKS);
        }
    }

    static void tick(ServerWorld world, long serverTick) {
        currentTick = serverTick;
        Set<BlockPos> searched = new HashSet<>();
        Iterator<Map.Entry<BlockPos, Long>> iterator = PENDING.entrySet().iterator();
        for (int check = 0; check < MAX_CHECKS_PER_TICK && iterator.hasNext()
                && searched.size() < MAX_LOGS_SEARCHED_PER_TICK; check++) {
            Map.Entry<BlockPos, Long> entry = iterator.next();
            if (entry.getValue() > serverTick) {
                return;
            }
            BlockPos burnt = entry.getKey();
            iterator.remove();
            for (BlockPos near : BlockPos.iterate(burnt.add(-1, -1, -1), burnt.add(1, 1, 1))) {
                if (world.isChunkLoaded(near.getX() >> 4, near.getZ() >> 4)
                        && !searched.contains(near)
                        && isLog(world.getBlockState(near))) {
                    List<BlockPos> loose = findLooseLogs(world, near.toImmutable(), searched);
                    if (!loose.isEmpty()
                            && !ClimateEnvironmentController.isProtectedByNearbyBed(world, burnt)) {
                        drop(world, loose);
                    }
                }
            }
        }
    }

    static void clear() {
        PENDING.clear();
        currentTick = 0L;
    }

    /** All logs connected to the start, or an empty list if anything holds them. */
    private static List<BlockPos> findLooseLogs(
            ServerWorld world,
            BlockPos start,
            Set<BlockPos> searched
    ) {
        Set<BlockPos> logs = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        logs.add(start);
        searched.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            BlockPos log = queue.poll();
            for (Direction direction : Direction.values()) {
                BlockPos next = log.offset(direction);
                if (!world.isChunkLoaded(next.getX() >> 4, next.getZ() >> 4)
                        || holdsLogs(world, next)) {
                    return List.of();
                }
            }
            // Branches are often connected only diagonally.
            for (BlockPos near : BlockPos.iterate(log.add(-1, -1, -1), log.add(1, 1, 1))) {
                if (logs.contains(near)) {
                    continue;
                }
                if (!world.isChunkLoaded(near.getX() >> 4, near.getZ() >> 4)) {
                    return List.of();
                }
                if (!isLog(world.getBlockState(near))) {
                    continue;
                }
                if (logs.size() >= MAX_LOGS) {
                    return List.of();
                }
                BlockPos found = near.toImmutable();
                logs.add(found);
                searched.add(found);
                queue.add(found);
            }
        }
        return new ArrayList<>(logs);
    }

    /** Ground or a building; not the parts of a tree or the snow lying on it. */
    private static boolean holdsLogs(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return !state.isAir()
                && !isLog(state)
                && !state.isIn(BlockTags.LEAVES)
                && !state.isIn(BlockTags.BEEHIVES)
                && !state.isOf(Blocks.COCOA)
                && !state.isOf(Blocks.SNOW)
                && !state.isOf(Blocks.SNOW_BLOCK)
                && !state.isOf(Blocks.PALE_MOSS_CARPET)
                && !state.getCollisionShape(world, pos).isEmpty();
    }

    private static boolean isLog(BlockState state) {
        return state.isIn(BlockTags.LOGS_THAT_BURN);
    }

    private static void drop(ServerWorld world, List<BlockPos> logs) {
        for (BlockPos log : logs) {
            clearLeavesBelow(world, log);
        }
        // The lowest first, so that a falling trunk keeps its order.
        logs.sort(Comparator.comparingInt(BlockPos::getY));
        for (BlockPos log : logs) {
            BlockState state = world.getBlockState(log);
            if (isLog(state)) {
                FallingBlockEntity.spawnFromBlock(world, log, state);
            }
        }
    }

    /** Breaks the branches in the way, otherwise the log would hang in them. */
    private static void clearLeavesBelow(ServerWorld world, BlockPos log) {
        BlockPos.Mutable pos = log.mutableCopy();
        for (int depth = 0; depth < MAX_LEAF_PATH; depth++) {
            pos.move(Direction.DOWN);
            BlockState state = world.getBlockState(pos);
            if (state.isIn(BlockTags.LEAVES)) {
                if (state.contains(LeavesBlock.PERSISTENT) && state.get(LeavesBlock.PERSISTENT)) {
                    return;
                }
                world.breakBlock(pos.toImmutable(), true);
            } else if (!isLog(state) && !state.getCollisionShape(world, pos).isEmpty()) {
                return;
            }
        }
    }
}
