package cz.labros.threebody.mixin;

import cz.labros.threebody.HeatVegetation;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockRenderView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockColors.class)
abstract class BlockColorsHeatMixin {
    @Inject(method = "getColor", at = @At("RETURN"), cancellable = true)
    private void threebodyworld$tintVegetationForClimate(
            BlockState state,
            BlockRenderView world,
            BlockPos pos,
            int tintIndex,
            CallbackInfoReturnable<Integer> cir
    ) {
        if (world == null || pos == null || tintIndex != 0 || !isVegetation(state)) {
            return;
        }

        int color = cir.getReturnValue();
        float heatAmount = HeatVegetation.heatAmount(pos);
        if (heatAmount > 0.0F) {
            color = blend(color, 0xB58A38, 0.65F * heatAmount);
        }

        float firestormAmount = HeatVegetation.firestormAmount(pos);
        if (firestormAmount > 0.0F) {
            color = blend(color, 0x49301F, 0.78F * firestormAmount);
        }

        if (heatAmount > 0.0F || firestormAmount > 0.0F) {
            cir.setReturnValue(color);
        }
    }

    private static boolean isVegetation(BlockState state) {
        return state.isIn(BlockTags.LEAVES)
                || state.isOf(Blocks.GRASS_BLOCK)
                || state.isOf(Blocks.SHORT_GRASS)
                || state.isOf(Blocks.TALL_GRASS)
                || state.isOf(Blocks.FERN)
                || state.isOf(Blocks.LARGE_FERN)
                || state.isOf(Blocks.VINE);
    }

    private static int blend(int from, int to, float amount) {
        int red = Math.round(((from >>> 16) & 255) * (1.0F - amount)
                + ((to >>> 16) & 255) * amount);
        int green = Math.round(((from >>> 8) & 255) * (1.0F - amount)
                + ((to >>> 8) & 255) * amount);
        int blue = Math.round((from & 255) * (1.0F - amount) + (to & 255) * amount);
        return (red << 16) | (green << 8) | blue;
    }
}
