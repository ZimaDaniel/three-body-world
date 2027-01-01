package cz.labros.threebody.mixin;

import cz.labros.threebody.SunLight;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.DaylightDetectorBlock;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Makes the vanilla daylight detector use the server-authoritative stellar
 * illumination instead of the vanilla world-clock sun angle.
 *
 * The block remains entirely server-authoritative: its POWER property is
 * updated on the logical server and then synchronized by Minecraft normally.
 */
@Mixin(DaylightDetectorBlock.class)
abstract class DaylightDetectorMixin {

    @Inject(
            method = "updateState",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void threebodyworld$useStellarDaylight(
            BlockState state,
            World world,
            BlockPos pos,
            CallbackInfo ci
    ) {
        if (world.isClient()
                || !World.OVERWORLD.equals(world.getRegistryKey())) {
            return;
        }

        float illumination = SunLight.get(world);
        if (!Float.isFinite(illumination)) {
            // Preserve vanilla behavior until the first authoritative server
            // illumination sample has been published for this world.
            return;
        }

        float skyVisibility = world.isSkyVisible(pos.up()) ? 1.0F : 0.0F;
        float rain = threebodyworld$clamp01(world.getRainGradient(1.0F));
        float thunder = threebodyworld$clamp01(world.getThunderGradient(1.0F));
        float weatherFactor = 1.0F - rain * 0.20F - thunder * 0.20F;

        int power = Math.round(
                15.0F * threebodyworld$clamp01(illumination)
                        * skyVisibility
                        * threebodyworld$clamp01(weatherFactor)
        );

        if (state.get(DaylightDetectorBlock.INVERTED)) {
            power = 15 - power;
        }

        if (state.get(DaylightDetectorBlock.POWER) != power) {
            world.setBlockState(
                    pos,
                    state.with(DaylightDetectorBlock.POWER, power),
                    Block.NOTIFY_ALL
            );
        }

        ci.cancel();
    }

    private static float threebodyworld$clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
