package cz.labros.threebody.mixin;

import cz.labros.threebody.FirestormSpawnController;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Mobs summoned by the climate give no loot and no experience. */
@Mixin(LivingEntity.class)
abstract class ClimateMobDropMixin {

    @Inject(method = "drop", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$noClimateMobDrops(
            ServerWorld world,
            DamageSource damageSource,
            CallbackInfo ci
    ) {
        if (((LivingEntity) (Object) this).getCommandTags()
                .contains(FirestormSpawnController.TAG)) {
            ci.cancel();
        }
    }
}
