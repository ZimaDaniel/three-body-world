package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ClimateRain;
import cz.labros.threebody.ThreeBodyClientOrbit;
import net.minecraft.client.render.WeatherRendering;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forces the actual vanilla weather renderer to select its snow texture and
 * snow precipitation pieces during the cold climate eras, and to show rain in
 * biomes that are dry in vanilla.
 *
 * World#getPrecipitation is used by world logic, but the client renderer has
 * its own WeatherRendering#getPrecipitationAt lookup. Both paths must agree.
 */
@Mixin(WeatherRendering.class)
abstract class WeatherRenderingPrecipitationMixin {
    @Inject(
            method = "getPrecipitationAt(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/world/biome/Biome$Precipitation;",
            at = @At("HEAD"),
            cancellable = true
    )
    private void threebodyworld$forceSnowRenderingDuringColdEras(
            World world,
            BlockPos pos,
            CallbackInfoReturnable<Biome.Precipitation> cir
    ) {
        if (!World.OVERWORLD.equals(world.getRegistryKey())) {
            return;
        }

        ClimateEra era = ThreeBodyClientOrbit.climateMechanics();
        if (era == ClimateEra.DEEP_FREEZE || era == ClimateEra.COLD
                || ThreeBodyClientOrbit.precipitationAsSnow()) {
            cir.setReturnValue(Biome.Precipitation.SNOW);
        }
    }

    @Inject(
            method = "getPrecipitationAt(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/world/biome/Biome$Precipitation;",
            at = @At("RETURN"),
            cancellable = true
    )
    private void threebodyworld$renderRainInDryBiomes(
            World world,
            BlockPos pos,
            CallbackInfoReturnable<Biome.Precipitation> cir
    ) {
        if (cir.getReturnValue() != Biome.Precipitation.NONE
                || !World.OVERWORLD.equals(world.getRegistryKey())
                || !world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
            return;
        }

        Biome.Precipitation precipitation = ClimateRain.inDryBiome(world, pos);
        if (precipitation != Biome.Precipitation.NONE) {
            cir.setReturnValue(precipitation);
        }
    }
}
