package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEffects;
import net.minecraft.block.BlockState;
import net.minecraft.block.StemBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(StemBlock.class)
abstract class StemBlockClimateMixin {
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$applyClimateToStem(
            BlockState state,
            ServerWorld world,
            BlockPos pos,
            Random random,
            CallbackInfo callbackInfo
    ) {
        if (ClimateEffects.handleCropRandomTick(
                world,
                pos,
                random
        )) {
            callbackInfo.cancel();
        }
    }
}
