package cz.labros.threebody;

import net.minecraft.registry.tag.ItemTags;
import net.minecraft.entity.LivingEntity;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.CampfireBlock;
import net.minecraft.block.CropBlock;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative player effects driven by the currently effective climate era.
 *
 * This class intentionally does not alter the physical climate simulation or
 * world-persistent state. Per-player exposure counters are transient and are
 * cleared when the player leaves the server or the active era changes.
 */
public final class ClimateEffects {
    private static final int FIRESTORM_WARNING_TICKS = 20;
    private static final int FIRESTORM_IGNITION_TICKS = 60;
    private static final int FIRESTORM_REIGNITE_INTERVAL_TICKS = 100;
    private static final int STATUS_REFRESH_TICKS = 40;

    private static final Map<UUID, Boolean> HEAT_SHELTER_CACHE = new HashMap<>();
    private static final int SUN_STROKE_DELAY_TICKS = 20 * 10;
    private static final int SUN_STROKE_EFFECT_TICKS = 20 * 10;
    private static final int WATER_RELIEF_TICKS = 20 * 30;
    private static final int MILK_RELIEF_TICKS = 20 * 60;
    private static final int HOT_GROUND_INTERVAL_TICKS = 20 * 4;
    private static final Map<UUID, HeatState> HEAT_STATES = new HashMap<>();
    private static final Map<UUID, Integer> FIRESTORM_EXPOSURE_TICKS = new HashMap<>();
    private static final Set<UUID> FIRESTORM_WARNED_PLAYERS = new HashSet<>();
    private static final Map<UUID, ChaosExposureState> CHAOS_EXPOSURE = new HashMap<>();
    private static final Map<UUID, Integer> RESPAWN_PROTECTION_TICKS = new HashMap<>();
    private static final int RESPAWN_PROTECTION_DURATION = 30 * 20;
    private static final int CHAOS_WARNING_TICKS = 3 * 20;
    private static final int CHAOS_DAMAGE_INTERVAL_TICKS = 20;
    private static final float CHAOS_DAMAGE_PER_INTERVAL = 1.5F;

    private static final class ChaosExposureState {
        int exposureTicks;
    }
    private static long lastEraKey = Long.MIN_VALUE;

    private static final class HeatState {
        int load;
        int damageTimer;
        boolean warned;
        int bareHeadTicks;
        int sunReliefTicks;
        boolean dizzy;
        int bareFootTicks;
    }
    private static ServerWorld activeCropWorld;
    private static ClimateEra activeCropEra = ClimateEra.STABLE;
    private static ClimateEra activeCropActualEra = ClimateEra.STABLE;
    private static boolean cropDirectSunlight;

    private ClimateEffects() {
    }

