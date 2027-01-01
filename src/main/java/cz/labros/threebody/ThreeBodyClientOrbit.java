package cz.labros.threebody;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Smooth client interpolation of server-authoritative observer snapshots. */
public final class ThreeBodyClientOrbit {
    private static final Logger LOGGER =
            LoggerFactory.getLogger("threebodyworld/client-orbit");
    private static final String BUILD_ID = BuildInfo.BUILD_ID;

    private static final long DEFAULT_INTERPOLATION_NANOS = 50_000_000L;
    private static final long MIN_INTERPOLATION_NANOS = 5_000_000L;
    private static final long MAX_INTERPOLATION_NANOS = 250_000_000L;

    private static volatile float illumination = 0.0f;
    private static volatile LightSnapshot lightSnapshot = LightSnapshot.unavailable();
    private static volatile float planetRotationRadians = 0.0f;
    private static volatile ClimateEra climateEra = ClimateEra.STABLE;
    private static volatile ChaosPhase chaosPhase = ChaosPhase.NONE;
    private static volatile ClimateEra climateMechanics = ClimateEra.STABLE;
    private static volatile boolean snowLingering = false;
    /** Without falling rain strength for this long, new weather has begun. */
    private static final int SNOW_LINGER_TICKS = 40;
    private static float lastRainGradient = 0.0F;
    private static int steadyRainTicks = 0;
    private static float climateFogBlend = 0.0F;
    private static float deepFreezeFogBlend = 0.0F;
    private static float heatFogBlend = 0.0F;
    private static float firestormFogBlend = 0.0F;
    private static long climateFogUpdatedAtNanos = System.nanoTime();
    private static volatile boolean receivedFirstSnapshot = false;
    private static long receivedSnapshotCount = 0L;

    /*
     * Each row contains yaw, polar pitch and perspective-derived apparent
     * scale. The client never simulates gravity; it only interpolates values
     * received from the authoritative server.
     */
    private static volatile Snapshot snapshot = new Snapshot(
            new float[][] {
                    {-36.0f, 90.0f, 1.00f},
                    {31.0f, 90.0f, 0.31f},
                    {2.0f, 66.0f, 0.81f}
            },
            new float[][] {
                    {-36.0f, 90.0f, 1.00f},
                    {31.0f, 90.0f, 0.31f},
                    {2.0f, 66.0f, 0.81f}
            },
            System.nanoTime(),
            DEFAULT_INTERPOLATION_NANOS
    );

    private ThreeBodyClientOrbit() {
    }

    public static synchronized void reset() {
        illumination = 0.0f;
        lightSnapshot = LightSnapshot.unavailable();
        planetRotationRadians = 0.0f;
        climateEra = ClimateEra.STABLE;
        chaosPhase = ChaosPhase.NONE;
        climateMechanics = ClimateEra.STABLE;
        snowLingering = false;
        lastRainGradient = 0.0F;
        steadyRainTicks = 0;
        climateFogBlend = 0.0F;
        deepFreezeFogBlend = 0.0F;
        heatFogBlend = 0.0F;
        firestormFogBlend = 0.0F;
        climateFogUpdatedAtNanos = System.nanoTime();
        receivedFirstSnapshot = false;
        receivedSnapshotCount = 0L;
        float[][] initial = {
                {-36.0f, 90.0f, 1.00f},
                {31.0f, 90.0f, 0.31f},
                {2.0f, 66.0f, 0.81f}
        };
        snapshot = new Snapshot(
                initial,
                initial,
                System.nanoTime(),
                DEFAULT_INTERPOLATION_NANOS
        );
    }

