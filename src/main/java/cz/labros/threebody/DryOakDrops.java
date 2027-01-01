package cz.labros.threebody;

import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.Items;
import net.minecraft.loot.context.LootContextParameters;
import net.minecraft.world.World;

/** Oaks dried out by the heat drop no apples, neither when broken nor by decay. */
final class DryOakDrops {
    private DryOakDrops() {
    }

    static void register() {
        LootTableEvents.MODIFY_DROPS.register((table, context, drops) -> {
            BlockState state = context.get(LootContextParameters.BLOCK_STATE);
            if (state == null
                    || !(state.isOf(Blocks.OAK_LEAVES) || state.isOf(Blocks.DARK_OAK_LEAVES))
                    || !World.OVERWORLD.equals(context.getWorld().getRegistryKey())
                    || !isDryEra(ThreeBodyWorld.activeClimateEra())) {
                return;
            }
            drops.removeIf(stack -> stack.isOf(Items.APPLE));
        });
    }

    /** The eras in which the client tints vegetation dry. */
    private static boolean isDryEra(ClimateEra era) {
        return era == ClimateEra.HEAT
                || era == ClimateEra.FIRESTORM
                || era == ClimateEra.CHAOS;
    }
}
