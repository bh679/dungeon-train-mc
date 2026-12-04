package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.market.MarketKeys;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: the secret the relay gave this player's own client for their unproven Riding
 * Trader account ({@code client/MarketKeyClient}), so the server can act as that account
 * ({@link MarketKeys}). Sent once per login, after network consent.
 */
public record MarketKeyPacket(String secret) implements CustomPacketPayload {

    public static final Type<MarketKeyPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "market_key"));

    /** A secret is 64 hex characters; nothing longer is ever read. */
    static final int MAX_CHARS = 64;

    public static final StreamCodec<FriendlyByteBuf, MarketKeyPacket> STREAM_CODEC =
        StreamCodec.of(MarketKeyPacket::encode, MarketKeyPacket::decode);

    private static void encode(FriendlyByteBuf buf, MarketKeyPacket pkt) {
        buf.writeUtf(pkt.secret(), MAX_CHARS);
    }

    private static MarketKeyPacket decode(FriendlyByteBuf buf) {
        return new MarketKeyPacket(buf.readUtf(MAX_CHARS));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(MarketKeyPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            MarketKeys.put(player.getUUID().toString().replace("-", ""), packet.secret());
        });
    }
}