    static void tick(
            ServerWorld world,
            Iterable<? extends ServerPlayerEntity> players,
            ClimateEra actualEra,
            ClimateEra mechanicsEra,
            ChaosPhase chaosPhase,
            double[] starElevations,
            double directLightContribution,
            long serverTick
    ) {
        long eraKey = mechanicsEra.ordinal();
        if (lastEraKey != eraKey) {
            HEAT_SHELTER_CACHE.clear();
            HEAT_STATES.clear();
            FIRESTORM_EXPOSURE_TICKS.clear();
            FIRESTORM_WARNED_PLAYERS.clear();
            if (mechanicsEra == ClimateEra.DEEP_FREEZE
                    || mechanicsEra == ClimateEra.COLD) {
                for (ServerPlayerEntity player : players) {
                    if (player.getEntityWorld() == world) {
                        player.extinguish();
                    }
                }
            }
            lastEraKey = eraKey;
        }

        boolean starAboveHorizon = hasStarAboveHorizon(starElevations)
                && directLightContribution > 0.01;
        activeCropWorld = world;
        activeCropEra = mechanicsEra;
        activeCropActualEra = actualEra;
        cropDirectSunlight = starAboveHorizon;

        Set<UUID> onlinePlayers = serverTick % 200L == 0L ? new HashSet<>() : null;

        for (ServerPlayerEntity player : players) {
            UUID playerId = player.getUuid();
            boolean respawnProtected = tickRespawnProtection(playerId);
            if (player.getEntityWorld() != world) {
                continue;
            }

            if (onlinePlayers != null) {
                onlinePlayers.add(playerId);
            }

            if (respawnProtected) {
                clearExposure(playerId);
                CHAOS_EXPOSURE.remove(playerId);
                continue;
            }

            boolean skyExposed = starAboveHorizon
                    && world.isSkyVisible(player.getBlockPos());
            boolean underground = isUnderground(world, player.getBlockPos());

            switch (mechanicsEra) {
                case DEEP_FREEZE -> applyDeepFreeze(world, player, underground, serverTick);
                case COLD -> applyCold(
                        world,
                        player,
                        world.isSkyVisible(player.getBlockPos()),
                        serverTick
                );
                case STABLE -> clearExposure(playerId);
                case HEAT -> applyHeat(world, player, skyExposed, directLightContribution);
                case FIRESTORM -> {
                    // CHAOS HOT replaces FIRESTORM's instant ignition loop with its
                    // own warning-and-damage exposure, while retaining scalding water.
                    if (actualEra != ClimateEra.CHAOS) {
                        applyFirestorm(world, player, skyExposed && directLightContribution >= 0.3);
                    }
                    applyScaldingWater(world, player);
                }
                case CHAOS -> { }
            }
            if (actualEra == ClimateEra.CHAOS && chaosPhase == ChaosPhase.HOT) {
                applyChaos(world, player, underground);
            } else {
                CHAOS_EXPOSURE.remove(playerId);
            }
        }

        if (onlinePlayers != null) {
            HEAT_SHELTER_CACHE.keySet().retainAll(onlinePlayers);
            FIRESTORM_EXPOSURE_TICKS.keySet().retainAll(onlinePlayers);
            FIRESTORM_WARNED_PLAYERS.retainAll(onlinePlayers);
            CHAOS_EXPOSURE.keySet().retainAll(onlinePlayers);
        }
    }

    /**
     * Applies climate damage to mature crops and pumpkin/melon fruit while the
     * bounded server-side surface sampler visits their columns. This avoids
     * changing hasRandomTicks after chunks have cached their tickable sections.
     *
     * @return true when the block is a climate-managed mature crop or gourd
     */
    public static boolean handleSurfaceCropBlock(
            ServerWorld world,
            BlockState state,
            BlockPos pos,
            Random random
    ) {
        if (activeCropWorld == null
                || !world.getRegistryKey().equals(activeCropWorld.getRegistryKey())
                || !world.getRegistryKey().equals(World.OVERWORLD)) {
            return false;
        }

        boolean gourd = state.isOf(Blocks.PUMPKIN) || state.isOf(Blocks.MELON)
                || state.isOf(Blocks.SWEET_BERRY_BUSH);
        boolean matureCrop = state.getBlock() instanceof CropBlock crop && crop.isMature(state);
        if ((!gourd && !matureCrop)
                || activeCropEra == ClimateEra.STABLE
                || activeCropEra == ClimateEra.COLD) {
            return false;
        }

        if (activeCropEra == ClimateEra.DEEP_FREEZE && hasGreenhouseLight(world, pos)) {
            return true;
        }

        boolean underground = isUnderground(world, pos);
        if (gourd && underground) {
            return true;
        }
        if ((activeCropEra == ClimateEra.DEEP_FREEZE || activeCropEra == ClimateEra.CHAOS)
                && underground) {
            return true;
        }

        boolean inDirectSunlight = cropDirectSunlight && world.isSkyVisible(pos);
        boolean wither = activeCropActualEra == ClimateEra.CHAOS
                ? (inDirectSunlight || world.getLightLevel(LightType.SKY, pos) >= 8)
                    && random.nextInt(10) < 9
                : switch (activeCropEra) {
            case DEEP_FREEZE -> random.nextInt(10) < 9;
            case HEAT -> false;
            case FIRESTORM -> inDirectSunlight && random.nextInt(10) < 9;
            case CHAOS -> (inDirectSunlight
                    || world.getLightLevel(LightType.SKY, pos) >= 8)
                    && random.nextInt(10) < 9;
            case COLD, STABLE -> false;
        };

        if (wither) {
            witherCrop(world, pos);
        }
        return true;
    }

