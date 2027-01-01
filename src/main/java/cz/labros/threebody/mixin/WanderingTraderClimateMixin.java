package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.WanderingTraderManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The wandering trader only travels during the stable era. */
@Mixin(WanderingTraderManager.class)
abstract class WanderingTraderClimateMixin {

    @Inject(method = "spawn", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$onlyInStableEra(
            ServerWorld world,
            boolean spawnMonsters,
            CallbackInfo ci
    ) {
        if (ThreeBodyWorld.activeClimateEra() != ClimateEra.STABLE) {
            ci.cancel();
        }
    }
}
