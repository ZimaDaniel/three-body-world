package cz.labros.threebody;

import net.fabricmc.fabric.api.tag.convention.v2.ConventionalBiomeTags;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;

/**
 * Precipitation for biomes that are dry in vanilla, such as savannas. Deserts
 * and badlands stay dry. Shared by server logic and client rendering, so that
 * both always agree on where it rains.
 */
public final class ClimateRain {
    private ClimateRain() {
    }

    /** NONE for biomes that are not affected, including those with vanilla rain. */
    public static Biome.Precipitation inDryBiome(World world, BlockPos pos) {
        RegistryEntry<Biome> biome = world.getBiome(pos);
        if (biome.value().hasPrecipitation()
                || biome.matchesKey(BiomeKeys.DESERT)
                || biome.isIn(ConventionalBiomeTags.IS_DESERT)
                || biome.isIn(BiomeTags.IS_BADLANDS)) {
            return Biome.Precipitation.NONE;
        }
        return biome.value().isCold(pos, world.getSeaLevel())
                ? Biome.Precipitation.SNOW
                : Biome.Precipitation.RAIN;
    }
}
