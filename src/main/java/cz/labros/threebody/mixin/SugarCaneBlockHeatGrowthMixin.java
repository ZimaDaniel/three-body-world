package cz.labros.threebody.mixin;

import net.minecraft.world.World;
import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.block.BlockState;
import net.minecraft.block.SugarCaneBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SugarCaneBlock.class)
abstract class SugarCaneBlockHeatGrowthMixin {
    private static final ThreadLocal<Boolean> THREEBODYWORLD_EXTRA_TICK =
            ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Inject(method = "randomTick", at = @At("RETURN"))
    private void threebodyworld$addHeatGrowthChance(
            BlockState state,
            ServerWorld world,
            BlockPos pos,
            Random random,
            CallbackInfo callbackInfo
    ) {
        if (THREEBODYWORLD_EXTRA_TICK.get()
                || !World.OVERWORLD.equals(world.getRegistryKey())
                || ThreeBodyWorld.activeClimateMechanics() != ClimateEra.HEAT
                || !random.nextBoolean()) {
            return;
        }

        THREEBODYWORLD_EXTRA_TICK.set(Boolean.TRUE);
        try {
            BlockState current = world.getBlockState(pos);
            if (current.isOf(state.getBlock())) {
                current.randomTick(world, pos, random);
            }
        } finally {
            THREEBODYWORLD_EXTRA_TICK.set(Boolean.FALSE);
        }
    }
}
