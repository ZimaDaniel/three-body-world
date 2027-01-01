package cz.labros.threebody.mixin;

import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.village.raid.Raid;
import net.minecraft.village.raid.RaidManager;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No raid starts while the climate is extreme. */
@Mixin(RaidManager.class)
abstract class RaidClimateMixin {
    @Inject(method = "startRaid", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$noRaidInExtremeClimate(
            ServerPlayerEntity player,
            BlockPos pos,
            CallbackInfoReturnable<Raid> callbackInfo
    ) {
        if (World.OVERWORLD.equals(player.getEntityWorld().getRegistryKey())
                && ThreeBodyWorld.isClimateExtreme()) {
            callbackInfo.setReturnValue(null);
        }
    }
}