    public static boolean handleCropRandomTick(
            ServerWorld world,
            BlockPos pos,
            Random random
    ) {
        BlockState cropState = world.getBlockState(pos);
        if (cropState.getBlock() instanceof CropBlock crop && crop.isMature(cropState)) {
            // Mature crops are handled once by the bounded climate surface sampler.
            return false;
        }
        if (!stopsGrowth(world, pos)) {
            return false;
        }
        if (killsCrops(world, pos) && random.nextInt(10) < 9) {
            witherCrop(world, pos);
        }
        return true;
    }

    /**
     * Whether the climate stops plants growing at this place. Greenhouses and
     * deep underground farms are spared from frost and CHAOS; in the hot eras
     * anything out of sight of the sky grows as usual.
     */
    public static boolean stopsGrowth(ServerWorld world, BlockPos pos) {
        if (activeCropWorld == null
                || !World.OVERWORLD.equals(world.getRegistryKey())
                || !world.getRegistryKey().equals(activeCropWorld.getRegistryKey())) {
            return false;
        }
        ClimateEra era = activeCropActualEra == ClimateEra.CHAOS
                ? ClimateEra.CHAOS : activeCropEra;
        return switch (era) {
            case STABLE -> false;
            case HEAT, FIRESTORM -> world.isSkyVisible(pos);
            case COLD, DEEP_FREEZE, CHAOS ->
                    !isUnderground(world, pos) && !hasGreenhouseLight(world, pos);
        };
    }

    /** Frost and fire also destroy the harvest; ask only where growth is stopped. */
    public static boolean killsCrops(ServerWorld world, BlockPos pos) {
        boolean inDirectSunlight = cropDirectSunlight && world.isSkyVisible(pos);
        if (activeCropActualEra == ClimateEra.CHAOS) {
            return inDirectSunlight || world.getLightLevel(LightType.SKY, pos) >= 8;
        }
        return switch (activeCropEra) {
            case DEEP_FREEZE -> true;
            case FIRESTORM -> inDirectSunlight;
            default -> false;
        };
    }

    private static boolean hasGreenhouseLight(ServerWorld world, BlockPos pos) {
        if (world.getLightLevel(LightType.BLOCK, pos) >= 8) {
            return true;
        }
        for (Direction direction : Direction.values()) {
            if (world.getLightLevel(LightType.BLOCK, pos.offset(direction)) >= 8) {
                return true;
            }
        }
        return false;
    }

