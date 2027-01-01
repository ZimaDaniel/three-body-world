package cz.labros.threebody;

import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.entity.passive.DolphinEntity;
import net.minecraft.entity.passive.SquidEntity;
import net.minecraft.entity.passive.FishEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.boss.WitherEntity;
import net.minecraft.entity.LivingEntity;
import java.util.UUID;
import java.util.Set;
import java.util.HashSet;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;

/**
 * Server-authoritative gravity anomalies during CHAOS. While one is active the
 * players levitate as after a shulker hit.
 */
public final class ChaosGravityController {
    private static final int FIRST_ANOMALY_MIN_TICKS = 200;
    private static final int FIRST_ANOMALY_RANDOM_TICKS = 101;
    private static final int NEXT_ANOMALY_MIN_TICKS = 600;
    private static final int NEXT_ANOMALY_RANDOM_TICKS = 601;
    private static final int ANOMALY_MIN_DURATION_TICKS = 200;
    private static final int ANOMALY_RANDOM_DURATION_TICKS = 201;
    private static final int LEVITATION_AMPLIFIER = 0; // Levitation I, like a shulker
    /** Slow falling after the anomaly; 0 means players take the full fall. */
    private static final int LANDING_PROTECTION_TICKS = 200;

    private static final double MOB_RADIUS = 48.0;
    private static final int SWIMMER_MAX_DEPTH = 4;
    private static final double SWIMMER_LIFT_SPEED = 0.1;
    /** Mobs lifted by the current anomaly, so they can be lowered safely. */
    private static final Set<UUID> liftedMobs = new HashSet<>();
    private static ServerWorld anomalyWorld;
    private static boolean wasChaos;
    private static boolean active;
    private static long nextAnomalyTick;
    private static long anomalyEndTick;

    private ChaosGravityController() {
    }

    public static boolean isActive() {
        return active;
    }

    public static void tick(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players,
            boolean chaos,
            long serverTick
    ) {
        if (!chaos) {
            if (active) {
                protectLanding(world, players);
            }
            reset();
            return;
        }

        if (!wasChaos) {
            wasChaos = true;
            nextAnomalyTick = serverTick
                    + FIRST_ANOMALY_MIN_TICKS
                    + world.getRandom().nextInt(FIRST_ANOMALY_RANDOM_TICKS);
        }

        if (!active && serverTick >= nextAnomalyTick) {
            active = true;
            anomalyEndTick = serverTick
                    + ANOMALY_MIN_DURATION_TICKS
                    + world.getRandom().nextInt(ANOMALY_RANDOM_DURATION_TICKS);
            broadcast(world, players, "message.threebodyworld.chaos.gravity.begin");
        }

        if (active && serverTick >= anomalyEndTick) {
            protectLanding(world, players);
            active = false;
            nextAnomalyTick = serverTick
                    + NEXT_ANOMALY_MIN_TICKS
                    + world.getRandom().nextInt(NEXT_ANOMALY_RANDOM_TICKS);
            broadcast(world, players, "message.threebodyworld.chaos.gravity.end");
        }

        if (active) {
            dismount(world, players);
            liftSwimmers(world);
        }

        if (active && serverTick % 10L == 0L) {
            for (ServerPlayerEntity player : players) {
                if (player.getEntityWorld() == world && !player.isSpectator()) {
                    levitate(player);
                    anomalyWorld = world;
                    for (MobEntity mob : world.getEntitiesByClass(
                            MobEntity.class,
                            player.getBoundingBox().expand(MOB_RADIUS),
                            candidate -> candidate.isAlive()
                                    && !(candidate instanceof WitherEntity))) {
                        boolean swimmer = isSwimmer(mob);
                        // Deep or ice-covered water keeps its creatures.
                        if (swimmer && mob.isTouchingWater() && !isNearOpenSurface(world, mob)) {
                            continue;
                        }
                        levitate(mob);
                        liftedMobs.add(mob.getUuid());
                        if (swimmer) {
                            // Do not suffocate them while they are in the air.
                            mob.setAir(mob.getMaxAir());
                        }
                    }
                }
            }
        }
    }

