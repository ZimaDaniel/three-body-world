package cz.labros.threebody.mixin;

import net.minecraft.world.World;
import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.entity.passive.ChickenEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Pauses the chicken egg timer outside STABLE without resetting its progress. */
@Mixin(ChickenEntity.class)
abstract class ChickenClimateMixin {
    @Shadow
    public int eggLayTime;

    @Unique
    private int threebodyworld$savedEggLayTime;

    @Unique
    private boolean threebodyworld$pauseEggTimer;

    @Inject(method = "tickMovement", at = @At("HEAD"))
    private void threebodyworld$pauseEggTimerBeforeTick(CallbackInfo ci) {
        ChickenEntity chicken = (ChickenEntity) (Object) this;
        threebodyworld$pauseEggTimer = !chicken.getEntityWorld().isClient()
                && World.OVERWORLD.equals(chicken.getEntityWorld().getRegistryKey())
                && ThreeBodyWorld.activeClimateEra() != ClimateEra.STABLE;
        if (threebodyworld$pauseEggTimer) {
            threebodyworld$savedEggLayTime = eggLayTime;
            // Prevent the vanilla tick from laying an egg when the timer is
            // already zero; the exact previous value is restored after the tick.
            eggLayTime = Integer.MAX_VALUE;
        }
    }

    @Inject(method = "tickMovement", at = @At("TAIL"))
    private void threebodyworld$restoreEggTimerAfterTick(CallbackInfo ci) {
        if (threebodyworld$pauseEggTimer) {
            eggLayTime = threebodyworld$savedEggLayTime;
            threebodyworld$pauseEggTimer = false;
        }
    }
}
