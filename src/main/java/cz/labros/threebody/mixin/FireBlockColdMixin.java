package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.block.BlockState;
import net.minecraft.block.FireBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.LightType;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Extinguishes exposed Overworld fire during COLD and DEEP_FREEZE without affecting protected fires. */
@Mixin(FireBlock.class)
abstract class FireBlockColdMixin {
    @Inject(method = "scheduledTick", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$extinguishInFrost(
            BlockState state,
            ServerWorld world,
            BlockPos pos,
            Random random,
            CallbackInfo ci
    ) {
        if (!world.getRegistryKey().equals(World.OVERWORLD)
                || (ThreeBodyWorld.activeClimateMechanics() != ClimateEra.DEEP_FREEZE
                && ThreeBodyWorld.activeClimateMechanics() != ClimateEra.COLD)
                || world.getLightLevel(LightType.SKY, pos) < 8
                || world.getBlockState(pos.down()).isIn(world.getDimension().infiniburn())) {
            return;
        }

        world.removeBlock(pos, false);
        ci.cancel();
    }
}
