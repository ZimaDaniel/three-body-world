package cz.labros.threebody;

import cz.labros.threebody.network.CelestialSyncPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

public final class ThreeBodyWorldClient implements ClientModInitializer {
    private static int steamParticleTicker = 0;

    @Override
    public void onInitializeClient() {
        ClientPlayConnectionEvents.DISCONNECT.register(
                (handler, client) -> {
                    ThreeBodyClientOrbit.reset();
                    steamParticleTicker = 0;
                    ClimateClientEffects.reset();
                    HeatVegetation.reset();
                }
        );

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.world == null || client.player == null) {
                return;
            }

            if (!client.isPaused()) {
                ThreeBodyClientOrbit.updatePrecipitation(client.world.getRainGradient(1.0F));
            }

            ClimateEra currentEra = ThreeBodyClientOrbit.climateEra();
            ClimateEra mechanics = ThreeBodyClientOrbit.climateMechanics();
            HeatVegetation.tick(client, currentEra);

            ClimateClientEffects.tick(client, mechanics);

            if (mechanics != ClimateEra.HEAT && mechanics != ClimateEra.FIRESTORM) {
                steamParticleTicker = 0;
                return;
            }

            // FIRESTORM emits the same steam wisps slightly more often than HEAT.
            int steamInterval = mechanics == ClimateEra.FIRESTORM ? 3 : 4;
            if (++steamParticleTicker < steamInterval) {
                return;
            }
            steamParticleTicker = 0;

            // Client-only steam wisps, sampled within 24 blocks of the player.
            for (int attempt = 0; attempt < 2; attempt++) {
                int x = client.player.getBlockX() + client.world.random.nextInt(49) - 24;
                int z = client.player.getBlockZ() + client.world.random.nextInt(49) - 24;
                if (!client.world.isChunkLoaded(x >> 4, z >> 4)) {
                    continue;
                }
                int topY = client.world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z);
                BlockPos waterPos = new BlockPos(x, topY - 1, z);
                if (!client.world.getBlockState(waterPos).isOf(Blocks.WATER)
                        || !client.world.getFluidState(waterPos).isStill()
                        || !client.world.isSkyVisible(waterPos.up())) {
                    continue;
                }
                double px = x + 0.2 + client.world.random.nextDouble() * 0.6;
                double py = waterPos.getY() + 1.05;
                double pz = z + 0.2 + client.world.random.nextDouble() * 0.6;
                client.particleManager.addParticle(
                        ParticleTypes.CLOUD,
                        px, py, pz,
                        (client.world.random.nextDouble() - 0.5) * 0.008,
                        0.008 + client.world.random.nextDouble() * 0.012,
                        (client.world.random.nextDouble() - 0.5) * 0.008
                );
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(
                CelestialSyncPayload.ID,
                (payload, context) -> MinecraftClient.getInstance().execute(() ->
                        ThreeBodyClientOrbit.setSnapshot(
                                payload.alphaYaw(),
                                payload.alphaPitch(),
                                payload.alphaScale(),
                                payload.betaYaw(),
                                payload.betaPitch(),
                                payload.betaScale(),
                                payload.gammaYaw(),
                                payload.gammaPitch(),
                                payload.gammaScale(),
                                payload.illumination(),
                                payload.planetRotationRadians(),
                                payload.climateEraOrdinal(),
                                payload.chaosPhaseOrdinal()
                        ))
        );
    }
}
