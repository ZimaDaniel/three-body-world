package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEffects;
import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.block.AbstractPlantStemBlock;
import net.minecraft.block.BambooBlock;
import net.minecraft.block.BambooShootBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.CactusBlock;
import net.minecraft.block.CocoaBlock;
import net.minecraft.block.PitcherCropBlock;
import net.minecraft.block.PropaguleBlock;
import net.minecraft.block.SaplingBlock;
import net.minecraft.block.SugarCaneBlock;
import net.minecraft.block.SweetBerryBushBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Plants that are not crops also stop growing outside stable climate. */
@Mixin({
        SaplingBlock.class,
        PropaguleBlock.class,
        BambooBlock.class,
        BambooShootBlock.class,
        SweetBerryBushBlock.class,
        CocoaBlock.class,
        PitcherCropBlock.class,
        AbstractPlantStemBlock.class,
        SugarCaneBlock.class,
        CactusBlock.class
})
abstract class PlantClimateGrowthMixin {
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$stopGrowth(
            BlockState state,
            ServerWorld world,
            BlockPos pos,
            Random random,
            CallbackInfo callbackInfo
    ) {
        // Sugar cane and cactus are desert plants: HEAT speeds them up instead.
        if ((state.getBlock() instanceof SugarCaneBlock || state.getBlock() instanceof CactusBlock)
                && ThreeBodyWorld.activeClimateEra() != ClimateEra.CHAOS
                && ThreeBodyWorld.activeClimateMechanics() == ClimateEra.HEAT) {
            return;
        }
        if (!ClimateEffects.stopsGrowth(world, pos)) {
            return;
        }
        boolean harvest = state.getBlock() instanceof SweetBerryBushBlock
                || state.getBlock() instanceof CocoaBlock
                || state.getBlock() instanceof PitcherCropBlock;
        if (harvest && ClimateEffects.killsCrops(world, pos) && random.nextInt(10) < 9) {
            world.removeBlock(pos, false);
        }
        callbackInfo.cancel();
    }
}
