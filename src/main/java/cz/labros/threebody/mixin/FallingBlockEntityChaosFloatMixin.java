package cz.labros.threebody.mixin;

import cz.labros.threebody.ChaosFloatingBlockController;
import net.minecraft.entity.FallingBlockEntity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the client-side falling-block simulation aligned with the server-owned levitation state. */
@Mixin(FallingBlockEntity.class)
abstract class FallingBlockEntityChaosFloatMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void threebodyworld$syncChaosLevitation(CallbackInfo ci) {
        FallingBlockEntity entity = (FallingBlockEntity) (Object) this;
        Text customName = entity.getCustomName();
        if (customName == null) {
            return;
        }

        String marker = customName.getString();
        if (ChaosFloatingBlockController.FLOATING_MARKER.equals(marker)) {
            // The server sends authoritative position updates while the block rises
            // and hovers. Prevent client-side gravity or stale velocity from making
            // the block drift between those updates.
            entity.setNoGravity(true);
            entity.setVelocity(0.0, 0.0, 0.0);
        } else if (ChaosFloatingBlockController.RELEASED_MARKER.equals(marker)) {
            entity.setNoGravity(false);
        }
    }
}