    /**
     * A vehicle does not feel the levitation of its riders, so every player
     * leaves boat or mount and floats alone. Checked each tick, which also
     * prevents climbing back in.
     */
    private static void dismount(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players
    ) {
        for (ServerPlayerEntity player : players) {
            if (player.getEntityWorld() != world
                    || player.isSpectator()
                    || !player.hasVehicle()) {
                continue;
            }
            player.stopRiding();
            levitate(player);
            // Levitation cannot start in water, so put the player above it.
            if (world.isSpaceEmpty(player, player.getBoundingBox().offset(0.0, 1.2, 0.0))) {
                player.requestTeleport(player.getX(), player.getY() + 1.2, player.getZ());
            }
        }
    }

    /**
     * Levitation has no effect in water, so swimmers are pushed out of it each
     * tick. Squid replace their own velocity, hence the direct movement.
     */
    private static void liftSwimmers(ServerWorld world) {
        for (UUID id : liftedMobs) {
            if (world.getEntity(id) instanceof MobEntity mob
                    && mob.isAlive()
                    && isSwimmer(mob)
                    && mob.isTouchingWater()
                    && isNearOpenSurface(world, mob)) {
                mob.move(MovementType.SELF, new Vec3d(0.0, SWIMMER_LIFT_SPEED, 0.0));
            }
        }
    }

    private static boolean isSwimmer(MobEntity mob) {
        return mob instanceof FishEntity
                || mob instanceof SquidEntity
                || mob instanceof DolphinEntity;
    }

    /** At most a few blocks of water above, then air; ice does not count. */
    private static boolean isNearOpenSurface(ServerWorld world, MobEntity mob) {
        BlockPos.Mutable pos = mob.getBlockPos().mutableCopy();
        for (int depth = 0; depth < SWIMMER_MAX_DEPTH
                && world.getFluidState(pos).isIn(FluidTags.WATER); depth++) {
            pos.move(Direction.UP);
        }
        return world.getBlockState(pos).isAir();
    }

    public static void clear(Iterable<? extends ServerPlayerEntity> players) {
        for (ServerPlayerEntity player : players) {
            removeOwn(player, StatusEffects.LEVITATION);
            removeOwn(player, StatusEffects.SLOW_FALLING);
        }
        lowerMobs();
        reset();
    }

    /** Leaves potion and shulker effects alone; the mod's ones have no particles. */
    private static void removeOwn(
            ServerPlayerEntity player,
            RegistryEntry<StatusEffect> effect
    ) {
        StatusEffectInstance current = player.getStatusEffect(effect);
        if (current != null && !current.shouldShowParticles()) {
            player.removeStatusEffect(effect);
        }
    }

    private static void reset() {
        wasChaos = false;
        active = false;
        nextAnomalyTick = 0L;
        anomalyEndTick = 0L;
        liftedMobs.clear();
        anomalyWorld = null;
    }

    private static void protectLanding(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players
    ) {
        if (LANDING_PROTECTION_TICKS <= 0) {
            return;
        }
        for (ServerPlayerEntity player : players) {
            if (player.getEntityWorld() == world && !player.isSpectator()) {
                lower(player);
            }
        }
        lowerMobs();
    }

    private static void lowerMobs() {
        if (anomalyWorld != null) {
            for (UUID id : liftedMobs) {
                if (anomalyWorld.getEntity(id) instanceof MobEntity mob && mob.isAlive()) {
                    lower(mob);
                }
            }
        }
        liftedMobs.clear();
    }

    private static void levitate(LivingEntity entity) {
        // Short and repeatedly renewed, so it ends with the anomaly.
        entity.addStatusEffect(new StatusEffectInstance(
                StatusEffects.LEVITATION, 20, LEVITATION_AMPLIFIER,
                false, false, true));
    }

    private static void lower(LivingEntity entity) {
        entity.removeStatusEffect(StatusEffects.LEVITATION);
        entity.addStatusEffect(new StatusEffectInstance(
                StatusEffects.SLOW_FALLING, LANDING_PROTECTION_TICKS, 0,
                false, false, true));
    }

    private static void broadcast(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players,
            String translationKey
    ) {
        Text message = Text.translatable(translationKey);
        for (ServerPlayerEntity player : players) {
            if (player.getEntityWorld() == world) {
                ShortMessages.send(player, message);
            }
        }
    }
}
