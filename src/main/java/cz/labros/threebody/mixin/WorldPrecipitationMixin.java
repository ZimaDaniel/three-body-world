package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ClimateRain;
import cz.labros.threebody.ThreeBodyClientOrbit;
import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Forces vanilla precipitation to render and behave as snow during the two
 * cold climate eras, regardless of the biome's normal rain/snow threshold.
 * Otherwise biomes that are dry in vanilla get rain too, except deserts and badlands.
 */
@Mixin(World.class)
abstract class WorldPrecipitationMixin {
    @Inject(method = "getPrecipitation", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$forceSnowDuringColdEras(
            BlockPos pos,
            CallbackInfoReturnable<Biome.Precipitation> cir
    ) {
        World world = (World) (Object) this;
        if (!World.OVERWORLD.equals(world.getRegistryKey())) {
            return;
        }

        ClimateEra era = world.isClient()
                ? ThreeBodyClientOrbit.climateMechanics()
                : ThreeBodyWorld.activeClimateMechanics();

        if (era == ClimateEra.DEEP_FREEZE || era == ClimateEra.COLD
                || (world.isClient() && ThreeBodyClientOrbit.precipitationAsSnow())) {
            cir.setReturnValue(Biome.Precipitation.SNOW);
        }
    }

    @Inject(method = "getPrecipitation", at = @At("RETURN"), cancellable = true)
    private void threebodyworld$rainInDryBiomes(
            BlockPos pos,
            CallbackInfoReturnable<Biome.Precipitation> cir
    ) {
        World world = (World) (Object) this;
        // The same conditions as in vanilla, which also returns NONE for them.
        if (cir.getReturnValue() != Biome.Precipitation.NONE
                || !World.OVERWORLD.equals(world.getRegistryKey())
                || !world.isRaining()
                || !world.isSkyVisible(pos)
                || world.getTopPosition(Heightmap.Type.MOTION_BLOCKING, pos).getY() > pos.getY()) {
            return;
        }

        Biome.Precipitation precipitation = ClimateRain.inDryBiome(world, pos);
        if (precipitation != Biome.Precipitation.NONE) {
            cir.setReturnValue(precipitation);
        }
    }
}
