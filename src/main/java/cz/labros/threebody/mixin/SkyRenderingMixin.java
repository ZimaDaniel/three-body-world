package cz.labros.threebody.mixin;

import cz.labros.threebody.ThreeBodyClientOrbit;
import net.minecraft.client.render.SkyRendering;
import net.minecraft.world.MoonPhase;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;
import org.joml.Vector4f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyRendering.class)
abstract class SkyRenderingMixin {
    @Unique private static float threebodyworld$red = 1.0f;
    @Unique private static float threebodyworld$green = 1.0f;
    @Unique private static float threebodyworld$blue = 1.0f;
    @Unique private static float threebodyworld$diskScale = 1.0f;

    @Shadow
    private void renderSun(float alpha, MatrixStack matrices) { throw new AssertionError(); }

    private static final float THREEBODYWORLD_TWILIGHT_WIDTH_DEGREES = 22.0f;

    @Unique
    private static final ThreadLocal<Boolean> threebodyworld$allowNativeGlow =
            ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Shadow
    protected abstract void renderGlowingSky(
            MatrixStack matrices,
            float solarAngle,
            int color
    );

    /**
     * Vanilla calls this once for the single sun. Suppress that call.
     * Calls explicitly issued by this mod are allowed through the invoker
     * guard below, preserving the original Minecraft implementation.
     */
    @Inject(method = "renderGlowingSky", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$suppressUnmappedVanillaGlowCall(
            MatrixStack matrices,
            float solarAngle,
            int color,
            CallbackInfo ci
    ) {
        if (!Boolean.TRUE.equals(threebodyworld$allowNativeGlow.get())) {
            ci.cancel();
        }
    }


    /**
     * Draws the original Minecraft sunrise fan once per simulated star.
     * The vanilla fan geometry and dimensions are not modified; only its
     * native solar-angle and packed color inputs are adapted.
     */
    @Inject(method = "renderCelestialBodies", at = @At("HEAD"))
    private void threebodyworld$renderThreeNativeSunrises(
            MatrixStack matrices,
            float vanillaSunAngle,
            float moonAngle,
            float starAngle,
            MoonPhase moonPhase,
            float alpha,
            float starBrightness,
            CallbackInfo ci
    ) {
        SkyRendering renderer = (SkyRendering) (Object) this;
        threebodyworld$renderNativeSunrise(renderer, matrices, 0, 0xFFFFD34A);
        threebodyworld$renderNativeSunrise(renderer, matrices, 1, 0xFFFFA52A);
        threebodyworld$renderNativeSunrise(renderer, matrices, 2, 0xFFFFFFFF);
    }

    @Unique
    private static void threebodyworld$renderNativeSunrise(
            SkyRendering renderer,
            MatrixStack matrices,
            int star,
            int argb
    ) {
        float polarPitch = ThreeBodyClientOrbit.pitchDegrees(star);
        float elevationDegrees = 90.0f - polarPitch;
        float normalized = 1.0f - Math.min(
                1.0f,
                Math.abs(elevationDegrees) / THREEBODYWORLD_TWILIGHT_WIDTH_DEGREES
        );

        // Smooth fade through the vanilla-style horizon twilight band.
        float fade = normalized * normalized * (3.0f - 2.0f * normalized);
        if (fade <= 0.001f) {
            return;
        }

        float apparentScale = Math.max(
                0.10f,
                Math.min(2.50f, ThreeBodyClientOrbit.apparentScale(star))
        );

        // Keep horizon-fan geometry independent from the visible solar disk.
        // Apparent size controls only intensity; it must not enlarge the fan.
        // This avoids the previous coupling where scaling the star disk also
        // changed the extent of its atmospheric twilight geometry.
        final float glowGeometryScale = 1.0f;
        float glowIntensity = Math.max(
                0.09f,
                Math.min(1.0f, apparentScale * apparentScale * 1.15f)
        );

        int sourceAlpha = (argb >>> 24) & 0xFF;
        int alpha = Math.max(0, Math.min(255,
                Math.round(sourceAlpha * fade * glowIntensity)));
        int color = (argb & 0x00FFFFFF) | (alpha << 24);

        /*
         * Vanilla sunrise/sunset is a horizon fan, not a halo around the sun.
         * Preserve its native X(90) and Z(90/270) transforms. Rotate the
         * complete fan around sky Y so its horizon direction follows
         * this star's azimuth. The additional quarter-turn compensates for the native fan's local
         * -X center axis: renderGlowingSky applies Z(90) before X(90),
         * so its fan center is not aligned with the celestial body's local +Z
         * direction. This maps the fan center onto the star's horizontal
         * azimuth without changing the fan geometry. Do not apply stellar pitch: pitch controls
         * twilight visibility, while the vanilla fan remains on the horizon.
         *
         * renderCelestialBodies uses the same base Y(-90) sky orientation
         * before applying individual celestial-body rotations.
         */
        float solarAngleRadians = 0.0f;

        SkyRenderingMixin mixin = (SkyRenderingMixin) (Object) renderer;
        matrices.push();
        try {
            // The former pair Y(-90) then Y(yaw + 90) is exactly Y(yaw).
            // Use one rotation to make the transform explicit and avoid
            // accumulating an unnecessary intermediate orientation.
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(
                    ThreeBodyClientOrbit.yawDegrees(star)
            ));
            matrices.scale(glowGeometryScale, glowGeometryScale, glowGeometryScale);

            threebodyworld$allowNativeGlow.set(Boolean.TRUE);
            try {
                mixin.renderGlowingSky(matrices, solarAngleRadians, color);
            } finally {
                threebodyworld$allowNativeGlow.remove();
            }
        } finally {
            matrices.pop();
        }
    }

