package cz.labros.threebody;

import net.minecraft.entity.mob.PhantomEntity;
import net.minecraft.entity.mob.GhastEntity;
import net.minecraft.block.BlockState;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.mob.BlazeEntity;
import net.minecraft.entity.mob.MagmaCubeEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Difficulty;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.rule.GameRules;
import java.util.function.Predicate;

/**
 * Magma cubes, rare blazes and very rare ghasts during FIRESTORM, and phantoms
 * instead of ghasts during CHAOS. None of them drop anything.
 */
public final class FirestormSpawnController {
    /** Mobs with this tag drop nothing and vanish when FIRESTORM ends. */
    public static final String TAG = "tbw_climate";

    private static final int SPAWN_INTERVAL_TICKS = 100;
    private static final double COUNT_RADIUS = 64.0;
    private static final double CLEANUP_RADIUS = 160.0;
    private static final int MAX_MAGMA_NEARBY = 4;
    private static final int MAX_BLAZE_NEARBY = 1;
    private static final float MAGMA_CHANCE = 0.35F;
    private static final float BLAZE_CHANCE = 0.04F; // about once in two minutes
    private static final float GHAST_CHANCE = 0.02F; // about once in four minutes
    private static final double GHAST_COUNT_RADIUS = 128.0;
    private static final int GHAST_MIN_DISTANCE = 24;
    private static final float PHANTOM_CHANCE = 0.08F; // about once a minute
    private static final int MAX_PHANTOMS_NEARBY = 2;
    private static final int MIN_DISTANCE = 20;
    private static final int MAX_DISTANCE = 40;

    private FirestormSpawnController() {
    }

    public static void tick(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players,
            ClimateEra mechanics,
            long serverTick
    ) {
        if (!World.OVERWORLD.equals(world.getRegistryKey())) {
            return;
        }
        boolean chaos = ThreeBodyWorld.activeClimateEra() == ClimateEra.CHAOS;
        boolean fire = mechanics == ClimateEra.FIRESTORM;
        if (serverTick % 20L == 0L) {
            // Phantoms last as long as CHAOS, the rest as long as the fire.
            removeSpawned(world, players,
                    mob -> mob instanceof PhantomEntity ? !chaos : !fire);
        }
        if (!(fire || chaos)
                || serverTick % SPAWN_INTERVAL_TICKS != 0L
                || world.getDifficulty() == Difficulty.PEACEFUL
                || !world.getGameRules().getValue(GameRules.SPAWN_MONSTERS)) {
            return;
        }

        Random random = world.getRandom();
        for (ServerPlayerEntity player : players) {
            if (player.getEntityWorld() != world || player.isSpectator()) {
                continue;
            }
            Box area = player.getBoundingBox().expand(COUNT_RADIUS);
            if (chaos && random.nextFloat() < PHANTOM_CHANCE
                    && world.getEntitiesByClass(PhantomEntity.class, area,
                            mob -> mob.getCommandTags().contains(TAG)).size()
                    < MAX_PHANTOMS_NEARBY) {
                spawnPhantom(world, player);
            }
            if (!fire) {
                continue;
            }

            if (!chaos && random.nextFloat() < GHAST_CHANCE
                    && world.getEntitiesByClass(GhastEntity.class,
                            player.getBoundingBox().expand(GHAST_COUNT_RADIUS),
                            mob -> mob.getCommandTags().contains(TAG)).isEmpty()) {
                spawnGhast(world, player);
            }

            if (random.nextFloat() < MAGMA_CHANCE
                    && world.getEntitiesByClass(MagmaCubeEntity.class, area,
                            mob -> mob.getCommandTags().contains(TAG)).size()
                    < MAX_MAGMA_NEARBY) {
                spawn(world, player, EntityType.MAGMA_CUBE);
            }
            if (random.nextFloat() < BLAZE_CHANCE
                    && world.getEntitiesByClass(BlazeEntity.class, area,
                            mob -> mob.getCommandTags().contains(TAG)).size()
                    < MAX_BLAZE_NEARBY) {
                spawn(world, player, EntityType.BLAZE);
            }
        }
    }

