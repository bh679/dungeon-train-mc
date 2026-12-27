package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.relay.PlayerVouchers;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client to server: this player's server voucher for the relay at {@code baseUrl}
 * ({@link PlayerVouchers}). Sent after joining a server that is not the player's own world, and again
 * every 20 minutes. The server keeps it in memory under the player's own id and never logs it.
 */
public record ServerVoucherPacket(String baseUrl, String voucher) implements CustomPacketPayload {

    private static final int MAX_URL = 200;
    private static final int MAX_VOUCHER = 512;

    public static final Type<ServerVoucherPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "server_voucher"));

    public static final StreamCodec<FriendlyByteBuf, ServerVoucherPacket> STREAM_CODEC =
            StreamCodec.of(ServerVoucherPacket::encode, ServerVoucherPacket::decode);

    private static void encode(FriendlyByteBuf buf, ServerVoucherPacket pkt) {
        buf.writeUtf(pkt.baseUrl(), MAX_URL);
        buf.writeUtf(pkt.voucher(), MAX_VOUCHER);
    }

    private static ServerVoucherPacket decode(FriendlyByteBuf buf) {
        return new ServerVoucherPacket(buf.readUtf(MAX_URL), buf.readUtf(MAX_VOUCHER));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ServerVoucherPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            // Filed under the id the SERVER knows the player by: a voucher for any other account then
            // matches nothing the relay is sent.
            PlayerVouchers.put(player.getUUID(), player.getGameProfile().getName(), packet.baseUrl(),
                    packet.voucher(), System.currentTimeMillis());
        });
    }
}
