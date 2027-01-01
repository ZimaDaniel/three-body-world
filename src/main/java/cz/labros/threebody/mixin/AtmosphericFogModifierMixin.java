package cz.labros.threebody.mixin;

import cz.labros.threebody.ThreeBodyClientOrbit;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.render.fog.AtmosphericFogModifier;
import net.minecraft.client.render.fog.FogData;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.world.World;
import net.minecraft.world.LightType;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies the ThreeBodyWorld cold-era fog directly to the fog data consumed
 * by FogRenderer. This is intentionally client-only and runs after vanilla's
 * atmospheric/weather calculations so those values cannot wash out the
 * climate fog.
 */
@Mixin(AtmosphericFogModifier.class)
abstract class AtmosphericFogModifierMixin {
    /* Light haze of the stable era; raise the end distance for a weaker one. */
    @Unique private static final float STABLE_FOG_START = 48.0F;
    @Unique private static final float STABLE_FOG_END = 384.0F;

    @Unique private float threebodyworld$exposure = 1.0F;
    @Unique private long threebodyworld$lastNanos;

    @Inject(
            method = "applyStartEndModifier(Lnet/minecraft/client/render/fog/FogData;Lnet/minecraft/client/render/Camera;Lnet/minecraft/client/world/ClientWorld;FLnet/minecraft/client/render/RenderTickCounter;)V",
            at = @At("TAIL")
    )
    private void threebodyworld$applyClimateEraFog(
            FogData data,
            Camera camera,
            ClientWorld clientWorld,
            float tickProgress,
            RenderTickCounter renderTickCounter,
            CallbackInfo ci
    ) {
        if (!World.OVERWORLD.equals(clientWorld.getRegistryKey())) {
            return;
        }

        int sky = clientWorld.getLightLevel(LightType.SKY, camera.getBlockPos());
        float target = 0.18F + 0.82F * MathHelper.clamp((sky - 3) / 8.0F, 0.0F, 1.0F);
        long now = System.nanoTime();
        if (threebodyworld$lastNanos == 0L) {
            threebodyworld$lastNanos = now;
            threebodyworld$exposure = target;
        }
        float dt = Math.min(1.0F, (now - threebodyworld$lastNanos) / 1.0e9F);
        threebodyworld$lastNanos = now;
        threebodyworld$exposure += (target - threebodyworld$exposure)
                * (1.0F - (float) Math.exp(-dt));
        float exposure = threebodyworld$exposure;

        float coldBlend = ThreeBodyClientOrbit.climateFogBlend();
        float deepFreezeBlend = ThreeBodyClientOrbit.deepFreezeFogBlend();
        float heatBlend = ThreeBodyClientOrbit.heatFogBlend();
        float firestormBlend = ThreeBodyClientOrbit.firestormFogBlend();
        // The stable haze is the base under every climate fog. It never thins an
        // already denser fog, such as during rain.
        if (data.environmentalEnd > STABLE_FOG_END) {
            data.environmentalStart += (STABLE_FOG_START - data.environmentalStart) * exposure;
            data.environmentalEnd += (STABLE_FOG_END - data.environmentalEnd) * exposure;
        }

        /*
         * The climate channels fade at the same rate, so between two climate eras
         * their sum stays at one and the fog changes directly from one profile to
         * the other. The cold channel includes DEEP_FREEZE.
         */
        float deep = Math.min(deepFreezeBlend, coldBlend);
        float cold = coldBlend - deep;
        float total = cold + deep + heatBlend + firestormBlend;
        float blend = Math.min(1.0F, total) * exposure;
        if (blend <= 0.001F) {
            return;
        }

        // Weighted profile: COLD, DEEP_FREEZE, HEAT, FIRESTORM.
        float environmentalStart = (cold * -4.0F + deep * -8.0F
                + heatBlend * -2.0F + firestormBlend * -3.0F) / total;
        float environmentalEnd = (cold * 88.0F + deep * 64.0F
                + heatBlend * 160.0F + firestormBlend * 112.0F) / total;
        float skyEnd = (cold * 112.0F + deep * 80.0F
                + heatBlend * 192.0F + firestormBlend * 144.0F) / total;
        float cloudEnd = (cold * 144.0F + deep * 112.0F
                + heatBlend * 224.0F + firestormBlend * 176.0F) / total;

        data.environmentalStart += (environmentalStart - data.environmentalStart) * blend;
        data.environmentalEnd += (environmentalEnd - data.environmentalEnd) * blend;
        data.skyEnd += (skyEnd - data.skyEnd) * blend;
        data.cloudEnd += (cloudEnd - data.cloudEnd) * blend;
    }
}
