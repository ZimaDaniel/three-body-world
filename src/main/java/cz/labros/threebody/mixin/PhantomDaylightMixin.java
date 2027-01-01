package cz.labros.threebody.mixin;

import cz.labros.threebody.FirestormSpawnController;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PhantomEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Phantoms brought by CHAOS do not burn up in starlight. */
@Mixin(MobEntity.class)
abstract class PhantomDaylightMixin {
    @Inject(method = "isAffectedByDaylight", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$chaosPhantom(CallbackInfoReturnable<Boolean> callbackInfo) {
        if ((Object) this instanceof PhantomEntity phantom
                && phantom.getCommandTags().contains(FirestormSpawnController.TAG)) {
            callbackInfo.setReturnValue(false);
        }
    }
}
