package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyClientOrbit;
import net.minecraft.world.World;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.attribute.WorldEnvironmentAttributeAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Client-only visual environment attributes. All values use the same
 * interpolated server light snapshot as gameplay, while Minecraft performs
 * its own environment-attribute interpolation for camera-resolved values.
 */
@Mixin(WorldEnvironmentAttributeAccess.class)
abstract class ClientWorldEnvironmentAttributeMixin {

    // Keep a faint ambient floor during astronomical night. This is a visual
    // sky-light factor only; it does not feed the server daylight sensor,
    // monster-burning logic, or the physical climate radiation model.
    private static final float MINIMUM_VISUAL_SKY_LIGHT = 0.12F;

    private static final int NIGHT_SKY = 0x081226;
    private static final int TWILIGHT_SKY = 0x526B91;
    private static final int DAY_SKY = 0x83B9F0;

    private static final int NIGHT_FOG = 0x17243A;
    private static final int TWILIGHT_FOG = 0x66759A;
    private static final int DAY_FOG = 0xA7C9EB;

    private static final int NIGHT_CLOUD = 0xFF1A1E2E;
    private static final int TWILIGHT_CLOUD = 0xFFE5A77D;
    private static final int DAY_CLOUD = 0xFFFFF1D8;

    private static final int NIGHT_SKY_LIGHT = 0x7895C7;
    private static final int DAY_SKY_LIGHT = 0xFFF1D8;

    @Inject(method = "addModifiersFromWorld", at = @At("TAIL"))
    private static void threebodyworld$addStellarVisualModifiers(
            WorldEnvironmentAttributeAccess.Builder builder,
            World world,
            CallbackInfo ci
    ) {
        if (!world.isClient()
                || !World.OVERWORLD.equals(world.getRegistryKey())) {
            return;
        }

        builder.positional(
                EnvironmentAttributes.WATER_EVAPORATES_GAMEPLAY,
                (base, pos, weights) -> base
                        || (ThreeBodyClientOrbit.climateMechanics() == ClimateEra.FIRESTORM
                        && world.isSkyVisible(BlockPos.ofFloored(pos)))
        );

        builder.constant(
                EnvironmentAttributes.SKY_LIGHT_FACTOR_VISUAL,
                base -> {
                    float light = threebodyworld$light(world);
                    return Float.isFinite(light)
                            ? base * threebodyworld$lerpVisual(light, MINIMUM_VISUAL_SKY_LIGHT, 1.0F)
                            : base;
                }
        );

        builder.constant(
                EnvironmentAttributes.SKY_LIGHT_COLOR_VISUAL,
                base -> {
                    float light = threebodyworld$light(world);
                    if (!Float.isFinite(light)) {
                        return base;
                    }
                    int target = threebodyworld$lerpColor(
                            NIGHT_SKY_LIGHT,
                            DAY_SKY_LIGHT,
                            threebodyworld$smoothstep(0.12F, 0.92F, light)
                    );
                    int stellarColor = threebodyworld$lerpColor(base, target, 0.58F);
                    return threebodyworld$applyWeather(stellarColor, world, 0.20F, 0.10F);
                }
        );

        builder.constant(
                EnvironmentAttributes.SKY_COLOR_VISUAL,
                base -> {
                    float light = threebodyworld$light(world);
                    if (!Float.isFinite(light)) {
                        return base;
                    }
                    int stellarColor = threebodyworld$lerpColor(base, threebodyworld$atmosphereColor(
                            light, NIGHT_SKY, TWILIGHT_SKY, DAY_SKY
                    ), 1.0F);
                    stellarColor = threebodyworld$lerpColor(
                            stellarColor, 0xD9B77D, 0.42F * ThreeBodyClientOrbit.heatFogBlend());
                    stellarColor = threebodyworld$lerpColor(
                            stellarColor, 0xD66A28, 0.72F * ThreeBodyClientOrbit.firestormFogBlend() * Math.max(0.15F, light));
                    return threebodyworld$applyWeather(stellarColor, world, 0.38F, 0.18F);
                }
        );

        builder.constant(
                EnvironmentAttributes.FOG_COLOR_VISUAL,
                base -> {
                    float light = threebodyworld$light(world);
                    if (!Float.isFinite(light)) {
                        return base;
                    }
                    int stellarColor = threebodyworld$lerpColor(base, threebodyworld$atmosphereColor(
                            light, NIGHT_FOG, TWILIGHT_FOG, DAY_FOG
                    ), 1.0F);
                    float fogBlend = ThreeBodyClientOrbit.climateFogBlend();
                    stellarColor = threebodyworld$lerpColor(
                            stellarColor,
                            0xB9D2EA,
                            0.68F * fogBlend
                    );
                    stellarColor = threebodyworld$lerpColor(
                            stellarColor,
                            0xD8BD8D,
                            0.48F * ThreeBodyClientOrbit.heatFogBlend()
                    );
                    stellarColor = threebodyworld$lerpColor(
                            stellarColor,
                            0xB95A2A,
                            0.76F * ThreeBodyClientOrbit.firestormFogBlend() * Math.max(0.15F, light)
                    );
                    return threebodyworld$applyWeather(stellarColor, world, 0.24F, 0.14F);
                }
        );

        builder.constant(
                EnvironmentAttributes.CLOUD_COLOR_VISUAL,
                base -> {
                    float light = threebodyworld$light(world);
                    if (!Float.isFinite(light)) {
                        return base;
                    }
                    int target = threebodyworld$atmosphereColor(
                            light, NIGHT_CLOUD, TWILIGHT_CLOUD, DAY_CLOUD
                    );
                    float amount = 1.0F - 0.32F * threebodyworld$smoothstep(0.20F, 0.65F, light);
                    int blended = threebodyworld$lerpArgbPreservingBaseAlpha(base, target, amount);
                    blended = threebodyworld$lerpArgbPreservingBaseAlpha(
                            blended, 0xFFD06A32, 0.58F * ThreeBodyClientOrbit.firestormFogBlend() * Math.max(0.15F, light));
                    return threebodyworld$applyWeather(blended, world, 0.28F, 0.16F);
                }
        );

        // Without the day timeline the client would take it for noon forever and,
        // for one, never show fireflies. Same formula as on the server.
        builder.constant(
                EnvironmentAttributes.SKY_LIGHT_LEVEL_GAMEPLAY,
                base -> {
                    float light = threebodyworld$light(world);
                    if (!Float.isFinite(light)) {
                        return base;
                    }
                    return base * (0.2667F + 0.7333F * Math.max(0.0F, Math.min(1.0F, light)));
                }
        );

        builder.constant(
                EnvironmentAttributes.FIREFLY_BUSH_SOUNDS_AUDIO,
                base -> {
                    float light = threebodyworld$light(world);
                    return base || (Float.isFinite(light) && light < 0.2F);
                }
        );

        builder.constant(
                EnvironmentAttributes.STAR_BRIGHTNESS_VISUAL,
                base -> {
                    float light = threebodyworld$light(world);
                    if (!Float.isFinite(light)) {
                        return base;
                    }
                    float fade = threebodyworld$smoothstep(0.20F, 0.65F, light);
                    return 0.5F * (1.0F - fade);
                }
        );

        builder.constant(
                EnvironmentAttributes.SUN_ANGLE_VISUAL,
                base -> {
                    float angle = ThreeBodyClientOrbit.dominantSunAngleDegrees();
                    return Float.isFinite(angle) ? angle : base;
                }
        );
    }

