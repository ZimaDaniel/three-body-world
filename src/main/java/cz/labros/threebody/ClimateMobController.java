package cz.labros.threebody;

import net.minecraft.entity.passive.SquidEntity;
import net.minecraft.entity.mob.PhantomEntity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.conversion.EntityConversionContext;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.FishEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.passive.WanderingTraderEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.EntityTypeTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative mob and item climate effects. Entities near players are
 * sampled once per second and deduplicated where player areas overlap.
 */
public final class ClimateMobController {
    private static final long UPDATE_INTERVAL_TICKS = 20L;
    private static final double PLAYER_SCAN_RADIUS = 64.0;
    private static final int EFFECT_DURATION_TICKS = 45;
    private static final int DEEP_FREEZE_SLOWNESS = 1;
    private static final int COLD_SLOWNESS = 0;
    private static final int FIRESTORM_NIGHT_SLOWNESS = 0;
    private static final int FIRE_DURATION_SECONDS = 4;

    /** Animals: chance per second. */
    private static final int ANIMAL_IGNITE_ONE_IN = 200;
    private static final int ANIMAL_HURT_PERCENT = 15;
    /** Chance per second, so a shoal does not die in one instant. */
    private static final int BOIL_ONE_IN = 3;
    private static final int HEAT_CREEPER_ONE_IN = 60;
    private static final double CREEPER_CHAIN_RADIUS = 16.0;
    /** Dropped items survive this long, so a death drop is not lost instantly. */
    private static final int ITEM_GRACE_TICKS = 20 * 30;

    private static final int COLD_STRAY_ONE_IN = 10;
    private static final String STRAY_ROLL_TAG = "tbw_stray_roll";

    private ClimateMobController() {
    }

    public static void tick(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players,
            ClimateEra mechanics,
            long serverTick
    ) {
        if (!World.OVERWORLD.equals(world.getRegistryKey())
                || serverTick % UPDATE_INTERVAL_TICKS != 0L) {
            return;
        }

        if (mechanics != ClimateEra.DEEP_FREEZE
                && mechanics != ClimateEra.COLD
                && mechanics != ClimateEra.HEAT
                && mechanics != ClimateEra.FIRESTORM) {
            return;
        }

        Set<UUID> processed = new HashSet<>();
        for (ServerPlayerEntity player : players) {
            if (player.getEntityWorld() != world || player.isSpectator()) {
                continue;
            }

            Box area = player.getBoundingBox().expand(PLAYER_SCAN_RADIUS);
            for (MobEntity mob : world.getEntitiesByClass(
                    MobEntity.class, area, Entity::isAlive)) {
                if (processed.add(mob.getUuid())) {
                    applyEraEffect(world, mob, mechanics);
                }
            }

            if (mechanics == ClimateEra.FIRESTORM) {
                for (ItemEntity item : world.getEntitiesByClass(
                        ItemEntity.class, area, Entity::isAlive)) {
                    if (processed.add(item.getUuid())) {
                        burnItem(world, item);
                    }
                }
            }
        }
    }

    private static void applyEraEffect(
            ServerWorld world,
            MobEntity mob,
            ClimateEra mechanics
    ) {
        if (mob instanceof PhantomEntity
                && mob.getCommandTags().contains(FirestormSpawnController.TAG)) {
            return;
        }
        switch (mechanics) {
            case DEEP_FREEZE -> {
                if (replaceSkeleton(world, mob, mechanics)) {
                    return;
                }
                extinguish(mob);
                if (isUnderOpenSky(world, mob)) {
                    slow(mob, DEEP_FREEZE_SLOWNESS);
                }
            }
            case COLD -> {
                if (replaceSkeleton(world, mob, mechanics)) {
                    return;
                }
                extinguish(mob);
                if (isUnderOpenSky(world, mob)) {
                    slow(mob, COLD_SLOWNESS);
                }
            }
            case HEAT -> {
                float illumination = SunLight.get(world);
                if (mob instanceof CreeperEntity creeper
                        && illumination >= SunLight.MONSTER_BURN_THRESHOLD
                        && world.getRandom().nextInt(HEAT_CREEPER_ONE_IN) == 0
                        && isUnderSkyOrLeaves(world, creeper)) {
                    CreeperHeatController.arm(creeper);
                }
                if (mob.getType().isIn(EntityTypeTags.BURN_IN_DAYLIGHT)
                        && Float.isFinite(illumination)
                        && illumination >= SunLight.MONSTER_BURN_THRESHOLD
                        && !mob.isTouchingWaterOrRain()
                        && isUnderSkyOrLeaves(world, mob)) {
                    ignite(mob);
                }
            }
            case FIRESTORM -> {
                // Same daylight limit as for players; CHAOS burns at night too.
                boolean scorching = isScorching(world);
                if (mob instanceof FishEntity || mob instanceof SquidEntity) {
                    boil(world, mob);
                } else if (mob instanceof CreeperEntity creeper && scorching) {
                    if (isUnderSkyOrLeaves(world, creeper)) {
                        igniteInTurn(world, creeper);
                    }
                } else if (mob instanceof AnimalEntity
                        || mob instanceof WanderingTraderEntity) {
                    if (scorching) {
                        scorch(world, mob);
                    }
                } else if (mob instanceof Monster
                        && isUnderSkyOrLeaves(world, mob)) {
                    if (!scorching) {
                        // Night: exhausted by the heat, but not burning.
                        if (!mob.isFireImmune()) {
                            slow(mob, FIRESTORM_NIGHT_SLOWNESS);
                        }
                    } else if (!mob.hasCustomName() && !mob.isTouchingWaterOrRain()) {
                        ignite(mob);
                    }
                }
            }
            default -> {
            }
        }
    }

