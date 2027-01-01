package cz.labros.threebody;

import net.minecraft.world.World;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Single normalized light value exposed to gameplay and visual environment
 * attributes.
 *
 * The server owns the physical irradiance calculation. The client never
 * simulates the stars and only reads the interpolated value received through
 * CelestialSyncPayload.
 */
public final class SunLight {
    /**
     * Raw contribution at or below this value is treated as darkness.
     * Values between the dark and full-light thresholds are mapped
     * logarithmically to match the perceptual response of ambient light.
     */
    private static final double RAW_DARKNESS_THRESHOLD = 0.08;
    private static final double RAW_FULL_LIGHT_THRESHOLD = 0.80;

    /** Normalized irradiance required before exposed monsters can burn. */
    public static final float MONSTER_BURN_THRESHOLD = 0.60F;

    /** From this light on the stars scorch: FIRESTORM fires need at least as much. */
    private static final float DIRECT_SUN_THRESHOLD = 0.30F;

    private static final Map<World, Float> SERVER_LIGHT_BY_WORLD =
            new WeakHashMap<>();

    private SunLight() {
    }

    /**
     * Converts the server's raw stellar irradiance plus atmospheric
     * contribution into a normalized [0, 1] light value.
     *
     * This is a presentation/gameplay normalization only. It does not modify
     * the physical irradiance used by the climate model or daylight hysteresis.
     */
    public static float normalize(double rawIllumination) {
        if (!Double.isFinite(rawIllumination)
                || rawIllumination <= RAW_DARKNESS_THRESHOLD) {
            return 0.0F;
        }

        double logarithmicRange = Math.log10(
                RAW_FULL_LIGHT_THRESHOLD / RAW_DARKNESS_THRESHOLD
        );
        double normalized = Math.log10(
                rawIllumination / RAW_DARKNESS_THRESHOLD
        ) / logarithmicRange;

        return clamp01((float) normalized);
    }

    /**
     * Publishes the latest server-calculated raw illumination for one world.
     * This method must be called from the logical server thread.
     */
    public static void setServerIllumination(
            World world,
            double rawIllumination
    ) {
        if (world == null
                || world.isClient()
                || !World.OVERWORLD.equals(world.getRegistryKey())) {
            return;
        }

        float normalized = normalize(rawIllumination);
        synchronized (SERVER_LIGHT_BY_WORLD) {
            SERVER_LIGHT_BY_WORLD.put(world, normalized);
        }
    }

    /**
     * Returns normalized light for the requested Overworld.
     *
     * NaN means that the mod has not supplied a value yet. Callers must keep
     * the original Minecraft attribute value in that case.
     */
    public static float get(World world) {
        if (world == null
                || !World.OVERWORLD.equals(world.getRegistryKey())) {
            return Float.NaN;
        }

        // This common class intentionally never links to client-only classes.
        // Client rendering reads ThreeBodyClientOrbit directly from its own
        // client-only environment-attribute mixin.
        if (world.isClient()) {
            return Float.NaN;
        }

        synchronized (SERVER_LIGHT_BY_WORLD) {
            Float value = SERVER_LIGHT_BY_WORLD.get(world);
            return value == null ? Float.NaN : value;
        }
    }

    /** False at night, in twilight and before the first light value is known. */
    public static boolean isDirectSun(World world) {
        return get(world) >= DIRECT_SUN_THRESHOLD;
    }

    /**
     * Applies the ThreeBodyWorld monster-burning threshold while preserving
     * the caller's vanilla result until authoritative stellar light is ready.
     *
     * The threshold keeps monsters safe through dim twilight while allowing
     * them to burn earlier once stellar illumination reaches daytime levels.
     */
    public static boolean shouldMonstersBurn(
            World world,
            boolean vanillaFallback
    ) {
        float light = get(world);
        if (!Float.isFinite(light)) {
            return vanillaFallback;
        }
        return light >= MONSTER_BURN_THRESHOLD;
    }

    /**
     * Clears transient server values at server lifecycle boundaries.
     * Persistent orbit and climate data are stored separately.
     */
    public static void clearServerValues() {
        synchronized (SERVER_LIGHT_BY_WORLD) {
            SERVER_LIGHT_BY_WORLD.clear();
        }
    }

    private static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
