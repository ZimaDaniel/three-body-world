package cz.labros.threebody.mixin;

import net.minecraft.world.World;
import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Prevents animal breeding outside the stable climate era without consuming
 * the player's breeding item. Existing love state is cleared server-side so
 * animals cannot unexpectedly breed immediately after the next stable era.
 */
@Mixin(AnimalEntity.class)
abstract class AnimalClimateMixin {

    @Inject(method = "interactMob", at = @At("HEAD"), cancellable = true)
    private void threebodyworld$preventBreedingFoodConsumption(
            PlayerEntity player,
            Hand hand,
            CallbackInfoReturnable<ActionResult> cir
    ) {
        AnimalEntity animal = (AnimalEntity) (Object) this;
        if (animal.getEntityWorld().isClient()
                || !World.OVERWORLD.equals(animal.getEntityWorld().getRegistryKey())
                || ThreeBodyWorld.activeClimateEra() == ClimateEra.STABLE) {
            return;
        }

        ItemStack heldStack = player.getStackInHand(hand);
        if (animal.isBreedingItem(heldStack)) {
            cir.setReturnValue(ActionResult.PASS);
        }
    }

    @Inject(method = "tickMovement", at = @At("HEAD"))
    private void threebodyworld$clearLoveStateOutsideStable(CallbackInfo ci) {
        AnimalEntity animal = (AnimalEntity) (Object) this;
        if (!animal.getEntityWorld().isClient()
                && World.OVERWORLD.equals(animal.getEntityWorld().getRegistryKey())
                && ThreeBodyWorld.activeClimateEra() != ClimateEra.STABLE) {
            animal.resetLoveTicks();
        }
    }
}