    /**
     * Ghasts only attack targets about level with them, so they appear low over
     * the terrain rather than high in the sky.
     */
    private static void spawnGhast(ServerWorld world, ServerPlayerEntity player) {
        Random random = world.getRandom();
        for (int attempt = 0; attempt < 8; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            int distance = GHAST_MIN_DISTANCE + random.nextInt(17);
            int x = player.getBlockX() + (int) Math.round(Math.cos(angle) * distance);
            int z = player.getBlockZ() + (int) Math.round(Math.sin(angle) * distance);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            int y = Math.max(
                    world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z) + 3,
                    player.getBlockY() + 1);

            GhastEntity ghast = EntityType.GHAST.create(world, SpawnReason.EVENT);
            if (ghast == null) {
                return;
            }
            ghast.refreshPositionAndAngles(x + 0.5, y, z + 0.5,
                    random.nextFloat() * 360.0F, 0.0F);
            ghast.initialize(world, world.getLocalDifficulty(ghast.getBlockPos()),
                    SpawnReason.EVENT, null);
            if (!world.isSpaceEmpty(ghast)) {
                continue;
            }
            ghast.addCommandTag(TAG);
            world.spawnEntity(ghast);
            return;
        }
    }

    private static void spawnPhantom(ServerWorld world, ServerPlayerEntity player) {
        Random random = world.getRandom();
        BlockPos pos = player.getBlockPos().add(
                random.nextInt(21) - 10, 20 + random.nextInt(15), random.nextInt(21) - 10);
        PhantomEntity phantom = EntityType.PHANTOM.create(world, SpawnReason.EVENT);
        if (phantom == null || !world.getBlockState(pos).isAir()) {
            return;
        }
        phantom.refreshPositionAndAngles(pos, 0.0F, 0.0F);
        phantom.initialize(world, world.getLocalDifficulty(pos), SpawnReason.EVENT, null);
        phantom.addCommandTag(TAG);
        world.spawnEntity(phantom);
    }

    private static <T extends MobEntity> void spawn(
            ServerWorld world,
            ServerPlayerEntity player,
            EntityType<T> type
    ) {
        Random random = world.getRandom();
        for (int attempt = 0; attempt < 8; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            int distance = MIN_DISTANCE + random.nextInt(MAX_DISTANCE - MIN_DISTANCE + 1);
            int x = player.getBlockX() + (int) Math.round(Math.cos(angle) * distance);
            int z = player.getBlockZ() + (int) Math.round(Math.sin(angle) * distance);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }

            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos pos = new BlockPos(x, y, z);
            BlockPos below = pos.down();
            BlockState ground = world.getBlockState(below);
            if (!ground.isSideSolidFullSquare(world, below, Direction.UP)
                    || ground.isIn(BlockTags.ICE)
                    || ground.isIn(BlockTags.SNOW)
                    || !world.getFluidState(pos).isEmpty()
                    || ClimateEnvironmentController.isProtectedByNearbyBed(world, pos)) {
                continue;
            }

            T mob = type.create(world, SpawnReason.EVENT);
            if (mob == null) {
                return;
            }
            mob.refreshPositionAndAngles(x + 0.5, y, z + 0.5,
                    random.nextFloat() * 360.0F, 0.0F);
            mob.initialize(world, world.getLocalDifficulty(pos), SpawnReason.EVENT, null);
            if (mob instanceof MagmaCubeEntity cube) {
                cube.setSize(1 + random.nextInt(2), true);
            }
            if (!world.isSpaceEmpty(mob)) {
                continue;
            }
            mob.addCommandTag(TAG);
            world.spawnEntity(mob);
            return;
        }
    }

    private static void removeSpawned(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players,
            Predicate<MobEntity> expired
    ) {
        for (ServerPlayerEntity player : players) {
            if (player.getEntityWorld() != world) {
                continue;
            }
            for (MobEntity mob : world.getEntitiesByClass(
                    MobEntity.class,
                    player.getBoundingBox().expand(CLEANUP_RADIUS),
                    candidate -> candidate.getCommandTags().contains(TAG)
                            && expired.test(candidate))) {
                world.spawnParticles(ParticleTypes.LARGE_SMOKE,
                        mob.getX(), mob.getY() + 0.5, mob.getZ(),
                        10, 0.3, 0.3, 0.3, 0.01);
                mob.discard();
            }
        }
    }
}