    public static synchronized void setSnapshot(
            float alphaYaw,
            float alphaPitch,
            float alphaScale,
            float betaYaw,
            float betaPitch,
            float betaScale,
            float gammaYaw,
            float gammaPitch,
            float gammaScale,
            float serverIllumination,
            float serverPlanetRotationRadians,
            int serverClimateEraOrdinal,
            int serverChaosPhaseOrdinal
    ) {
        long now = System.nanoTime();
        float[][] target = {
                {alphaYaw, alphaPitch, alphaScale},
                {betaYaw, betaPitch, betaScale},
                {gammaYaw, gammaPitch, gammaScale}
        };

        long interpolationNanos = DEFAULT_INTERPOLATION_NANOS;
        if (!receivedFirstSnapshot) {
            snapshot = new Snapshot(
                    target,
                    target,
                    now,
                    interpolationNanos
            );
            receivedFirstSnapshot = true;
        } else {
            long measuredInterval = now - snapshot.updatedAtNanos;
            interpolationNanos = clamp(
                    measuredInterval,
                    MIN_INTERPOLATION_NANOS,
                    MAX_INTERPOLATION_NANOS
            );

            float[][] displayed = interpolatedPositions(snapshot, now);
            snapshot = new Snapshot(
                    displayed,
                    target,
                    now,
                    interpolationNanos
            );
        }

        illumination = Math.max(0.0f, serverIllumination);

        float normalizedTarget = SunLight.normalize(serverIllumination);
        LightSnapshot previousLight = lightSnapshot;
        float displayedLight = previousLight.available
                ? interpolatedIllumination(previousLight, now)
                : normalizedTarget;
        lightSnapshot = new LightSnapshot(
                displayedLight,
                normalizedTarget,
                now,
                interpolationNanos,
                true
        );

        planetRotationRadians = serverPlanetRotationRadians;
        ClimateEra[] eras = ClimateEra.values();
        climateEra = serverClimateEraOrdinal >= 0 && serverClimateEraOrdinal < eras.length
                ? eras[serverClimateEraOrdinal]
                : ClimateEra.STABLE;
        ChaosPhase[] phases = ChaosPhase.values();
        chaosPhase = serverChaosPhaseOrdinal >= 0 && serverChaosPhaseOrdinal < phases.length
                ? phases[serverChaosPhaseOrdinal]
                : ChaosPhase.NONE;
        climateMechanics = chaosPhase.mechanics(climateEra);
        receivedSnapshotCount++;

        if (receivedSnapshotCount == 1L || receivedSnapshotCount % 200L == 0L) {
            LOGGER.debug(
                    "Three-body client diagnostics [build={}]: snapshots={}, intervalMs={}, "
                            + "yaw=[{},{},{}], pitch=[{},{},{}], scale=[{},{},{}]",
                    BUILD_ID,
                    receivedSnapshotCount,
                    interpolationNanos / 1_000_000.0,
                    alphaYaw, betaYaw, gammaYaw,
                    alphaPitch, betaPitch, gammaPitch,
                    alphaScale, betaScale, gammaScale
            );
        }
    }

    /** Current server-authoritative climate era for client-only atmosphere effects. */
    public static ClimateEra climateEra() {
        return climateEra;
    }

    public static ClimateEra climateMechanics() {
        return climateMechanics;
    }

    public static ChaosPhase chaosPhase() {
        return chaosPhase;
    }

    /**
     * Keeps precipitation snow-shaped while the client-side rain gradient drains.
     * If it does not drain, a storm follows the cold directly and has to be rain.
     */
    public static void updatePrecipitation(float rainGradient) {
        ClimateEra mechanics = climateMechanics;
        if (mechanics == ClimateEra.DEEP_FREEZE || mechanics == ClimateEra.COLD) {
            snowLingering = true;
            steadyRainTicks = 0;
        } else if (snowLingering) {
            steadyRainTicks = rainGradient < lastRainGradient ? 0 : steadyRainTicks + 1;
            if (rainGradient <= 0.01F || steadyRainTicks >= SNOW_LINGER_TICKS) {
                snowLingering = false;
            }
        }
        lastRainGradient = rainGradient;
    }

    public static boolean precipitationAsSnow() {
        return snowLingering;
    }

    /**
     * Smooth client-side cold-fog intensity. The target follows the authoritative
     * era snapshot, while the displayed value approaches it over several seconds.
     */
    public static synchronized float climateFogBlend() {
        long now = System.nanoTime();
        long elapsedNanos = Math.max(0L, now - climateFogUpdatedAtNanos);
        climateFogUpdatedAtNanos = now;

        ClimateEra mechanics = climateMechanics;
        float target = switch (mechanics) {
            case DEEP_FREEZE, COLD -> 1.0F;
            case STABLE, HEAT, FIRESTORM, CHAOS -> 0.0F;
        };
        float deepFreezeTarget = mechanics == ClimateEra.DEEP_FREEZE ? 1.0F : 0.0F;
        float heatTarget = mechanics == ClimateEra.HEAT ? 1.0F : 0.0F;
        float firestormTarget = mechanics == ClimateEra.FIRESTORM ? 1.0F : 0.0F;
        float elapsedSeconds = Math.min(1.0F, elapsedNanos / 1_000_000_000.0F);
        float amount = 1.0F - (float) Math.exp(-elapsedSeconds / 5.0F);
        climateFogBlend += (target - climateFogBlend) * amount;
        deepFreezeFogBlend += (deepFreezeTarget - deepFreezeFogBlend) * amount;
        heatFogBlend += (heatTarget - heatFogBlend) * amount;
        firestormFogBlend += (firestormTarget - firestormFogBlend) * amount;
        if (Math.abs(target - climateFogBlend) < 0.001F) {
            climateFogBlend = target;
        }
        if (Math.abs(deepFreezeTarget - deepFreezeFogBlend) < 0.001F) {
            deepFreezeFogBlend = deepFreezeTarget;
        }
        if (Math.abs(heatTarget - heatFogBlend) < 0.001F) {
            heatFogBlend = heatTarget;
        }
        if (Math.abs(firestormTarget - firestormFogBlend) < 0.001F) {
            firestormFogBlend = firestormTarget;
        }
        return climateFogBlend;
    }

