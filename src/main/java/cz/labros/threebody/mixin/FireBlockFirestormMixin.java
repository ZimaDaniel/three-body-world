package cz.labros.threebody.mixin;

import cz.labros.threebody.BurntTreeController;
import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.SunLight;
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

/**
 * FIRESTORM wildfires need the sun: without direct sunlight exposed Overworld
 * fire goes out. Also reports burnt blocks, so that loose logs can fall.
 */
@Mixin(FireBlock.class)
abstract class FireBlockFirestormMixin {
    @Inject(method = "scheduledTick", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$extinguishWithoutSun(
            BlockState state,
            ServerWorld world,
            BlockPos pos,
            Random random,
            CallbackInfo ci
    ) {
        if (!World.OVERWORLD.equals(world.getRegistryKey())
                || ThreeBodyWorld.activeClimateMechanics() != ClimateEra.FIRESTORM
                || SunLight.isDirectSun(world)
                || world.getLightLevel(LightType.SKY, pos) < 8
                || world.getBlockState(pos.down()).isIn(world.getDimension().infiniburn())) {
            return;
        }

        world.removeBlock(pos, false);
        BurntTreeController.onBurnt(world, pos);
        ci.cancel();
    }

    @Inject(
            method = "trySpreadingFire",
            at = {
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/World;setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;I)Z"
                    ),
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/World;removeBlock(Lnet/minecraft/util/math/BlockPos;Z)Z"
                    )
            }
    )
    private void threebodyworld$reportBurntBlock(
            World world,
            BlockPos pos,
            int spreadFactor,
            Random random,
            int currentAge,
            CallbackInfo ci
    ) {
        BurntTreeController.onBurnt(world, pos);
    }
}
