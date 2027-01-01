package cz.labros.threebody;

import net.minecraft.block.BlockState;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.explosion.Explosion;
import net.minecraft.world.explosion.ExplosionBehavior;

/** Random lightning strikes and explosions in the HOT and COLD phases of CHAOS. */
public final class ChaosDisasterController {
    /** One roll per player and second: average interval in seconds. */
    private static final int LIGHTNING_ONE_IN = 12;
    private static final int EXPLOSION_ONE_IN = 30;
    private static final float EXPLOSION_POWER = 2.5F;
    private static final int MAX_DISTANCE = 56;
    private static final int LIGHTNING_MIN_DISTANCE = 10;
    private static final int EXPLOSION_MIN_DISTANCE = 16;
    // No water or ice this close to a target; lightning also places fire.
    private static final int LIGHTNING_WATER_CLEARANCE = 4;
    private static final int EXPLOSION_WATER_CLEARANCE = 12;

    /** Spares water, ice and every block next to them. */
    private static final ExplosionBehavior SPARE_WATER_AND_ICE = new ExplosionBehavior() {
        @Override
        public boolean canDestroyBlock(
                Explosion explosion,
                BlockView world,
                BlockPos pos,
                BlockState state,
                float power
        ) {
            return !ClimateTerrain.touchesWaterOrIce(world, pos)
                    && super.canDestroyBlock(explosion, world, pos, state, power);
        }
    };

    private ChaosDisasterController() {
    }

    public static void tick(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players,
            boolean active,
            long serverTick
    ) {
        if (!active || serverTick % 20L != 0L
                || !World.OVERWORLD.equals(world.getRegistryKey())) {
            return;
        }

        Random random = world.getRandom();
        for (ServerPlayerEntity player : players) {
            if (player.getEntityWorld() != world || player.isSpectator()) {
                continue;
            }
            if (random.nextInt(LIGHTNING_ONE_IN) == 0) {
                strike(world, player);
            }
            if (random.nextInt(EXPLOSION_ONE_IN) == 0) {
                explode(world, player);
            }
        }
    }

    private static void strike(ServerWorld world, ServerPlayerEntity player) {
        BlockPos pos = findTarget(
                world, player, LIGHTNING_MIN_DISTANCE, LIGHTNING_WATER_CLEARANCE);
        if (pos == null) {
            return;
        }
        LightningEntity lightning =
                EntityType.LIGHTNING_BOLT.create(world, SpawnReason.EVENT);
        if (lightning != null) {
            lightning.refreshPositionAndAngles(
                    pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.0F, 0.0F);
            world.spawnEntity(lightning);
        }
    }

    private static void explode(ServerWorld world, ServerPlayerEntity player) {
        BlockPos pos = findTarget(
                world, player, EXPLOSION_MIN_DISTANCE, EXPLOSION_WATER_CLEARANCE);
        // findTarget() looks down from the surface; look up the slopes too.
        if (pos == null || ClimateTerrain.hasWaterOrIceNearby(
                world, pos.up(EXPLOSION_WATER_CLEARANCE), EXPLOSION_WATER_CLEARANCE)) {
            return;
        }
        // MOB source: the mobGriefing game rule can turn block damage off.
        world.createExplosion(null, null, SPARE_WATER_AND_ICE,
                pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5,
                EXPLOSION_POWER, false, World.ExplosionSourceType.MOB);
    }

    /** Loaded surface position, away from players and beds; null if none found. */
    private static BlockPos findTarget(
            ServerWorld world,
            ServerPlayerEntity player,
            int minDistance,
            int waterClearance
    ) {
        Random random = world.getRandom();
        for (int attempt = 0; attempt < 4; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            int distance = minDistance + random.nextInt(MAX_DISTANCE - minDistance + 1);
            int x = player.getBlockX() + (int) Math.round(Math.cos(angle) * distance);
            int z = player.getBlockZ() + (int) Math.round(Math.sin(angle) * distance);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            BlockPos pos = new BlockPos(
                    x, world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z), z);
            if (world.getPlayers().stream().anyMatch(other ->
                    other.squaredDistanceTo(
                            pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5)
                    < minDistance * minDistance)
                    || ClimateTerrain.hasWaterOrIceNearby(world, pos.down(), waterClearance)
                    || ClimateEnvironmentController.isProtectedByNearbyBed(world, pos)) {
                continue;
            }
            return pos;
        }
        return null;
    }
}
