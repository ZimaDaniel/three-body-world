package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyClientOrbit;
import net.minecraft.client.render.WeatherRendering;
import net.minecraft.client.render.state.WeatherRenderState;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lowers cold-era snow density in both vanilla precipitation render paths:
 * the rendered weather columns and the local particle/sound radius.
 */
@Mixin(WeatherRendering.class)
abstract class WeatherSnowDensityMixin {
    @Inject(method = "buildPrecipitationPieces", at = @At("RETURN"))
    private void threebodyworld$reduceColdEraSnowDensity(
            World world,
            int ticks,
            float tickProgress,
            net.minecraft.util.math.Vec3d cameraPos,
            WeatherRenderState state,
            CallbackInfo ci
    ) {
        if (!isColdClimate(world)) {
            return;
        }

        // Keep the same 30% of world-space columns on every frame. Hashing
        // coordinates avoids density flicker as the camera moves and list order changes.
        state.snowPieces.removeIf(piece -> {
            long coordinateKey = ((long) piece.x() << 32) ^ (piece.z() & 0xffffffffL);
            coordinateKey ^= coordinateKey >>> 33;
            coordinateKey *= 0xff51afd7ed558ccdL;
            coordinateKey ^= coordinateKey >>> 33;
            int bucket = (int) Math.floorMod(coordinateKey, 10L);
            return bucket != 0 && bucket != 3 && bucket != 6;
        });
    }

    @ModifyVariable(
            method = "addParticlesAndSound",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 1
    )
    private int threebodyworld$reduceColdEraParticleRadius(int weatherRadius) {
        ClimateEra era = ThreeBodyClientOrbit.climateMechanics();
        if (era != ClimateEra.DEEP_FREEZE && era != ClimateEra.COLD
                && !ThreeBodyClientOrbit.precipitationAsSnow()) {
            return weatherRadius;
        }

        return Math.max(1, Math.round(weatherRadius * 0.85f));
    }

    private static boolean isColdClimate(World world) {
        if (!World.OVERWORLD.equals(world.getRegistryKey())) {
            return false;
        }

        ClimateEra era = ThreeBodyClientOrbit.climateMechanics();
        return era == ClimateEra.DEEP_FREEZE || era == ClimateEra.COLD
                || ThreeBodyClientOrbit.precipitationAsSnow();
    }
}