    private static float threebodyworld$light(World world) {
        return ThreeBodyClientOrbit.normalizedIllumination();
    }

    private static int threebodyworld$atmosphereColor(
            float light,
            int night,
            int twilight,
            int day
    ) {
        // Keep low-output sources such as a distant Beta in deep twilight.
        // The wider twilight interval prevents the logarithmic normalization
        // from turning a modest raw contribution into an almost fully bright
        // blue sky. Strong combined Alpha/Beta/Gamma illumination still
        // reaches the daylight palette smoothly.
        float twilightBlend = threebodyworld$smoothstep(0.20F, 0.65F, light);
        float daylightBlend = threebodyworld$smoothstep(0.70F, 0.95F, light);
        int nightToTwilight = threebodyworld$lerpColor(night, twilight, twilightBlend);
        return threebodyworld$lerpColor(nightToTwilight, day, daylightBlend);
    }

    private static float threebodyworld$smoothstep(float edge0, float edge1, float value) {
        float t = threebodyworld$clamp01((value - edge0) / (edge1 - edge0));
        return t * t * (3.0F - 2.0F * t);
    }

    private static float threebodyworld$lerpVisual(float delta, float start, float end) {
        return start + (end - start) * threebodyworld$clamp01(delta);
    }

    private static int threebodyworld$lerpColor(int from, int to, float amount) {
        float t = threebodyworld$clamp01(amount);
        int red = Math.round(((from >>> 16) & 0xFF)
                + (((to >>> 16) & 0xFF) - ((from >>> 16) & 0xFF)) * t);
        int green = Math.round(((from >>> 8) & 0xFF)
                + (((to >>> 8) & 0xFF) - ((from >>> 8) & 0xFF)) * t);
        int blue = Math.round((from & 0xFF)
                + ((to & 0xFF) - (from & 0xFF)) * t);
        return (red << 16) | (green << 8) | blue;
    }


    /**
     * Applies weather attenuation after the stellar palette has been blended.
     * Multiplication preserves the hue selected by the stars while ensuring
     * rain and thunderstorms can only darken, never overwrite, that result.
     */
    private static int threebodyworld$applyWeather(
            int color,
            World world,
            float rainStrength,
            float thunderStrength
    ) {
        float rain = threebodyworld$clamp01(world.getRainGradient(1.0F));
        float thunder = threebodyworld$clamp01(world.getThunderGradient(1.0F));
        float attenuation = threebodyworld$clamp01(
                1.0F - rain * rainStrength - thunder * thunderStrength
        );

        int alpha = color & 0xFF000000;
        int red = Math.round(((color >>> 16) & 0xFF) * attenuation);
        int green = Math.round(((color >>> 8) & 0xFF) * attenuation);
        int blue = Math.round((color & 0xFF) * attenuation);
        return alpha | (red << 16) | (green << 8) | blue;
    }

    private static int threebodyworld$lerpArgbPreservingBaseAlpha(
            int from,
            int to,
            float amount
    ) {
        int alpha = from & 0xFF000000;
        return alpha | threebodyworld$lerpColor(from & 0x00FFFFFF, to & 0x00FFFFFF, amount);
    }

    private static float threebodyworld$clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
