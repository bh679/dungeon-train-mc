package games.brennan.dungeontrain.net.join;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.ContentMode;
import games.brennan.dungeontrain.event.ServerProfiles;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Client to server, answering a {@link ServerProfilePacket}: the mode this client plays in, and whether
 * it accepts the server's internet use. The server checks it again itself ({@link JoinDecision#serverAccepts}),
 * so a client that skips its own card is still turned away.
 */
public record JoinAnswerPacket(String mode, boolean accepted) implements CustomPacketPayload {

    public static final Type<JoinAnswerPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "join_answer"));

    public static final StreamCodec<FriendlyByteBuf, JoinAnswerPacket> STREAM_CODEC =
            StreamCodec.of(JoinAnswerPacket::encode, JoinAnswerPacket::decode);

    private static void encode(FriendlyByteBuf buf, JoinAnswerPacket pkt) {
        buf.writeUtf(pkt.mode(), 16);
        buf.writeBoolean(pkt.accepted());
    }

    private static JoinAnswerPacket decode(FriendlyByteBuf buf) {
        return new JoinAnswerPacket(buf.readUtf(16), buf.readBoolean());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(JoinAnswerPacket packet, IPayloadContext ctx) {
        ServerProfile profile = ServerProfiles.of(ServerLifecycleHooks.getCurrentServer());
        ContentMode mode = ContentMode.parse(packet.mode(), null);
        if (!JoinDecision.serverAccepts(profile, mode, packet.accepted())) {
            ctx.disconnect(Component.translatable(profile.mode() != mode
                    ? (profile.mode().isKid() ? "disconnect.dungeontrain.join.kid_server"
                                              : "disconnect.dungeontrain.join.adult_server")
                    : "disconnect.dungeontrain.join.internet"));
            return;
        }
        ctx.finishCurrentTask(JoinConfigurationTask.TYPE);
    }
}
