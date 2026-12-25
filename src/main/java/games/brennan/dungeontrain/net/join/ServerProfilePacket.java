package games.brennan.dungeontrain.net.join;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.ContentMode;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server to client, while the connection is still being set up (before the world): the server's
 * {@link ServerProfile}. The client answers with a {@link JoinAnswerPacket}, or leaves and shows a card.
 */
public record ServerProfilePacket(ServerProfile profile) implements CustomPacketPayload {

    public static final Type<ServerProfilePacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "join_server_profile"));

    public static final StreamCodec<FriendlyByteBuf, ServerProfilePacket> STREAM_CODEC =
            StreamCodec.of(ServerProfilePacket::encode, ServerProfilePacket::decode);

    private static void encode(FriendlyByteBuf buf, ServerProfilePacket pkt) {
        buf.writeUtf(pkt.profile().serverId(), ServerProfile.MAX_ID_LENGTH);
        buf.writeBoolean(pkt.profile().internet());
        buf.writeUtf(pkt.profile().mode().name(), 16);
    }

    private static ServerProfilePacket decode(FriendlyByteBuf buf) {
        String id = buf.readUtf(ServerProfile.MAX_ID_LENGTH);
        boolean internet = buf.readBoolean();
        // An unknown mode name reads as KID: the stricter side, and it then matches no Adult client.
        ContentMode mode = ContentMode.parse(buf.readUtf(16), ContentMode.KID);
        return new ServerProfilePacket(new ServerProfile(id, internet, mode));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ServerProfilePacket packet, IPayloadContext ctx) {
        games.brennan.dungeontrain.client.join.JoinHandshakeClient.onProfile(packet.profile(), ctx);
    }
}
