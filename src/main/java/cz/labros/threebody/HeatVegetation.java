package cz.labros.threebody;

import net.minecraft.world.World;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Client-only gradual vegetation tint progression for HEAT and FIRESTORM/CHAOS.
 * Progress is read by chunk-building threads; queue mutation stays on the client thread.
 */
public final class HeatVegetation {
    private static volatile float heatProgress;
    private static volatile float firestormProgress;
    /** The tint is shown in the Overworld only. */
    private static volatile boolean tinting = true;
    private static float drawnHeat;
    private static float drawnFirestorm;
    private static final List<int[]> queue = new ArrayList<>();

    private HeatVegetation() {
    }

    public static void tick(MinecraftClient client, ClimateEra era) {
        if (client.isPaused() || client.world == null || client.player == null) {
            return;
        }
        tinting = World.OVERWORLD.equals(client.world.getRegistryKey());
        if (!tinting) {
            queue.clear();
            return;
        }

        boolean heatActive = era == ClimateEra.HEAT;
        boolean firestormActive = era == ClimateEra.FIRESTORM || era == ClimateEra.CHAOS;
        heatProgress = MathHelper.clamp(heatProgress
                + (heatActive ? 1.0F / 1200.0F : -1.0F / 3600.0F), 0.0F, 1.0F);
        firestormProgress = MathHelper.clamp(firestormProgress
                + (firestormActive ? 1.0F / 1200.0F : -1.0F / 3600.0F), 0.0F, 1.0F);

        boolean heatSettled = heatProgress == 0.0F || heatProgress == 1.0F;
        boolean firestormSettled = firestormProgress == 0.0F || firestormProgress == 1.0F;
        boolean needsRedraw = heatProgress != drawnHeat || firestormProgress != drawnFirestorm;
        if (queue.isEmpty() && needsRedraw
                && ((heatSettled && firestormSettled)
                || Math.abs(heatProgress - drawnHeat) >= 0.05F
                || Math.abs(firestormProgress - drawnFirestorm) >= 0.05F)) {
            drawnHeat = heatProgress;
            drawnFirestorm = firestormProgress;
            fill(client);
        }

        for (int i = 0; i < 8 && !queue.isEmpty(); i++) {
            int[] section = queue.remove(queue.size() - 1);
            client.worldRenderer.scheduleChunkRenders(
                    section[0], section[1], section[2],
                    section[0], section[1], section[2]
            );
        }
    }

    private static void fill(MinecraftClient client) {
        int radius = client.options.getClampedViewDistance() + 2;
        int centerChunkX = client.player.getBlockX() >> 4;
        int centerChunkZ = client.player.getBlockZ() >> 4;

        for (int x = centerChunkX - radius; x <= centerChunkX + radius; x++) {
            for (int z = centerChunkZ - radius; z <= centerChunkZ + radius; z++) {
                if (!client.world.isChunkLoaded(x, z)) {
                    continue;
                }
                int topSection = client.world.getTopY(
                        Heightmap.Type.MOTION_BLOCKING, x * 16 + 8, z * 16 + 8
                ) >> 4;
                for (int y = topSection - 2; y <= topSection; y++) {
                    queue.add(new int[]{x, y, z});
                }
            }
        }
        Collections.shuffle(queue);
    }

    /** Returns the gradual HEAT/CHAOS yellowing amount at a block position. */
    public static float heatAmount(BlockPos pos) {
        return amount(heatProgress, pos);
    }

    /** Returns the gradual FIRESTORM/CHAOS dark-brown tint amount at a block position. */
    public static float firestormAmount(BlockPos pos) {
        return amount(firestormProgress, pos);
    }

    private static float amount(float progress, BlockPos pos) {
        // Most of the time nothing is tinted; skip hashing during chunk builds.
        if (progress <= 0.0F || !tinting) {
            return 0.0F;
        }
        float patch = hash(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2);
        float block = hash(pos.getX(), pos.getY(), pos.getZ());
        float threshold = (0.75F * patch + 0.25F * block) * 0.85F;
        return MathHelper.clamp((progress - threshold) / 0.15F, 0.0F, 1.0F);
    }

    private static float hash(int x, int y, int z) {
        long h = x * 341873128712L ^ y * 42317861L ^ z * 132897987541L;
        h = (h ^ (h >>> 29)) * 0xbf584e5e9ce4e5b9L;
        return ((h >>> 40) & 0xFFFF) / 65535.0F;
    }

    public static void reset() {
        heatProgress = 0.0F;
        firestormProgress = 0.0F;
        tinting = true;
        drawnHeat = 0.0F;
        drawnFirestorm = 0.0F;
        queue.clear();
    }
}
