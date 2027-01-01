package cz.labros.threebody;

import net.minecraft.entity.Entity;
import net.minecraft.entity.ai.NoPenaltyTargeting;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * A creeper set off by the heat does not light its fuse next to a shore. It
 * jumps into water, where the blast breaks no blocks, or first runs well away
 * from it.
 */
final class CreeperHeatController {
    private static final int INTERVAL_TICKS = 5;
    private static final int WATER_SEARCH_RADIUS = 10;
    /** No water or ice this close when a creeper explodes on land. */
    private static final int SHORE_CLEARANCE = 5;
    private static final double SPEED = 1.35;
    /** After this long the water found is taken to be out of reach. */
    private static final int SEEK_WATER_TICKS = 100;
    /** A creeper that could not get clear of the shore calms down. */
    private static final int GIVE_UP_TICKS = 240;
    /** Armed creepers and their age when the heat set them off. */
    private static final Map<UUID, Integer> ARMED = new HashMap<>();

    private CreeperHeatController() {
    }

    static void arm(CreeperEntity creeper) {
        if (!creeper.hasCustomName() && !creeper.isIgnited()) {
            ARMED.putIfAbsent(creeper.getUuid(), creeper.age);
        }
    }

    static boolean isArmed(Entity entity) {
        return ARMED.containsKey(entity.getUuid());
    }

    static void reset() {
        ARMED.clear();
    }

    static void tick(ServerWorld world, ClimateEra mechanics, long serverTick) {
        if (mechanics != ClimateEra.HEAT && mechanics != ClimateEra.FIRESTORM) {
            ARMED.clear();
            return;
        }
        if (serverTick % INTERVAL_TICKS != 0L) {
            return;
        }
        Iterator<Map.Entry<UUID, Integer>> iterator = ARMED.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Integer> entry = iterator.next();
            if (!(world.getEntity(entry.getKey()) instanceof CreeperEntity creeper)
                    || !creeper.isAlive()
                    || creeper.isIgnited()) {
                iterator.remove();
                continue;
            }
            int armedFor = creeper.age - entry.getValue();
            if (act(world, creeper, armedFor < SEEK_WATER_TICKS)
                    || armedFor >= GIVE_UP_TICKS) {
                iterator.remove();
            }
        }
    }

    /** Returns true once the fuse is lit. */
    private static boolean act(ServerWorld world, CreeperEntity creeper, boolean seekWater) {
        BlockPos feet = creeper.getBlockPos();
        if (world.getFluidState(feet).isIn(FluidTags.WATER)) {
            return ignite(creeper);
        }

        BlockPos water = findWater(world, feet);
        if (seekWater && water != null && creeper.getNavigation().startMovingTo(
                water.getX() + 0.5, water.getY(), water.getZ() + 0.5, SPEED)) {
            return false;
        }

        if (!ClimateTerrain.hasWaterOrIceNearby(world, feet, SHORE_CLEARANCE)) {
            return ignite(creeper);
        }

        // Unreachable water close by: run the other way and try again.
        Vec3d away = water == null
                ? NoPenaltyTargeting.find(creeper, 12, 5)
                : NoPenaltyTargeting.findFrom(creeper, 12, 5, Vec3d.ofCenter(water));
        if (away != null) {
            creeper.getNavigation().startMovingTo(away.x, away.y, away.z, SPEED);
        }
        return false;
    }

    private static boolean ignite(CreeperEntity creeper) {
        creeper.getNavigation().stop();
        creeper.ignite();
        return true;
    }

    /** Nearest open water the creeper could jump into. */
    private static BlockPos findWater(ServerWorld world, BlockPos center) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.iterate(
                center.add(-WATER_SEARCH_RADIUS, -4, -WATER_SEARCH_RADIUS),
                center.add(WATER_SEARCH_RADIUS, 1, WATER_SEARCH_RADIUS))) {
            double distance = pos.getSquaredDistance(center);
            if (distance < bestDistance
                    && world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)
                    && world.getFluidState(pos).isIn(FluidTags.WATER)
                    && world.getBlockState(pos.up()).isAir()) {
                best = pos.toImmutable();
                bestDistance = distance;
            }
        }
        return best;
    }
}
