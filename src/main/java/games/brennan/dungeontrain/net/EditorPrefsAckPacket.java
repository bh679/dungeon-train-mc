package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.EditorPrefsSyncClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: the player's {@link EditorPrefsPacket} has been applied. Sent after every packet
 * the applying caused, so by the time the client handles this its mirrors hold the settled values
 * and it can start recording the player's changes without mistaking the world's old values for one.
 */
public record EditorPrefsAckPacket() implements CustomPacketPayload {

    public static final Type<EditorPrefsAckPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "editor_prefs_ack"));

    public static final StreamCodec<FriendlyByteBuf, EditorPrefsAckPacket> STREAM_CODEC =
        StreamCodec.of((buf, packet) -> { }, buf -> new EditorPrefsAckPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(EditorPrefsAckPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(EditorPrefsSyncClient::onAck);
    }
}
