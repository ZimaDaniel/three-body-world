package cz.labros.threebody.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Server-authoritative apparent sky coordinates for the three stars.
 *
 * The physical 3D simulation stays on the server. Clients receive the
 * projected azimuth, polar pitch and apparent angular scale for each star.
 */
public record CelestialSyncPayload(
        float alphaYaw,
        float alphaPitch,
        float alphaScale,
        float betaYaw,
        float betaPitch,
        float betaScale,
        float gammaYaw,
        float gammaPitch,
        float gammaScale,
        float illumination,
        float planetRotationRadians,
        int climateEraOrdinal,
        int chaosPhaseOrdinal
) implements CustomPayload {
    public static final Id<CelestialSyncPayload> ID =
            new Id<>(Identifier.of("threebodyworld", "celestial_sync_v4"));

    public static final PacketCodec<RegistryByteBuf, CelestialSyncPayload> CODEC =
            PacketCodec.of(CelestialSyncPayload::write, CelestialSyncPayload::new);

    private CelestialSyncPayload(RegistryByteBuf buf) {
        this(
                buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readVarInt(),
                buf.readVarInt()
        );
    }

    private void write(RegistryByteBuf buf) {
        buf.writeFloat(alphaYaw);
        buf.writeFloat(alphaPitch);
        buf.writeFloat(alphaScale);
        buf.writeFloat(betaYaw);
        buf.writeFloat(betaPitch);
        buf.writeFloat(betaScale);
        buf.writeFloat(gammaYaw);
        buf.writeFloat(gammaPitch);
        buf.writeFloat(gammaScale);
        buf.writeFloat(illumination);
        buf.writeFloat(planetRotationRadians);
        buf.writeVarInt(climateEraOrdinal);
        buf.writeVarInt(chaosPhaseOrdinal);
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
