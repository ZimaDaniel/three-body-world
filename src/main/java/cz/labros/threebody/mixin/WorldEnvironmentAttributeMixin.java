package cz.labros.threebody.mixin;

import cz.labros.threebody.SunLight;
import cz.labros.threebody.ClimateEra;
import cz.labros.threebody.ThreeBodyWorld;
import net.minecraft.entity.ai.brain.Activity;
import net.minecraft.util.TriState;
import net.minecraft.world.World;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.attribute.WorldEnvironmentAttributeAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-safe gameplay environment attributes driven by the authoritative
 * three-star illumination. Client-only visual attributes live in
 * ClientWorldEnvironmentAttributeMixin to avoid loading client classes on a
 * dedicated server.
 */
@Mixin(WorldEnvironmentAttributeAccess.class)
abstract class WorldEnvironmentAttributeMixin {

    private static final float MINIMUM_GAMEPLAY_SKY_LIGHT = 0.2667F;
    @Inject(method = "addModifiersFromWorld", at = @At("TAIL"))
    private static void threebodyworld$addStellarGameplayModifiers(
            WorldEnvironmentAttributeAccess.Builder builder,
            World world,
            CallbackInfo ci
    ) {
        if (world.isClient()
                || !World.OVERWORLD.equals(world.getRegistryKey())) {
            return;
        }

        builder.constant(
                EnvironmentAttributes.SKY_LIGHT_LEVEL_GAMEPLAY,
                base -> {
                    float light = SunLight.get(world);
                    if (!Float.isFinite(light)) {
                        return base;
                    }
                    return base * threebodyworld$lerpGameplay(
                            light,
                            MINIMUM_GAMEPLAY_SKY_LIGHT,
                            1.0F
                    );
                }
        );

        builder.constant(
                EnvironmentAttributes.MONSTERS_BURN_GAMEPLAY,
                base -> ThreeBodyWorld.activeClimateMechanics() != ClimateEra.DEEP_FREEZE
                        && ThreeBodyWorld.activeClimateMechanics() != ClimateEra.COLD
                        && SunLight.shouldMonstersBurn(world, base)
        );

        builder.positional(
                EnvironmentAttributes.WATER_EVAPORATES_GAMEPLAY,
                (base, pos, weights) -> base
                        || (ThreeBodyWorld.activeClimateMechanics() == ClimateEra.FIRESTORM
                        && world.isSkyVisible(BlockPos.ofFloored(pos)))
        );

        builder.positional(
                EnvironmentAttributes.SNOW_GOLEM_MELTS_GAMEPLAY,
                (base, pos, weights) -> base
                        || ThreeBodyWorld.activeClimateMechanics() == ClimateEra.HEAT
                        || ThreeBodyWorld.activeClimateMechanics() == ClimateEra.FIRESTORM
        );

        builder.constant(
                EnvironmentAttributes.CAN_PILLAGER_PATROL_SPAWN_GAMEPLAY,
                base -> base && !ThreeBodyWorld.isClimateExtreme()
        );

        builder.constant(
                EnvironmentAttributes.VILLAGER_ACTIVITY_GAMEPLAY,
                base -> threebodyworld$shelter(world)
                        ? Activity.REST
                        : (base == Activity.REST ? Activity.IDLE : base)
        );

        builder.constant(
                EnvironmentAttributes.BABY_VILLAGER_ACTIVITY_GAMEPLAY,
                base -> threebodyworld$shelter(world)
                        ? Activity.REST
                        : (base == Activity.REST ? Activity.IDLE : base)
        );

        builder.constant(
                EnvironmentAttributes.BEES_STAY_IN_HIVE_GAMEPLAY,
                base -> threebodyworld$shelter(world) || base
        );

        // Removing the vanilla day and moon timelines also removed these; with
        // only the defaults, creakings never wake, eyeblossoms never change,
        // turtle eggs never hatch, swamps spawn no slimes and cats bring no gifts.
        builder.constant(
                EnvironmentAttributes.CREAKING_ACTIVE_GAMEPLAY,
                base -> base || threebodyworld$night(world)
        );

        builder.constant(
                EnvironmentAttributes.EYEBLOSSOM_OPEN_GAMEPLAY,
                base -> threebodyworld$night(world) ? TriState.TRUE : TriState.FALSE
        );

        builder.constant(
                EnvironmentAttributes.TURTLE_EGG_HATCH_CHANCE_GAMEPLAY,
                base -> Math.max(base, threebodyworld$night(world) ? 0.1F : 0.002F)
        );

        // Average of the vanilla moon cycle (0 to 0.5); there is no moon here.
        builder.constant(
                EnvironmentAttributes.SURFACE_SLIME_SPAWN_CHANCE_GAMEPLAY,
                base -> Math.max(base, 0.25F)
        );

        builder.constant(
                EnvironmentAttributes.CAT_WAKING_UP_GIFT_CHANCE_GAMEPLAY,
                base -> Math.max(base, 0.7F)
        );
    }

    private static boolean threebodyworld$night(World world) {
        float light = SunLight.get(world);
        return Float.isFinite(light) && light < 0.2F;
    }

    private static boolean threebodyworld$shelter(World world) {
        if (ThreeBodyWorld.activeClimateEra() != ClimateEra.STABLE) {
            return true;
        }

        float light = SunLight.get(world);
        return Float.isFinite(light) && light < 0.2F;
    }

    private static float threebodyworld$lerpGameplay(float delta, float start, float end) {
        float clamped = Math.max(0.0F, Math.min(1.0F, delta));
        return start + (end - start) * clamped;
    }
}
