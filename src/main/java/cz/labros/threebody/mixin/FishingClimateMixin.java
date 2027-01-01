package cz.labros.threebody.mixin;

import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.entity.projectile.FishingBobberEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Boiling water gives up cooked cod and salmon, and no other fish. */
@Mixin(FishingBobberEntity.class)
abstract class FishingClimateMixin {
    @ModifyArg(method = "use", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/ItemEntity;<init>(Lnet/minecraft/world/World;DDDLnet/minecraft/item/ItemStack;)V"),
            index = 4)
    private ItemStack threebodyworld$boiledCatch(ItemStack caught) {
        FishingBobberEntity bobber = (FishingBobberEntity) (Object) this;
        World world = bobber.getEntityWorld();
        if (!World.OVERWORLD.equals(world.getRegistryKey())
                || ThreeBodyWorld.activeClimateMechanics() != ClimateEra.FIRESTORM
                || !world.isSkyVisible(bobber.getBlockPos().up())) {
            return caught;
        }
        if (caught.isOf(Items.COD)) {
            return new ItemStack(Items.COOKED_COD, caught.getCount());
        }
        if (caught.isOf(Items.SALMON)) {
            return new ItemStack(Items.COOKED_SALMON, caught.getCount());
        }
        if (caught.isOf(Items.TROPICAL_FISH) || caught.isOf(Items.PUFFERFISH)) {
            return ItemStack.EMPTY;
        }
        return caught;
    }
}
