package cz.labros.threebody.mixin;

import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Sleeping cannot move three stars. In the Overworld a bed only sets the spawn
 * point and resets insomnia; neither time nor weather changes.
 */
@Mixin(ServerWorld.class)
abstract class SleepNoSkipMixin {
    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/world/ServerWorld;setTimeOfDay(J)V"))
    private void threebodyworld$keepTime(ServerWorld world, long time) {
        if (!World.OVERWORLD.equals(world.getRegistryKey())) {
            world.setTimeOfDay(time);
        }
    }

    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/world/ServerWorld;resetWeather()V"))
    private void threebodyworld$keepWeather(ServerWorld world) {
        if (!World.OVERWORLD.equals(world.getRegistryKey())) {
            world.resetWeather();
        }
    }
}
