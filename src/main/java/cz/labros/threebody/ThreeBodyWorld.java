package cz.labros.threebody;

import cz.labros.threebody.network.CelestialSyncPayload;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import com.mojang.brigadier.arguments.StringArgumentType;
import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;
import net.minecraft.world.World;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.List;

public final class ThreeBodyWorld implements ModInitializer {
    public static final String MOD_ID = "threebodyworld";
    public static final String BUILD_ID = BuildInfo.BUILD_ID;
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    private static volatile ClimateEra activeClimateEra = ClimateEra.STABLE;
    private static volatile ClimateEra activeClimateMechanics = ClimateEra.STABLE;
    private static volatile ChaosPhase activeChaosPhase = ChaosPhase.NONE;

    /** DEEP_FREEZE, FIRESTORM and CHAOS. */
    public static boolean isClimateExtreme() {
        return activeClimateEra == ClimateEra.CHAOS
                || activeClimateMechanics == ClimateEra.DEEP_FREEZE
                || activeClimateMechanics == ClimateEra.FIRESTORM;
    }

    public static ClimateEra activeClimateEra() {
        return activeClimateEra;
    }

    public static ClimateEra activeClimateMechanics() {
        return activeClimateMechanics;
    }

    public static ChaosPhase activeChaosPhase() {
        return activeChaosPhase;
    }

    private ThreeBodySimulation simulation;
    private OrbitState orbitState;
    private long initializedWorldSeed = Long.MIN_VALUE;
    private double planetRotationRadians = 0.0;

    private static final PersistentStateType<OrbitState> ORBIT_STATE_TYPE =
            new PersistentStateType<>(
                    "threebodyworld_orbit",
                    OrbitState::new,
                    OrbitState.CODEC,
                    null
            );

    private final ClimateState climate = new ClimateState();
    private final ChaosCycle chaosCycle = new ChaosCycle();
    private ClimateEra forcedClimateEra;
    private ClimateEra warnedCandidateEra;
    private ClimateEra announcedEra;
    private long tickCounter = 0;
    private static final double TIME_SCALE = 1.0;
    private static final int ORBIT_SUBSTEPS_PER_TICK = 20;
    private static final double ORBIT_DT = 0.000046;
    private static final double PLANET_ROTATION_PERIOD_TICKS = 24000.0;
    private static final double PLANET_ROTATION_PER_TICK =
            (Math.PI * 2.0) / PLANET_ROTATION_PERIOD_TICKS;
    private static final double TWILIGHT_LIMIT_DEGREES = 12.0;
    private static final double DIRECT_ELEVATION_FULL_DEGREES = 20.0;

