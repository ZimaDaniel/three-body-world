package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEffects;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.consume.ClearAllEffectsConsumeEffect;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

/** Milk (and a totem) leaves the effects applied by the climate in place. */
@Mixin(ClearAllEffectsConsumeEffect.class)
abstract class MilkClimateMixin {

    @Redirect(
            method = "onConsume",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/entity/LivingEntity;clearStatusEffects()Z"
            )
    )
    private boolean threebodyworld$keepClimateEffects(LivingEntity user) {
        List<StatusEffectInstance> climate = user.getStatusEffects().stream()
                .filter(MilkClimateMixin::threebodyworld$isFromClimate)
                .map(StatusEffectInstance::new)
                .toList();
        boolean cleared = user.clearStatusEffects();
        climate.forEach(user::addStatusEffect);
        ClimateEffects.onEffectsCleared(user);
        return cleared;
    }

    /*
     * The mod applies its effects either as ambient or without particles.
     * Potions, arrows and shulkers do neither, so milk still cures those.
     */
    private static boolean threebodyworld$isFromClimate(StatusEffectInstance effect) {
        var type = effect.getEffectType();
        return (effect.isAmbient() || !effect.shouldShowParticles())
                && (type.equals(StatusEffects.HUNGER)
                || type.equals(StatusEffects.SLOWNESS)
                || type.equals(StatusEffects.WITHER)
                || type.equals(StatusEffects.LEVITATION)
                || type.equals(StatusEffects.SLOW_FALLING));
    }
}
