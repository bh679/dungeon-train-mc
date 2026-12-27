package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.JourneyMapRadarClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: whether this world has said yes to JourneyMap's entity radar, so the Server
 * Admin screen asks only when it hasn't. Sent on login and when a player says yes.
 */
public record JourneyMapRadarStatePacket(boolean allowed) implements CustomPacketPayload {

    public static final Type<JourneyMapRadarStatePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "journeymap_radar_state"));

    public static final StreamCodec<FriendlyByteBuf, JourneyMapRadarStatePacket> STREAM_CODEC =
        StreamCodec.of(
            (buf, pkt) -> buf.writeBoolean(pkt.allowed()),
            buf -> new JourneyMapRadarStatePacket(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(JourneyMapRadarStatePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> JourneyMapRadarClient.setRadarAllowed(packet.allowed()));
    }
}