    @Override
    public void onInitialize() {
        LOGGER.info(
                "Three Body World initialized [build={}] (simulation time scale: {}x)",
                BUILD_ID,
                TIME_SCALE
        );

        PayloadTypeRegistry.playS2C().register(
                CelestialSyncPayload.ID,
                CelestialSyncPayload.CODEC
        );

        // A mod initializer can outlive an integrated-server session. Reset only
        // transient runtime data at server lifecycle boundaries; the orbit itself
        // remains stored in the world's PersistentState and is restored on first tick.
        ServerLifecycleEvents.SERVER_STARTED.register(server -> resetRuntimeState());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            ChaosGravityController.clear(server.getPlayerManager().getPlayerList());
            ChaosFloatingBlockController.clear();
            resetRuntimeState();
        });
        DryOakDrops.register();
        ShortMessages.register();

        ServerEntityEvents.ENTITY_LOAD.register(
                (entity, world) -> {
                    ChaosFloatingBlockController.onEntityLoad(entity);
                    LightningGlass.onEntityLoad(entity, world);
                });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                GuideBook.giveOnce(handler.player));

        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            GuideBook.keepMark(oldPlayer, newPlayer);
            if (!alive) {
                ClimateEffects.onPlayerRespawn(newPlayer);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                ClimateEffects.onPlayerDisconnect(handler.player.getUuid()));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(
                        literal("climate")
                                .requires(net.minecraft.server.command.CommandManager.requirePermissionLevel(
                                        net.minecraft.server.command.CommandManager.GAMEMASTERS_CHECK
                                ))
                                .then(literal("era")
                                        .then(literal("set")
                                                .then(argument("era", StringArgumentType.word())
                                                        .suggests((context, builder) ->
                                                                net.minecraft.command.CommandSource.suggestMatching(
                                                                        Arrays.stream(ClimateEra.values())
                                                                                .map(Enum::name),
                                                                        builder
                                                                )
                                                        )
                                                        .executes(context -> {
                                                            String requestedEra =
                                                                    StringArgumentType.getString(context, "era");
                                                            final ClimateEra selectedEra;
                                                            try {
                                                                selectedEra = ClimateEra.valueOf(
                                                                        requestedEra.toUpperCase(java.util.Locale.ROOT)
                                                                );
                                                            } catch (IllegalArgumentException exception) {
                                                                context.getSource().sendError(
                                                                        Text.translatable("command.threebodyworld.climate.unknown_era", requestedEra)
                                                                );
                                                                return 0;
                                                            }

                                                            forcedClimateEra = selectedEra;
                                                            context.getSource().sendFeedback(
                                                                    () -> Text.translatable("command.threebodyworld.climate.set", selectedEra.name()),
                                                                    true
                                                            );
                                                            return 1;
                                                        })
                                                )
                                        )
                                        .then(literal("clear")
                                                .executes(context -> {
                                                    ClimateEra previousEra = forcedClimateEra;
                                                    forcedClimateEra = null;
                                                    context.getSource().sendFeedback(
                                                            () -> previousEra == null
                                                                    ? Text.translatable(
                                                                            "command.threebodyworld.climate.clear.not_active"
                                                                    )
                                                                    : Text.translatable(
                                                                            "command.threebodyworld.climate.clear.done",
                                                                            climate.era().name()
                                                                    ),
                                                            true
                                                    );
                                                    return 1;
                                                })
                                        )
                                        .then(literal("phase")
                                                .then(literal("next")
                                                        .executes(context -> {
                                                            ClimateEra era = getEffectiveClimateEra();
                                                            if (era != ClimateEra.CHAOS) {
                                                                context.getSource().sendError(
                                                                        Text.translatable("command.threebodyworld.climate.phase.not_chaos")
                                                                );
                                                                return 0;
                                                            }
                                                            activeChaosPhase = chaosCycle.advance(true, context.getSource().getWorld().getRandom());
                                                            activeClimateMechanics = activeChaosPhase.mechanics(era);
                                                            broadcastClimateMessage(
                                                                    context.getSource().getServer(),
                                                                    getChaosPhaseMessage(activeChaosPhase)
                                                            );
                                                            context.getSource().sendFeedback(
                                                                    () -> Text.literal("CHAOS phase: " + activeChaosPhase.name()),
                                                                    true
                                                            );
                                                            return 1;
                                                        })
                                                )
                                        )
                                        .then(literal("guide")
                                                .executes(context -> {
                                                    var player = context.getSource().getPlayer();
                                                    if (player == null) {
                                                        return 0;
                                                    }
                                                    GuideBook.give(player);
                                                    return 1;
                                                })
                                        )
                                        .then(literal("status")
                                                .executes(context -> {
                                                    ClimateEra effectiveEra = getEffectiveClimateEra();
                                                    Text overrideStatus = forcedClimateEra == null
                                                            ? Text.translatable(
                                                                    "command.threebodyworld.climate.override.disabled"
                                                            )
                                                            : Text.translatable(
                                                                    "command.threebodyworld.climate.override.enabled",
                                                                    forcedClimateEra.name()
                                                            );
                                                    context.getSource().sendFeedback(
                                                            () -> Text.translatable(
                                                                    "command.threebodyworld.climate.status",
                                                                    effectiveEra.name(),
                                                                    climate.era().name(),
                                                                    climate.candidateEra().name(),
                                                                    overrideStatus,
                                                                    activeChaosPhase.name(),
                                                                    activeClimateMechanics.name()
                                                            ),
                                                            false
                                                    );
                                                    return 1;
                                                })
                                        )
                                )
                )
        );

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            tickCounter++;

            ServerWorld overworld = server.getWorld(World.OVERWORLD);
            if (overworld == null) return;

            if (simulation == null ||
                    initializedWorldSeed != overworld.getSeed()) {

                initializedWorldSeed = overworld.getSeed();
                orbitState = overworld.getPersistentStateManager()
                        .getOrCreate(ORBIT_STATE_TYPE);

                double[] savedOrbit =
                        orbitState.getOrbitForSeed(initializedWorldSeed);

                boolean restoredOrbit = savedOrbit != null
                        && ThreeBodySimulation.isRestorableState(savedOrbit);

                if (restoredOrbit) {
                    simulation = ThreeBodySimulation.fromState(savedOrbit);
                    planetRotationRadians = orbitState.planetRotationRadians();
                    LOGGER.info(
                            "Restored three-body orbit from saved world data (seed {})",
                            initializedWorldSeed
                    );
                } else {
                    simulation = ThreeBodySimulation.createDefault(
                            initializedWorldSeed
                    );
                    planetRotationRadians = morningRotation(
                            initializedWorldSeed,
                            overworld.getLevelProperties().getTime()
                    );

                    if (savedOrbit != null) {
                        LOGGER.warn(
                                "Discarded invalid or escaped saved three-body orbit and "
                                        + "created a safe default system (seed {})",
                                initializedWorldSeed
                        );
                    } else {
                        LOGGER.info(
                                "Created new three-body orbit for seed {}",
                                initializedWorldSeed
                        );
                    }

                    double initialMaximumElevation =
                            simulation.getMaximumSunElevationDegrees(
                                    planetRotationRadians,
                                    overworld.getLevelProperties().getTime()
                            );
                    LOGGER.info(
                            "Initialized seed-specific planetary phase [seed={}, "
                                    + "rotation={} rad, highest star elevation={} degrees]",
                            initializedWorldSeed,
                            planetRotationRadians,
                            initialMaximumElevation
                    );
                }

                climate.restore(
                        orbitState.climateThermalIndex(),
                        orbitState.climateRadiation(),
                        orbitState.climateEra(),
                        orbitState.climateCandidateEra(),
                        orbitState.climateStableTicks(),
                        orbitState.climateRecoveryTicks()
                );

                // Transition progress is persistent. If the warning threshold
                // was already reached before a restart, treat that candidate as
                // warned so reconnecting players do not receive duplicate alerts.
                warnedCandidateEra = climate.isTransitionWarningDue()
                        ? climate.candidateEra()
                        : null;
            }

            long worldTime = overworld.getLevelProperties().getTime();
            double scaledOrbitDt = ORBIT_DT * TIME_SCALE;
            for (int i = 0; i < ORBIT_SUBSTEPS_PER_TICK; i++) {
                simulation.advance(scaledOrbitDt);
            }

            // Advance the persistent planetary spin independently of the
            // chaotic stellar integration. One complete rotation takes 24,000
            // server ticks (20 minutes at 20 TPS), matching vanilla's day length.
            planetRotationRadians = Math.IEEEremainder(
                    planetRotationRadians + PLANET_ROTATION_PER_TICK,
                    Math.PI * 2.0
            );
            double planetRotation = planetRotationRadians;

            double[] elevations =
                    simulation.getSunElevationsDegrees(planetRotation, worldTime);

            // Visual illumination is the authoritative stellar sky-light input.
            // Each star's direct contribution now eases from zero at the horizon
            // to full projected irradiance at 20 degrees elevation.
            double twilightLightContribution =
                    getTwilightContribution(elevations, worldTime);


            // Publish one normalized light value for server-side environment
            // attributes. The raw contribution remains unchanged for climate
            // calculations and the legacy client sky-color transition.
            // Gameplay illumination intentionally excludes atmospheric
            // twilight. A star below the horizon may tint the visual sky, but
            // it must not activate daylight detectors or monster burning.
            double directLightContribution =
                    getDirectLightContribution(elevations, worldTime);
            SunLight.setServerIllumination(
                    overworld,
                    directLightContribution
            );

            activeClimateEra = getEffectiveClimateEra();
            ChaosPhase previousChaosPhase = activeChaosPhase;
            activeChaosPhase = chaosCycle.tick(activeClimateEra == ClimateEra.CHAOS, overworld.getRandom());
            activeClimateMechanics = activeChaosPhase.mechanics(activeClimateEra);
            if (activeChaosPhase != previousChaosPhase && activeChaosPhase != ChaosPhase.NONE) {
                broadcastClimateMessage(server, getChaosPhaseMessage(activeChaosPhase));
            }
            if (chaosCycle.isWarningDue()) {
                String upcoming = chaosCycle.upcoming().name().toLowerCase(java.util.Locale.ROOT);
                broadcastClimateMessage(server, Text.translatable(
                        "message.threebodyworld.chaos.warning." + upcoming));
                showTitle(server,
                        Text.translatable("title.threebodyworld.chaos." + upcoming),
                        Text.translatable("title.threebodyworld.chaos.in_ten_seconds"));
            }

            ClimateEffects.tick(
                    overworld,
                    server.getPlayerManager().getPlayerList(),
                    getEffectiveClimateEra(),
                    activeClimateMechanics,
                    activeChaosPhase,
                    elevations,
                    directLightContribution,
                    tickCounter
            );

            ClimateEnvironmentController.tick(
                    overworld,
                    server.getPlayerManager().getPlayerList(),
                    activeClimateMechanics,
                    tickCounter,
                    server.getPlayerManager().getViewDistance()
            );

            BurntTreeController.tick(overworld, tickCounter);

            ClimateMobController.tick(
                    overworld,
                    server.getPlayerManager().getPlayerList(),
                    activeClimateMechanics,
                    tickCounter
            );

            MoltenTerrainController.tick(
                    overworld,
                    server.getPlayerManager().getPlayerList(),
                    activeClimateMechanics,
                    tickCounter
            );
            CreeperHeatController.tick(overworld, activeClimateMechanics, tickCounter);
            FirestormTntController.tick(
                    overworld,
                    server.getPlayerManager().getPlayerList(),
                    activeClimateMechanics,
                    tickCounter
            );
            FirestormSpawnController.tick(
                    overworld,
                    server.getPlayerManager().getPlayerList(),
                    activeClimateMechanics,
                    tickCounter
            );

            ChaosDisasterController.tick(
                    overworld,
                    server.getPlayerManager().getPlayerList(),
                    getEffectiveClimateEra() == ClimateEra.CHAOS,
                    tickCounter
            );

            ChaosGravityController.tick(
                    overworld,
                    server.getPlayerManager().getPlayerList(),
                    getEffectiveClimateEra() == ClimateEra.CHAOS,
                    tickCounter
            );
            ChaosFloatingBlockController.tick(
                    overworld,
                    server.getPlayerManager().getPlayerList(),
                    ChaosGravityController.isActive()
            );

            // The vanilla world clock is intentionally left untouched. Its total
            // world age supplies the deterministic planetary-orbit phase, but the
            // clock is never driven by the simulated stars.

            {
                CelestialSyncPayload snapshot = new CelestialSyncPayload(
                        (float) simulation.getStarYawDegrees(0, planetRotation, worldTime),
                        (float) simulation.getStarPitchDegrees(0, planetRotation, worldTime),
                        (float) simulation.getApparentScale(0, worldTime),
                        (float) simulation.getStarYawDegrees(1, planetRotation, worldTime),
                        (float) simulation.getStarPitchDegrees(1, planetRotation, worldTime),
                        (float) simulation.getApparentScale(1, worldTime),
                        (float) simulation.getStarYawDegrees(2, planetRotation, worldTime),
                        (float) simulation.getStarPitchDegrees(2, planetRotation, worldTime),
                        (float) simulation.getApparentScale(2, worldTime),
                        (float) twilightLightContribution,
                        (float) planetRotation,
                        getEffectiveClimateEra().ordinal(),
                        activeChaosPhase.ordinal()
                );

                for (var player : server.getPlayerManager().getPlayerList()) {
                    ServerPlayNetworking.send(player, snapshot);
                }
            }

            if (tickCounter % 20 == 0) {
                ClimateEra previousEra = climate.era();
                ClimateEra previousCandidateEra = climate.candidateEra();

                climate.tick(simulation.getRadiationIndex(worldTime));

                ClimateEra currentEra = climate.era();
                ClimateEra currentCandidateEra = climate.candidateEra();

                if (currentCandidateEra == currentEra
                        || currentCandidateEra != previousCandidateEra) {
                    warnedCandidateEra = null;
                }

                if (climate.isTransitionWarningDue()
                        && warnedCandidateEra != currentCandidateEra) {
                    if (announceEra(server, currentCandidateEra, true)) {
                        warnedCandidateEra = currentCandidateEra;
                    }
                }

                if (currentEra != previousEra) {
                    warnedCandidateEra = null;
                }

                // Follows the era in force, so test commands are announced too.
                ClimateEra effectiveEra = getEffectiveClimateEra();
                if (announcedEra == null) {
                    announcedEra = effectiveEra;
                } else if (announcedEra != effectiveEra
                        && announceEra(server, effectiveEra, false)) {
                    announcedEra = effectiveEra;
                }
            }

            // Read-only diagnostics: these values never alter the physical simulation.
            if (tickCounter % 200 == 0 && LOGGER.isDebugEnabled()) {
                LOGGER.debug(
                        "Three-body diagnostics [build={}, seed={}]: minPairDistance={}, "
                                + "maxPairDistance={}, starDistance=[{},{},{}], "
                                + "elevation=[{},{},{}], irradiance=[{},{},{}], "
                                + "visualContribution=[{},{},{}], directElevationFactor=[{},{},{}], "
                                + "skyYaw=[{},{},{}], skyPitch=[{},{},{}], apparentScale=[{},{},{}], "
                                + "energy={}, momentumMagnitude={}, radiation={}, totalVisualIllumination={}",
                        BUILD_ID,
                        initializedWorldSeed,
                        simulation.getMinimumPairDistance(),
                        simulation.getMaximumPairDistance(),
                        simulation.getStarDistance(0, worldTime),
                        simulation.getStarDistance(1, worldTime),
                        simulation.getStarDistance(2, worldTime),
                        elevations[0], elevations[1], elevations[2],
                        simulation.getStarRadiationIndex(0, worldTime),
                        simulation.getStarRadiationIndex(1, worldTime),
                        simulation.getStarRadiationIndex(2, worldTime),
                        getStarTwilightContribution(0, elevations[0], worldTime),
                        getStarTwilightContribution(1, elevations[1], worldTime),
                        getStarTwilightContribution(2, elevations[2], worldTime),
                        smoothstep(0.0, DIRECT_ELEVATION_FULL_DEGREES, elevations[0]),
                        smoothstep(0.0, DIRECT_ELEVATION_FULL_DEGREES, elevations[1]),
                        smoothstep(0.0, DIRECT_ELEVATION_FULL_DEGREES, elevations[2]),
                        simulation.getStarYawDegrees(0, planetRotation, worldTime),
                        simulation.getStarYawDegrees(1, planetRotation, worldTime),
                        simulation.getStarYawDegrees(2, planetRotation, worldTime),
                        simulation.getStarPitchDegrees(0, planetRotation, worldTime),
                        simulation.getStarPitchDegrees(1, planetRotation, worldTime),
                        simulation.getStarPitchDegrees(2, planetRotation, worldTime),
                        simulation.getApparentScale(0, worldTime),
                        simulation.getApparentScale(1, worldTime),
                        simulation.getApparentScale(2, worldTime),
                        simulation.getTotalEnergy(),
                        simulation.getTotalLinearMomentumMagnitude(),
                        simulation.getRadiationIndex(worldTime),
                        twilightLightContribution
                );
            }

            // Orbit and climate are written as one PersistentState snapshot.
            // PersistentStateManager performs disk I/O during world saves;
            // markDirty here does not write a file every server tick.
            orbitState.update(
                    initializedWorldSeed,
                    simulation.saveState(),
                    planetRotationRadians,
                    climate
            );
        });
    }

    ClimateEra getEffectiveClimateEra() {
        return forcedClimateEra == null ? climate.era() : forcedClimateEra;
    }

    private boolean broadcastClimateMessage(
            net.minecraft.server.MinecraftServer server,
            Text message
    ) {
        if (server.getPlayerManager().getPlayerList().isEmpty()) {
            return false;
        }
        server.getPlayerManager().broadcast(message, false);
        return true;
    }

    /**
     * Says in chat what is coming and what to expect, and shows it large on the
     * screen of everyone in the Overworld.
     */
    private boolean announceEra(
            net.minecraft.server.MinecraftServer server,
            ClimateEra era,
            boolean coming
    ) {
        String id = era.name().toLowerCase(java.util.Locale.ROOT);
        if (!broadcastClimateMessage(server, Text.translatable(
                "message.threebodyworld.climate." + (coming ? "warning." : "changed.") + id))) {
            return false;
        }
        broadcastClimateMessage(server,
                Text.translatable("message.threebodyworld.climate.expect." + id));
        Text name = Text.translatable("era.threebodyworld." + id);
        if (coming) {
            showTitle(server, Text.translatable("title.threebodyworld.coming"), name);
        } else {
            showTitle(server, name, Text.translatable("title.threebodyworld.hint." + id));
        }
        return true;
    }

    private void showTitle(
            net.minecraft.server.MinecraftServer server,
            Text title,
            Text subtitle
    ) {
        for (var player : server.getPlayerManager().getPlayerList()) {
            if (World.OVERWORLD.equals(player.getEntityWorld().getRegistryKey())) {
                player.networkHandler.sendPacket(new TitleFadeS2CPacket(10, 80, 20));
                player.networkHandler.sendPacket(new SubtitleS2CPacket(subtitle));
                player.networkHandler.sendPacket(new TitleS2CPacket(title));
            }
        }
    }

    private Text getChaosPhaseMessage(ChaosPhase phase) {
        return Text.translatable("message.threebodyworld.chaos.phase." + phase.name().toLowerCase(java.util.Locale.ROOT));
    }

    private void resetRuntimeState() {
        ChaosFloatingBlockController.clear();
        BurntTreeController.clear();
        CreeperHeatController.reset();
        ClimateEffects.reset();
        ClimateEnvironmentController.reset();
        activeClimateEra = ClimateEra.STABLE;
        activeClimateMechanics = ClimateEra.STABLE;
        activeChaosPhase = ChaosPhase.NONE;
        chaosCycle.reset();
        simulation = null;
        orbitState = null;
        initializedWorldSeed = Long.MIN_VALUE;
        planetRotationRadians = 0.0;
        tickCounter = 0L;
        forcedClimateEra = null;
        warnedCandidateEra = null;
        announcedEra = null;
        climate.reset();
        SunLight.clearServerValues();
    }

    /**
     * Computes direct stellar illumination for gameplay systems.
     *
     * Unlike the visual twilight contribution, this value contains no
     * atmospheric scattering and no below-horizon floor. It is shared by the
     * server-authoritative daylight detector, gameplay sky-light level and
     * monster-burning checks through SunLight.
     */
    private double getDirectLightContribution(
            double[] elevations,
            long worldTime
    ) {
        double totalDirectIllumination = 0.0;
        for (int i = 0; i < elevations.length; i++) {
            double irradiance = Math.max(
                    0.0,
                    simulation.getStarRadiationIndex(i, worldTime)
            );
            double directElevationFactor = smoothstep(
                    0.0,
                    DIRECT_ELEVATION_FULL_DEGREES,
                    elevations[i]
            );
            double contribution = irradiance * directElevationFactor;
            if (i == 1) {
                contribution = Math.min(contribution, 0.15);
            }
            totalDirectIllumination += contribution;
        }
        return totalDirectIllumination;
    }

    /**
     * Selects a deterministic, seed-specific starting rotation in a rising
     * morning-light phase. All suitable phases are collected before one is
     * selected, so the result is not biased toward the first grid matches.
     */
    private double morningRotation(long seed, long worldTime) {
        java.util.Random random = new java.util.Random(seed ^ 0x5EED5A17L);
        double step = Math.PI * 2.0 / 360.0;
        double offset = random.nextDouble() * step;
        List<Double> mornings = new java.util.ArrayList<>();
        double fallback = 0.0;
        double gap = Double.POSITIVE_INFINITY;
        boolean hasRisingPhase = false;

        for (int i = 0; i < 360; i++) {
            double rotation = -Math.PI + offset + i * step;
            double now = getDirectLightContribution(
                    simulation.getSunElevationsDegrees(rotation, worldTime),
                    worldTime
            );
            double soon = getDirectLightContribution(
                    simulation.getSunElevationsDegrees(rotation + 0.15, worldTime),
                    worldTime
            );

            if (soon <= now) {
                continue;
            }

            hasRisingPhase = true;
            if (now >= 0.7 && now <= 2.5) {
                mornings.add(rotation);
            }

            double currentGap = Math.abs(now - 0.7);
            if (currentGap < gap) {
                gap = currentGap;
                fallback = rotation;
            }
        }

        if (!mornings.isEmpty()) {
            return mornings.get(random.nextInt(mornings.size()));
        }
        return hasRisingPhase ? fallback : 0.0;
    }

    private double getTwilightContribution(
            double[] elevations,
            long worldTime
    ) {
        double totalVisualIllumination = 0.0;
        for (int i = 0; i < elevations.length; i++) {
            totalVisualIllumination += getStarTwilightContribution(
                    i, elevations[i], worldTime
            );
        }
        return totalVisualIllumination;
    }

    private double getStarTwilightContribution(
            int starIndex,
            double elevation,
            long worldTime
    ) {
        double irradiance = Math.max(
                0.0,
                simulation.getStarRadiationIndex(starIndex, worldTime)
        );
        double directElevationFactor = smoothstep(
                0.0,
                DIRECT_ELEVATION_FULL_DEGREES,
                elevation
        );

        // Atmospheric scattering fades smoothly while a star descends through
        // the 12-degree band below the horizon. At the horizon it reaches its
        // full above-horizon scattering contribution.
        double atmosphericVisibility = smoothstep(
                -TWILIGHT_LIMIT_DEGREES,
                0.0,
                elevation
        );
        double atmosphericGlow =
                0.05 * Math.sqrt(irradiance) * atmosphericVisibility;

        if (starIndex == 1) {
            // Beta remains a restrained twilight source and cannot dominate
            // the sky as a full daylight source. Its floor fades below horizon.
            double betaDirect = Math.min(irradiance * directElevationFactor, 0.65);
            final double betaTwilightFloor = 0.10;
            final double betaTwilightMaximum = 0.15;
            double betaContribution = betaTwilightFloor
                    + Math.min(
                            betaTwilightMaximum - betaTwilightFloor,
                            betaDirect + atmosphericGlow
                    );
            return betaContribution * atmosphericVisibility;
        }

        // Alpha and Gamma use the same smooth horizon response. Distance sets
        // irradiance; elevation smoothly ramps its direct visual contribution
        // from zero at the horizon to full irradiance at 20 degrees.
        double directContribution = irradiance * directElevationFactor;
        return directContribution + atmosphericGlow;
    }

    private static double smoothstep(
            double edge0,
            double edge1,
            double value
    ) {
        double t = Math.max(0.0, Math.min(1.0,
                (value - edge0) / (edge1 - edge0)));
        return t * t * (3.0 - 2.0 * t);
    }

    /**
     * World-persistent storage for the three bodies' complete physical state.
     * Each body stores x, y, z, vx, vy and vz. Legacy 12-value 2D
     * snapshots are migrated by ThreeBodySimulation.fromState().
     */
    private static final class OrbitState extends PersistentState {
        private static final Codec<ClimateEra> CLIMATE_ERA_CODEC =
                Codec.STRING.xmap(ClimateEra::valueOf, ClimateEra::name);

        private static final Codec<OrbitState> CODEC =
                RecordCodecBuilder.create(instance ->
                        instance.group(
                                Codec.LONG.fieldOf("world_seed")
                                        .forGetter(state -> state.worldSeed),
                                Codec.DOUBLE.listOf().fieldOf("orbit")
                                        .forGetter(state -> state.orbit),
                                Codec.DOUBLE.optionalFieldOf("planet_rotation_radians", 0.0)
                                        .forGetter(state -> state.planetRotationRadians),
                                Codec.DOUBLE.optionalFieldOf("climate_thermal_index", 1.0)
                                        .forGetter(state -> state.climateThermalIndex),
                                Codec.DOUBLE.optionalFieldOf("climate_radiation", 1.0)
                                        .forGetter(state -> state.climateRadiation),
                                CLIMATE_ERA_CODEC.optionalFieldOf("climate_era", ClimateEra.STABLE)
                                        .forGetter(state -> state.climateEra),
                                CLIMATE_ERA_CODEC.optionalFieldOf("climate_candidate_era", ClimateEra.STABLE)
                                        .forGetter(state -> state.climateCandidateEra),
                                Codec.INT.optionalFieldOf("climate_stable_ticks", 0)
                                        .forGetter(state -> state.climateStableTicks),
                                Codec.INT.optionalFieldOf("climate_recovery_ticks", 0)
                                        .forGetter(state -> state.climateRecoveryTicks)
                        ).apply(instance, OrbitState::new)
                );

        private long worldSeed = Long.MIN_VALUE;
        private List<Double> orbit = List.of();
        private double planetRotationRadians = 0.0;
        private double climateThermalIndex = 1.0;
        private double climateRadiation = 1.0;
        private ClimateEra climateEra = ClimateEra.STABLE;
        private ClimateEra climateCandidateEra = ClimateEra.STABLE;
        private int climateStableTicks;
        private int climateRecoveryTicks;

        private OrbitState() {
        }

        private OrbitState(
                long worldSeed,
                List<Double> orbit,
                double planetRotationRadians,
                double climateThermalIndex,
                double climateRadiation,
                ClimateEra climateEra,
                ClimateEra climateCandidateEra,
                int climateStableTicks,
                int climateRecoveryTicks
        ) {
            this.worldSeed = worldSeed;
            this.orbit = List.copyOf(orbit);
            this.planetRotationRadians = planetRotationRadians;
            this.climateThermalIndex = climateThermalIndex;
            this.climateRadiation = climateRadiation;
            this.climateEra = climateEra;
            this.climateCandidateEra = climateCandidateEra;
            this.climateStableTicks = climateStableTicks;
            this.climateRecoveryTicks = climateRecoveryTicks;
        }

        private double[] getOrbitForSeed(long seed) {
            if (worldSeed != seed
                    || (orbit.size() != 12 && orbit.size() != 18)) {
                return null;
            }

            double[] values = new double[orbit.size()];
            for (int i = 0; i < values.length; i++) {
                values[i] = orbit.get(i);
            }
            return values;
        }

        private void update(
                long seed,
                double[] values,
                double planetRotationRadians,
                ClimateState climate
        ) {
            this.worldSeed = seed;
            this.orbit = Arrays.stream(values).boxed().toList();
            this.planetRotationRadians = planetRotationRadians;
            this.climateThermalIndex = climate.thermalIndex();
            this.climateRadiation = climate.radiation();
            this.climateEra = climate.era();
            this.climateCandidateEra = climate.candidateEra();
            this.climateStableTicks = climate.stableTicks();
            this.climateRecoveryTicks = climate.recoveryTicks();
            markDirty();
        }

        private double planetRotationRadians() { return planetRotationRadians; }
        private double climateThermalIndex() { return climateThermalIndex; }
        private double climateRadiation() { return climateRadiation; }
        private ClimateEra climateEra() { return climateEra; }
        private ClimateEra climateCandidateEra() { return climateCandidateEra; }
        private int climateStableTicks() { return climateStableTicks; }
        private int climateRecoveryTicks() { return climateRecoveryTicks; }
    }
}