    /** Smooth client-side warm haze intensity for HEAT. */
    public static synchronized float heatFogBlend() {
        climateFogBlend();
        return heatFogBlend;
    }

    /** Smooth client-side orange haze intensity for FIRESTORM. */
    public static synchronized float firestormFogBlend() {
        climateFogBlend();
        return firestormFogBlend;
    }

    /** Smooth interpolation between COLD and DEEP_FREEZE fog profiles. */
    public static synchronized float deepFreezeFogBlend() {
        climateFogBlend();
        return deepFreezeFogBlend;
    }

    /** Server-authoritative planetary rotation phase used by the vanilla star field. */
    public static float planetRotationRadians() {
        return planetRotationRadians;
    }

    /**
     * Raw server-calculated illumination retained for the legacy sky-color
     * mixin during the transition to Environment Attributes.
     */
    public static float illumination() {
        return illumination;
    }

    /**
     * Interpolated normalized illumination used by SunLight on the client.
     * Returns NaN until the first authoritative server snapshot arrives.
     */
    public static float normalizedIllumination() {
        LightSnapshot current = lightSnapshot;
        if (!current.available) {
            return Float.NaN;
        }
        return interpolatedIllumination(current, System.nanoTime());
    }

    private static float interpolatedIllumination(
            LightSnapshot current,
            long now
    ) {
        float t = Math.min(
                1.0f,
                Math.max(
                        0.0f,
                        (float) (now - current.updatedAtNanos)
                                / current.interpolationDurationNanos
                )
        );
        return current.from + (current.to - current.from) * t;
    }

    private static float[][] currentPositions() {
        return interpolatedPositions(snapshot, System.nanoTime());
    }

    private static float[][] interpolatedPositions(Snapshot current, long now) {
        float t = Math.min(
                1.0f,
                Math.max(
                        0.0f,
                        (float) (now - current.updatedAtNanos)
                                / current.interpolationDurationNanos
                )
        );

        float[][] result = new float[3][3];
        for (int i = 0; i < 3; i++) {
            for (int component = 0; component < 3; component++) {
                float from = current.from[i][component];
                float to = current.to[i][component];

                // Interpolate azimuth along the shortest angular path.
                if (component == 0) {
                    float delta = ((to - from + 540.0f) % 360.0f) - 180.0f;
                    result[i][component] = from + delta * t;
                } else {
                    result[i][component] = from + (to - from) * t;
                }
            }
        }

        return result;
    }

    public static float yawDegrees(int star) {
        return currentPositions()[star][0];
    }

    public static float pitchDegrees(int star) {
        return currentPositions()[star][1];
    }

    public static float apparentScale(int star) {
        return currentPositions()[star][2];
    }

    /**
     * Returns the elevation angle of the currently most prominent simulated
     * sun in the format expected by minecraft:visual/sun_angle (0 = zenith).
     * Apparent scale is used as the client-visible dominance proxy because
     * the existing sync payload already carries it and remains unchanged.
     */
    public static float dominantSunAngleDegrees() {
        float[][] positions = currentPositions();
        int dominant = 0;
        for (int i = 1; i < positions.length; i++) {
            if (positions[i][2] > positions[dominant][2]) {
                dominant = i;
            }
        }
        return positions[dominant][1];
    }

    private static long clamp(long value, long minimum, long maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static final class LightSnapshot {
        final float from;
        final float to;
        final long updatedAtNanos;
        final long interpolationDurationNanos;
        final boolean available;

        LightSnapshot(
                float from,
                float to,
                long updatedAtNanos,
                long interpolationDurationNanos,
                boolean available
        ) {
            this.from = from;
            this.to = to;
            this.updatedAtNanos = updatedAtNanos;
            this.interpolationDurationNanos = Math.max(
                    1L,
                    interpolationDurationNanos
            );
            this.available = available;
        }

        static LightSnapshot unavailable() {
            return new LightSnapshot(
                    0.0f,
                    0.0f,
                    System.nanoTime(),
                    DEFAULT_INTERPOLATION_NANOS,
                    false
            );
        }
    }

    private static final class Snapshot {
        final float[][] from;
        final float[][] to;
        final long updatedAtNanos;
        final long interpolationDurationNanos;

        Snapshot(
                float[][] from,
                float[][] to,
                long updatedAtNanos,
                long interpolationDurationNanos
        ) {
            this.from = copy(from);
            this.to = copy(to);
            this.updatedAtNanos = updatedAtNanos;
            this.interpolationDurationNanos = interpolationDurationNanos;
        }

        private static float[][] copy(float[][] source) {
            float[][] result = new float[source.length][];
            for (int i = 0; i < source.length; i++) {
                result[i] = source[i].clone();
            }
            return result;
        }
    }
}
