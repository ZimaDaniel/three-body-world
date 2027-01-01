package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.block.BlockState;
import net.minecraft.block.PropaguleBlock;
import net.minecraft.block.SaplingBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Saplings under the open sky grow three times as fast in STABLE, so that burnt
 * forests return before the next era. Mangrove propagules have their own tick.
 */
@Mixin({SaplingBlock.class, PropaguleBlock.class})
abstract class SaplingStableGrowthMixin {
    /** Growth rolls in addition to the vanilla one. */
    private static final int THREEBODYWORLD$EXTRA_ROLLS = 2;

    @Inject(method = "randomTick", at = @At("RETURN"))
    private void threebodyworld$growFasterInStable(
            BlockState state,
            ServerWorld world,
            BlockPos pos,
            Random random,
            CallbackInfo ci
    ) {
        if (!World.OVERWORLD.equals(world.getRegistryKey())
                || ThreeBodyWorld.activeClimateEra() != ClimateEra.STABLE
                || (state.contains(Properties.HANGING) && state.get(Properties.HANGING))
                || !world.isSkyVisible(pos)) {
            return;
        }
        for (int roll = 0; roll < THREEBODYWORLD$EXTRA_ROLLS; roll++) {
            // The vanilla chance and light level; the first roll may have grown the tree.
            BlockState current = world.getBlockState(pos);
            if (!current.isOf(state.getBlock())
                    || !(current.getBlock() instanceof SaplingBlock sapling)
                    || world.getLightLevel(pos.up()) < 9) {
                return;
            }
            if (random.nextInt(7) == 0) {
                sapling.generate(world, pos, current, random);
            }
        }
    }
}
