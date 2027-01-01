package cz.labros.threebody.mixin;

import net.minecraft.world.World;
import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ActionResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Horses, donkeys, llamas and camels feed outside AnimalEntity.interactMob. */
@Mixin(AbstractHorseEntity.class)
abstract class AbstractHorseClimateMixin {

    @Inject(method = "interactHorse", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$preventBreedingFoodConsumption(
            PlayerEntity player,
            ItemStack stack,
            CallbackInfoReturnable<ActionResult> cir
    ) {
        AbstractHorseEntity horse = (AbstractHorseEntity) (Object) this;
        if (!horse.getEntityWorld().isClient()
                && World.OVERWORLD.equals(horse.getEntityWorld().getRegistryKey())
                && ThreeBodyWorld.activeClimateEra() != ClimateEra.STABLE
                && horse.isBreedingItem(stack)) {
            cir.setReturnValue(ActionResult.PASS);
        }
    }
}
