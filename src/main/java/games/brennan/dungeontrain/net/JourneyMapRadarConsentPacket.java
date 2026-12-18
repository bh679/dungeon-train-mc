package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.JourneyMapRadarIntegrity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: the player answered "Turn on (Free Play)" to DT's JourneyMap entity radar
 * question. Only records a short-lived consent; the world is marked when the save it belongs to
 * arrives — see {@link JourneyMapRadarIntegrity}.
 *
 * <p>Handled straight on the network thread, not queued: JourneyMap's save packets follow it on
 * the same connection, and the consent must be in place before the server thread reaches them.
 * {@link JourneyMapRadarIntegrity#grantConsent} only reads the ops list and writes a concurrent map.</p>
 */
public record JourneyMapRadarConsentPacket() implements CustomPacketPayload {

    public static final Type<JourneyMapRadarConsentPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "journeymap_radar_consent"));

    public static final StreamCodec<FriendlyByteBuf, JourneyMapRadarConsentPacket> STREAM_CODEC =
        StreamCodec.unit(new JourneyMapRadarConsentPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(JourneyMapRadarConsentPacket packet, IPayloadContext ctx) {
        if (ctx.player() instanceof ServerPlayer player) {
            JourneyMapRadarIntegrity.grantConsent(player);
        }
    }
}