    private static void witherCrop(ServerWorld world, BlockPos pos) {
        world.setBlockState(pos, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
    }

    private static void applyDeepFreeze(
            ServerWorld world,
            ServerPlayerEntity player,
            boolean underground,
            long serverTick
    ) {
        UUID playerId = player.getUuid();
        if (underground || player.isSpectator()) {
            return;
        }

        if (serverTick % 20L == 0L || !HEAT_SHELTER_CACHE.containsKey(playerId)) {
            HEAT_SHELTER_CACHE.put(playerId, isNearHeatSource(world, player.getBlockPos()));
        }

        if (Boolean.TRUE.equals(HEAT_SHELTER_CACHE.get(playerId))) {
            return;
        }

        int leatherPieces = countLeatherArmor(player);
        // Vanilla drains two frozen ticks per tick outside powder snow regardless
        // of armor. Leather protection is evaluated separately by PlayerEntity.canFreeze();
        // a single leather armor piece is enough to prevent vanilla freeze damage.
        int freezeIncrease = Math.max(2, 3 - leatherPieces / 2);
        int freezeTarget = player.getMinFreezeDamageTicks() + 2;
        int nextFrozenTicks = Math.min(
                freezeTarget,
                player.getFrozenTicks() + freezeIncrease
        );
        player.setFrozenTicks(nextFrozenTicks);
    }

    private static void applyCold(
            ServerWorld world,
            ServerPlayerEntity player,
            boolean skyExposed,
            long serverTick
    ) {
        if (!skyExposed) {
            return;
        }

        UUID playerId = player.getUuid();
        if (serverTick % 20L == 0L || !HEAT_SHELTER_CACHE.containsKey(playerId)) {
            HEAT_SHELTER_CACHE.put(playerId, isNearHeatSource(world, player.getBlockPos()));
        }

        if (!hasAnyArmor(player)) {
            refreshEffect(player, StatusEffects.HUNGER, 0);
        }

        // COLD no longer applies mining fatigue. Leather armor or a nearby
        // active heat source cancels its movement penalty, just as in DEEP_FREEZE.
        if (countLeatherArmor(player) == 0
                && !Boolean.TRUE.equals(HEAT_SHELTER_CACHE.get(playerId))) {
            refreshEffect(player, StatusEffects.SLOWNESS, 0);
        }
    }

    private static void applyHeat(
            ServerWorld world,
            ServerPlayerEntity player,
            boolean inDirectSunlight,
            double directLightContribution
    ) {
        UUID playerId = player.getUuid();
        if (player.isDead() || player.isCreative() || player.isSpectator()) {
            HEAT_STATES.remove(playerId);
            return;
        }

        HeatState state = HEAT_STATES.computeIfAbsent(playerId, ignored -> new HeatState());
        int metalPieces = countMetalArmor(player);
        boolean exposedToHeat = inDirectSunlight && directLightContribution >= 0.7;

        applySunStroke(player, state, exposedToHeat);
        applyHotGround(world, player, state, exposedToHeat);

        if (player.isTouchingWaterOrRain()) {
            state.load = 0;
        } else if (exposedToHeat && metalPieces > 0) {
            state.load = Math.min(3600, state.load + metalPieces);
        } else {
            state.load = Math.max(0, state.load - 16);
        }

        if (exposedToHeat && metalPieces > 0) {
            refreshEffect(player, StatusEffects.SLOWNESS, 0);
        }

        // Sprinting is the only source of HEAT-related exhaustion; walking is unaffected.
        if (exposedToHeat && player.isSprinting()) {
            player.addExhaustion(0.014F);
        }

        if (state.load >= 2400 && !state.warned) {
            ShortMessages.send(player, Text.translatable("message.threebodyworld.climate.heat_warning"));
            state.warned = true;
        } else if (state.load == 0) {
            state.warned = false;
        }

        if (state.load == 3600) {
            if (++state.damageTimer >= 80) {
                state.damageTimer = 0;
                if (player.getHealth() > 6.0F) {
                    player.damage(world, world.getDamageSources().onFire(), 1.0F);
                    if (player.getHealth() < 6.0F) {
                        player.setHealth(6.0F);
                    }
                }
            }
        } else if (state.damageTimer > 0) {
            state.damageTimer--;
        }
    }

    /**
     * A bare head in direct sun brings nether-portal style nausea. Water and
     * milk relieve it for a while; any helmet prevents it.
     */
    private static void applySunStroke(
            ServerPlayerEntity player,
            HeatState state,
            boolean exposedToHeat
    ) {
        boolean helmet = player.getEquippedStack(EquipmentSlot.HEAD).isIn(ItemTags.HEAD_ARMOR);
        if (player.isTouchingWaterOrRain()) {
            state.sunReliefTicks = Math.max(state.sunReliefTicks, WATER_RELIEF_TICKS);
        }

        if (helmet || state.sunReliefTicks > 0) {
            if (state.dizzy) {
                player.removeStatusEffect(StatusEffects.NAUSEA);
                state.dizzy = false;
            }
            state.bareHeadTicks = 0;
            if (state.sunReliefTicks > 0 && !player.isTouchingWaterOrRain()) {
                state.sunReliefTicks--;
            }
            return;
        }

        if (!exposedToHeat) {
            // In shade the remaining nausea simply runs out.
            state.bareHeadTicks = 0;
            return;
        }

        if (state.bareHeadTicks < SUN_STROKE_DELAY_TICKS) {
            state.bareHeadTicks++;
            return;
        }

        StatusEffectInstance current = player.getStatusEffect(StatusEffects.NAUSEA);
        if (current == null || current.getDuration() <= 100) {
            if (!state.dizzy) {
                ShortMessages.send(player, Text.translatable("message.threebodyworld.climate.sun_stroke"));
            }
            // Visible particles, so that milk can remove it.
            player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.NAUSEA, SUN_STROKE_EFFECT_TICKS, 0, false, true, true));
            state.dizzy = true;
        }
    }

    /** Sunlit ground slowly burns bare feet, never below three hearts. */
    private static void applyHotGround(
            ServerWorld world,
            ServerPlayerEntity player,
            HeatState state,
            boolean exposedToHeat
    ) {
        if (!exposedToHeat
                || player.isTouchingWaterOrRain()
                || player.getEquippedStack(EquipmentSlot.FEET).isIn(ItemTags.FOOT_ARMOR)) {
            state.bareFootTicks = 0;
            return;
        }
        if (!player.isOnGround() || player.hasVehicle()
                || ++state.bareFootTicks < HOT_GROUND_INTERVAL_TICKS) {
            return;
        }
        state.bareFootTicks = 0;
        if (player.getHealth() > 6.0F
                && player.damage(world, world.getDamageSources().hotFloor(), 1.0F)) {
            ShortMessages.send(player, Text.translatable("message.threebodyworld.climate.hot_ground"));
        }
    }

    /** Milk gives a while of relief from the sun stroke. */
    public static void onEffectsCleared(LivingEntity entity) {
        HeatState state = HEAT_STATES.get(entity.getUuid());
        if (state != null) {
            state.sunReliefTicks = MILK_RELIEF_TICKS;
            state.dizzy = false;
        }
    }

    private static void applyFirestorm(
            ServerWorld world,
            ServerPlayerEntity player,
            boolean inDirectSunlight
    ) {
        UUID playerId = player.getUuid();
        if (!inDirectSunlight || player.hasStatusEffect(StatusEffects.FIRE_RESISTANCE)) {
            clearFirestormExposure(playerId);
            return;
        }

        int exposureTicks = FIRESTORM_EXPOSURE_TICKS.getOrDefault(playerId, 0) + 1;
        FIRESTORM_EXPOSURE_TICKS.put(playerId, exposureTicks);

        if (exposureTicks == FIRESTORM_WARNING_TICKS
                && FIRESTORM_WARNED_PLAYERS.add(playerId)) {
            ShortMessages.send(player, Text.translatable("message.threebodyworld.climate.exposure_warning"));
            world.playSound(
                    null,
                    player.getX(),
                    player.getY(),
                    player.getZ(),
                    SoundEvents.BLOCK_FIRE_AMBIENT,
                    SoundCategory.PLAYERS,
                    0.75F,
                    0.85F + player.getRandom().nextFloat() * 0.3F
            );
            world.spawnParticles(
                    ParticleTypes.SMOKE,
                    player.getX(),
                    player.getY() + 1.0,
                    player.getZ(),
                    7,
                    0.22,
                    0.28,
                    0.22,
                    0.015
            );
        }

        if (exposureTicks >= FIRESTORM_IGNITION_TICKS
                && (exposureTicks - FIRESTORM_IGNITION_TICKS)
                % FIRESTORM_REIGNITE_INTERVAL_TICKS == 0) {
            player.setOnFireFor(5);
        }
    }

    /**
     * Applies FIRESTORM scalding damage to players swimming in shallow water
     * exposed to the open sky. The check is server-authoritative and deliberately
     * uses the normal on-fire damage type so vanilla fire resistance and Fire
     * Protection enchantments retain their standard mitigation behavior.
     */
    private static void applyScaldingWater(ServerWorld world, ServerPlayerEntity player) {
        if (!player.isTouchingWater()
                || player.age % 20 != 0
                || player.isCreative()
                || player.isSpectator()
                || player.hasVehicle()
                || player.hasStatusEffect(StatusEffects.FIRE_RESISTANCE)) {
            return;
        }

        // Follow the water column upward. Water deeper than three blocks is a
        // cool refuge; a covered water column is also safe.
        BlockPos.Mutable pos = player.getBlockPos().mutableCopy();
        for (int depth = 0; depth < 3
                && world.getFluidState(pos).isIn(FluidTags.WATER); depth++) {
            pos.move(Direction.UP);
        }

        if (world.getFluidState(pos).isIn(FluidTags.WATER) || !world.isSkyVisible(pos)) {
            return;
        }

        if (player.damage(world, world.getDamageSources().onFire(), 1.0F)) {
            world.spawnParticles(
                    ParticleTypes.CLOUD,
                    player.getX(),
                    player.getY() + 1.0,
                    player.getZ(),
                    6,
                    0.3,
                    0.3,
                    0.3,
                    0.01
            );
        }
    }

    private static void applyChaos(
            ServerWorld world,
            ServerPlayerEntity player,
            boolean underground
    ) {
        UUID playerId = player.getUuid();
        if (player.isDead() || player.isCreative() || player.isSpectator()) {
            CHAOS_EXPOSURE.remove(playerId);
            return;
        }

        // HOT is dangerous even at night: direct stellar illumination is not required.
        // A sufficiently deep shelter with a substantial solid roof remains safe.
        BlockPos playerPos = player.getBlockPos();
        boolean exposed = !underground && (world.isSkyVisible(playerPos)
                || world.getLightLevel(LightType.SKY, playerPos) >= 8);
        if (!exposed) {
            CHAOS_EXPOSURE.remove(playerId);
            return;
        }

        ChaosExposureState state = CHAOS_EXPOSURE.computeIfAbsent(
                playerId,
                ignored -> new ChaosExposureState()
        );
        state.exposureTicks++;

        if (state.exposureTicks == 1) {
            ShortMessages.send(player, Text.translatable("message.threebodyworld.chaos.exposure_warning"));
            world.playSound(
                    null,
                    player.getX(),
                    player.getY(),
                    player.getZ(),
                    SoundEvents.BLOCK_FIRE_AMBIENT,
                    SoundCategory.PLAYERS,
                    0.9F,
                    0.65F + player.getRandom().nextFloat() * 0.2F
            );
        }

        if (state.exposureTicks >= CHAOS_WARNING_TICKS
                && (state.exposureTicks - CHAOS_WARNING_TICKS) % CHAOS_DAMAGE_INTERVAL_TICKS == 0) {
            // Direct heat damage plus Wither I gives a healthy, unprotected player
            // roughly 10-15 seconds to escape after the initial warning.
            player.damage(world, world.getDamageSources().onFire(), CHAOS_DAMAGE_PER_INTERVAL);
            refreshEffect(player, StatusEffects.WITHER, 0);
            world.spawnParticles(
                    ParticleTypes.FLAME,
                    player.getX(),
                    player.getY() + 1.0,
                    player.getZ(),
                    5,
                    0.25,
                    0.35,
                    0.25,
                    0.015
            );
        }
    }

    private static boolean tickRespawnProtection(UUID playerId) {
        Integer remaining = RESPAWN_PROTECTION_TICKS.get(playerId);
        if (remaining == null || remaining <= 0) {
            RESPAWN_PROTECTION_TICKS.remove(playerId);
            return false;
        }
        if (remaining == 1) {
            RESPAWN_PROTECTION_TICKS.remove(playerId);
        } else {
            RESPAWN_PROTECTION_TICKS.put(playerId, remaining - 1);
        }
        return true;
    }

    static void onPlayerRespawn(ServerPlayerEntity player) {
        RESPAWN_PROTECTION_TICKS.put(player.getUuid(), RESPAWN_PROTECTION_DURATION);
        CHAOS_EXPOSURE.remove(player.getUuid());
    }

    private static void refreshEffect(
            ServerPlayerEntity player,
            RegistryEntry<net.minecraft.entity.effect.StatusEffect> effect,
            int amplifier
    ) {
        StatusEffectInstance current = player.getStatusEffect(effect);
        if (current == null
                || current.getDuration() <= 20
                || current.getAmplifier() < amplifier) {
            player.addStatusEffect(
                    new StatusEffectInstance(
                            effect,
                            STATUS_REFRESH_TICKS,
                            amplifier,
                            true,
                            true,
                            true
                    )
            );
        }
    }

    private static boolean hasStarAboveHorizon(double[] elevations) {
        for (double elevation : elevations) {
            if (elevation > 0.0) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNearHeatSource(ServerWorld world, BlockPos center) {
        BlockPos.Mutable mutable = new BlockPos.Mutable();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dy = -4; dy <= 4; dy++) {
                for (int dz = -4; dz <= 4; dz++) {
                    if (dx * dx + dy * dy + dz * dz > 16) {
                        continue;
                    }

                    mutable.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    BlockState state = world.getBlockState(mutable);
                    if (isHeatSource(state)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isHeatSource(BlockState state) {
        if (state.isOf(Blocks.CAMPFIRE) || state.isOf(Blocks.SOUL_CAMPFIRE)) {
            return state.get(CampfireBlock.LIT);
        }
        if (state.isOf(Blocks.FURNACE)
                || state.isOf(Blocks.BLAST_FURNACE)
                || state.isOf(Blocks.SMOKER)) {
            return state.get(AbstractFurnaceBlock.LIT);
        }
        return state.isOf(Blocks.LAVA);
    }

    private static boolean isUnderground(World world, BlockPos pos) {
        int surface = world.getTopY(
                Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                pos.getX(),
                pos.getZ()
        );
        if (surface - pos.getY() <= 12) {
            return false;
        }

        // A single unusually tall block must not create a false underground refuge.
        // Require at least eight solid blocks in the vertical roof column above the head.
        int solidBlocksAboveHead = 0;
        int scanEndY = Math.min(surface, pos.getY() + 25);
        BlockPos.Mutable scanPos = new BlockPos.Mutable(pos.getX(), pos.getY() + 2, pos.getZ());
        for (int y = pos.getY() + 2; y <= scanEndY; y++) {
            scanPos.setY(y);
            if (world.getBlockState(scanPos).isSolidBlock(world, scanPos)) {
                solidBlocksAboveHead++;
                if (solidBlocksAboveHead >= 8) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int countLeatherArmor(ServerPlayerEntity player) {
        int count = 0;
        if (isAny(player.getEquippedStack(EquipmentSlot.HEAD), Items.LEATHER_HELMET)) count++;
        if (isAny(player.getEquippedStack(EquipmentSlot.CHEST), Items.LEATHER_CHESTPLATE)) count++;
        if (isAny(player.getEquippedStack(EquipmentSlot.LEGS), Items.LEATHER_LEGGINGS)) count++;
        if (isAny(player.getEquippedStack(EquipmentSlot.FEET), Items.LEATHER_BOOTS)) count++;
        return count;
    }

    private static boolean hasAnyArmor(ServerPlayerEntity player) {
        return !player.getEquippedStack(EquipmentSlot.HEAD).isEmpty()
                || !player.getEquippedStack(EquipmentSlot.CHEST).isEmpty()
                || !player.getEquippedStack(EquipmentSlot.LEGS).isEmpty()
                || !player.getEquippedStack(EquipmentSlot.FEET).isEmpty();
    }

    private static int countMetalArmor(ServerPlayerEntity player) {
        int count = 0;
        if (isMetal(player.getEquippedStack(EquipmentSlot.HEAD))) count++;
        if (isMetal(player.getEquippedStack(EquipmentSlot.CHEST))) count++;
        if (isMetal(player.getEquippedStack(EquipmentSlot.LEGS))) count++;
        if (isMetal(player.getEquippedStack(EquipmentSlot.FEET))) count++;
        return count;
    }

    private static boolean isMetal(ItemStack stack) {
        return isAny(stack,
                Items.CHAINMAIL_HELMET, Items.IRON_HELMET, Items.GOLDEN_HELMET,
                Items.DIAMOND_HELMET, Items.NETHERITE_HELMET, Items.COPPER_HELMET,
                Items.CHAINMAIL_CHESTPLATE, Items.IRON_CHESTPLATE, Items.GOLDEN_CHESTPLATE,
                Items.DIAMOND_CHESTPLATE, Items.NETHERITE_CHESTPLATE, Items.COPPER_CHESTPLATE,
                Items.CHAINMAIL_LEGGINGS, Items.IRON_LEGGINGS, Items.GOLDEN_LEGGINGS,
                Items.DIAMOND_LEGGINGS, Items.NETHERITE_LEGGINGS, Items.COPPER_LEGGINGS,
                Items.CHAINMAIL_BOOTS, Items.IRON_BOOTS, Items.GOLDEN_BOOTS,
                Items.DIAMOND_BOOTS, Items.NETHERITE_BOOTS, Items.COPPER_BOOTS);
    }

    private static boolean isAny(ItemStack stack, net.minecraft.item.Item... items) {
        for (net.minecraft.item.Item item : items) {
            if (stack.isOf(item)) {
                return true;
            }
        }
        return false;
    }

    static void onPlayerDisconnect(UUID playerId) {
        HEAT_STATES.remove(playerId);
        HEAT_SHELTER_CACHE.remove(playerId);
        CHAOS_EXPOSURE.remove(playerId);
        RESPAWN_PROTECTION_TICKS.remove(playerId);
        clearFirestormExposure(playerId);
    }

    static void reset() {
        HEAT_SHELTER_CACHE.clear();
        HEAT_STATES.clear();
        FIRESTORM_EXPOSURE_TICKS.clear();
        FIRESTORM_WARNED_PLAYERS.clear();
        CHAOS_EXPOSURE.clear();
        RESPAWN_PROTECTION_TICKS.clear();
        lastEraKey = Long.MIN_VALUE;
        activeCropWorld = null;
        activeCropEra = ClimateEra.STABLE;
        activeCropActualEra = ClimateEra.STABLE;
        cropDirectSunlight = false;
    }

    private static void clearExposure(UUID playerId) {
        HEAT_SHELTER_CACHE.remove(playerId);
        HEAT_STATES.remove(playerId);
        clearFirestormExposure(playerId);
        CHAOS_EXPOSURE.remove(playerId);
    }

    private static void clearFirestormExposure(UUID playerId) {
        FIRESTORM_EXPOSURE_TICKS.remove(playerId);
        FIRESTORM_WARNED_PLAYERS.remove(playerId);
    }
}
