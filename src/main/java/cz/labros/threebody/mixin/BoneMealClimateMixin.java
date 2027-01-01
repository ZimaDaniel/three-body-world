package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEffects;
import net.minecraft.block.AbstractPlantPartBlock;
import net.minecraft.block.AzaleaBlock;
import net.minecraft.block.BambooBlock;
import net.minecraft.block.BambooShootBlock;
import net.minecraft.block.Block;
import net.minecraft.block.CocoaBlock;
import net.minecraft.block.CropBlock;
import net.minecraft.block.PitcherCropBlock;
import net.minecraft.block.SaplingBlock;
import net.minecraft.block.StemBlock;
import net.minecraft.block.SweetBerryBushBlock;
import net.minecraft.item.BoneMealItem;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Bone meal cannot force plants to grow where the climate stops them. */
@Mixin(BoneMealItem.class)
abstract class BoneMealClimateMixin {
    @Inject(method = "useOnFertilizable", at = @At("HEAD"), cancellable = true)
    private static void threebodyworld$blockBoneMeal(
            ItemStack stack,
            World world,
            BlockPos pos,
            CallbackInfoReturnable<Boolean> callbackInfo
    ) {
        if (!(world instanceof ServerWorld serverWorld)) {
            return;
        }
        Block block = world.getBlockState(pos).getBlock();
        boolean plant = block instanceof CropBlock
                || block instanceof StemBlock
                || block instanceof SaplingBlock
                || block instanceof AzaleaBlock
                || block instanceof BambooBlock
                || block instanceof BambooShootBlock
                || block instanceof SweetBerryBushBlock
                || block instanceof CocoaBlock
                || block instanceof PitcherCropBlock
                || block instanceof AbstractPlantPartBlock;
        if (plant && ClimateEffects.stopsGrowth(serverWorld, pos)) {
            callbackInfo.setReturnValue(false);
        }
    }
}
