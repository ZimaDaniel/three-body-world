package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEffects;
import net.minecraft.block.BlockState;
import net.minecraft.block.CropBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CropBlock.class)
abstract class CropBlockClimateMixin {
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$applyClimateToCrop(
            BlockState state,
            ServerWorld world,
            BlockPos pos,
            Random random,
            CallbackInfo callbackInfo
    ) {
        if (ClimateEffects.handleCropRandomTick(world, pos, random)) {
            callbackInfo.cancel();
        }
    }

}