    /** DEEP_FREEZE turns surface skeletons into strays, COLD only a few of them. */
    private static boolean replaceSkeleton(
            ServerWorld world,
            MobEntity mob,
            ClimateEra mechanics
    ) {
        if (mob.getType() != EntityType.SKELETON
                || mob.hasCustomName()
                || !isUnderSkyOrLeaves(world, mob)) {
            return false;
        }
        // In COLD every skeleton gets exactly one roll.
        if (mechanics == ClimateEra.COLD
                && (!mob.addCommandTag(STRAY_ROLL_TAG)
                || world.getRandom().nextInt(COLD_STRAY_ONE_IN) != 0)) {
            return false;
        }
        return mob.convertTo(
                EntityType.STRAY,
                EntityConversionContext.create(mob, true, true),
                stray -> {
                }
        ) != null;
    }

    /** Minimal heat damage for surface animals. */
    private static void scorch(ServerWorld world, MobEntity mob) {
        if (mob.hasCustomName()
                || mob instanceof TameableEntity tameable && tameable.isTamed()
                || mob instanceof AbstractHorseEntity horse && horse.isTame()
                || mob.getHealth() <= mob.getMaxHealth() * 0.5F) {
            return;
        }

        // Animals cool down in water.
        if (mob.isTouchingWater()) {
            return;
        }

        if (!isExposed(world, mob)) {
            return;
        }

        Random random = world.getRandom();
        if (random.nextInt(ANIMAL_IGNITE_ONE_IN) == 0) {
            mob.setOnFireFor(2);
        } else if (random.nextInt(100) < ANIMAL_HURT_PERCENT) {
            mob.damage(world, world.getDamageSources().onFire(), 1.0F);
        }
    }

    /**
     * Boiling water kills fish and squid in the same top three blocks that scald
     * players. They die on fire, so fish drop cooked.
     */
    private static void boil(ServerWorld world, MobEntity mob) {
        if (mob.hasCustomName()
                || mob instanceof FishEntity fish && fish.isFromBucket()
                || !mob.isTouchingWater()
                || world.getRandom().nextInt(BOIL_ONE_IN) != 0) {
            return;
        }
        BlockPos.Mutable pos = mob.getBlockPos().mutableCopy();
        for (int depth = 0; depth < 3
                && world.getFluidState(pos).isIn(FluidTags.WATER); depth++) {
            pos.move(Direction.UP);
        }
        if (world.getFluidState(pos).isIn(FluidTags.WATER) || !world.isSkyVisible(pos)) {
            return;
        }
        mob.setOnFireFor(1.0F);
        mob.damage(world, world.getDamageSources().onFire(), 1000.0F);
    }

    /** Daytime heat of FIRESTORM; CHAOS scorches at night too. */
    static boolean isScorching(ServerWorld world) {
        return ThreeBodyWorld.activeClimateEra() == ClimateEra.CHAOS
                || SunLight.get(world) >= 0.3F;
    }

    /** Creepers close to each other explode one after another. */
    private static void igniteInTurn(ServerWorld world, CreeperEntity creeper) {
        if (world.getEntitiesByClass(
                CreeperEntity.class,
                creeper.getBoundingBox().expand(CREEPER_CHAIN_RADIUS),
                other -> other.isIgnited() || CreeperHeatController.isArmed(other)).isEmpty()) {
            CreeperHeatController.arm(creeper);
        }
    }

    private static void burnItem(ServerWorld world, ItemEntity item) {
        if (item.getItemAge() < ITEM_GRACE_TICKS
                || item.isFireImmune()
                || !isExposed(world, item)) {
            return;
        }

        world.spawnParticles(
                ParticleTypes.SMOKE,
                item.getX(), item.getY() + 0.2, item.getZ(),
                6, 0.1, 0.1, 0.1, 0.01
        );
        item.discard();
    }

    private static boolean isUnderOpenSky(ServerWorld world, Entity entity) {
        return world.isSkyVisible(sensePos(entity));
    }

    /** Like open sky, but a tree canopy gives no cover to hostile mobs. */
    private static boolean isUnderSkyOrLeaves(ServerWorld world, Entity entity) {
        BlockPos pos = sensePos(entity);
        return pos.getY() >= world.getTopY(
                Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
    }

    /** Open sky, directly or through at most three blocks of water. */
    private static boolean isExposed(ServerWorld world, Entity entity) {
        BlockPos.Mutable pos = sensePos(entity).mutableCopy();
        for (int depth = 0; depth < 3
                && world.getFluidState(pos).isIn(FluidTags.WATER); depth++) {
            pos.move(Direction.UP);
        }
        return !world.getFluidState(pos).isIn(FluidTags.WATER)
                && world.isSkyVisible(pos);
    }

    /** Half a block up, so farmland or a dirt path does not count as a roof. */
    private static BlockPos sensePos(Entity entity) {
        return BlockPos.ofFloored(entity.getX(), entity.getY() + 0.5, entity.getZ());
    }

    private static void extinguish(MobEntity mob) {
        if (mob.isOnFire() && !mob.isInLava()) {
            mob.extinguish();
        }
    }

    private static void slow(MobEntity mob, int amplifier) {
        mob.addStatusEffect(new StatusEffectInstance(
                StatusEffects.SLOWNESS,
                EFFECT_DURATION_TICKS,
                amplifier,
                false,
                false,
                true
        ));
    }

    private static void ignite(MobEntity mob) {
        if (!mob.isOnFire()) {
            mob.setOnFireFor(FIRE_DURATION_SECONDS);
        }
    }
}