    @ModifyVariable(method = "renderCelestialBodies", at = @At("HEAD"), argsOnly = true, index = 2)
    private float threebodyworld$freezeVanillaSunAngle(float original) { return 0.0f; }

    /**
     * Drive the native vanilla star field from the same server-authoritative
     * planetary rotation phase used to project the three simulated stars.
     */
    @ModifyVariable(method = "renderCelestialBodies", at = @At("HEAD"), argsOnly = true, index = 4)
    private float threebodyworld$applyPlanetaryStarFieldRotation(float original) {
        return ThreeBodyClientOrbit.planetRotationRadians();
    }

    @Redirect(method = "renderCelestialBodies", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/SkyRendering;renderMoon(Lnet/minecraft/world/MoonPhase;FLnet/minecraft/client/util/math/MatrixStack;)V"))
    private void threebodyworld$removeMoon(SkyRendering renderer, MoonPhase phase, float alpha, MatrixStack matrices) { }

    @Redirect(method = "renderCelestialBodies", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/SkyRendering;renderSun(FLnet/minecraft/client/util/math/MatrixStack;)V"))
    private void threebodyworld$renderThreeSuns(SkyRendering renderer, float alpha, MatrixStack matrices) {
        // Alpha is physically the largest, Beta the smallest and Gamma medium.
        // Each rendered scale already includes its server-computed perspective.
        threebodyworld$drawSun(alpha, matrices, 0, ThreeBodyClientOrbit.apparentScale(0), 1.00f, 0.75f, 0.12f);
        threebodyworld$drawSun(alpha, matrices, 1, ThreeBodyClientOrbit.apparentScale(1), 1.00f, 0.05f, 0.03f);
        threebodyworld$drawSun(alpha, matrices, 2, ThreeBodyClientOrbit.apparentScale(2), 1.00f, 1.00f, 1.00f);
    }

    @ModifyArg(method = "renderSun", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gl/DynamicUniforms;write(Lorg/joml/Matrix4fc;Lorg/joml/Vector4fc;Lorg/joml/Vector3fc;Lorg/joml/Matrix4fc;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"), index = 0)
    private Matrix4fc threebodyworld$applySunScale(Matrix4fc original) {
        // Scale only the celestial disk's two in-plane axes. This modifies
        // the model basis, not its translation, and does not affect the
        // independently rendered horizon glow.
        return new Matrix4f(original).scale(
                threebodyworld$diskScale,
                1.0f,
                threebodyworld$diskScale
        );
    }

    @ModifyArg(method = "renderSun", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gl/DynamicUniforms;write(Lorg/joml/Matrix4fc;Lorg/joml/Vector4fc;Lorg/joml/Vector3fc;Lorg/joml/Matrix4fc;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"), index = 1)
    private Vector4fc threebodyworld$modifySunColor(Vector4fc original) {
        return new Vector4f(threebodyworld$red, threebodyworld$green, threebodyworld$blue, original.w());
    }

    @Unique
    private void threebodyworld$drawSun(float alpha, MatrixStack matrices, int star, float scale, float red, float green, float blue) {
        threebodyworld$red = red;
        threebodyworld$green = green;
        threebodyworld$blue = blue;
        threebodyworld$diskScale = Math.max(0.10f, Math.min(2.50f, scale));
        matrices.push();
        try {
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(ThreeBodyClientOrbit.yawDegrees(star)));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(ThreeBodyClientOrbit.pitchDegrees(star)));
            renderSun(alpha, matrices);
        } finally {
            matrices.pop();
            threebodyworld$red = 1.0f;
            threebodyworld$green = 1.0f;
            threebodyworld$blue = 1.0f;
            threebodyworld$diskScale = 1.0f;
        }
    }
}
