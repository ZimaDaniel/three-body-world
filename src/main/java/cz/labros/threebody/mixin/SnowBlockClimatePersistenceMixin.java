package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyClientOrbit;
import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SnowBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;
import net.minecraft.world.WorldView;
import net.minecraft.world.tick.ScheduledTickView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes snow layers valid on ice and keeps them there during cold climate eras.
 * Both placement validation and subsequent neighbor updates must accept ice:
 * protecting only getStateForNeighborUpdate is not sufficient.
 */
@Mixin(SnowBlock.class)
abstract class SnowBlockClimatePersistenceMixin {
    @Inject(method = "canPlaceAt", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$allowSnowPlacementOnIce(
            BlockState state,
            WorldView world,
            BlockPos pos,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (isColdClimate(world) && isIce(world.getBlockState(pos.down()))) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "getStateForNeighborUpdate", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$keepSnowSupportedByIce(
            BlockState state,
            WorldView world,
            ScheduledTickView tickView,
            BlockPos pos,
            Direction direction,
            BlockPos neighborPos,
            BlockState neighborState,
            Random random,
            CallbackInfoReturnable<BlockState> cir
    ) {
        if (direction == Direction.DOWN
                && isColdClimate(world)
                && isIce(neighborState)) {
            cir.setReturnValue(state);
        }
    }

    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$preventSnowMeltOnIce(
            BlockState state,
            ServerWorld world,
            BlockPos pos,
            Random random,
            CallbackInfo ci
    ) {
        if (isColdClimate(world) && isIce(world.getBlockState(pos.down()))) {
            ci.cancel();
        }
    }

    private static boolean isColdClimate(WorldView worldView) {
        if (!(worldView instanceof World world) || !World.OVERWORLD.equals(world.getRegistryKey())) {
            return false;
        }

        ClimateEra era = world.isClient()
                ? ThreeBodyClientOrbit.climateMechanics()
                : ThreeBodyWorld.activeClimateMechanics();
        return era == ClimateEra.DEEP_FREEZE || era == ClimateEra.COLD;
    }

    private static boolean isIce(BlockState state) {
        return state.isOf(Blocks.ICE)
                || state.isOf(Blocks.FROSTED_ICE)
                || state.isOf(Blocks.PACKED_ICE)
                || state.isOf(Blocks.BLUE_ICE);
    }
}
