package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.nap.party.GuestRunClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server to client: {@code hostName} saved and left without this guest, who is about to die. */
public record LeftBehindPacket(String hostName) implements CustomPacketPayload {

    public static final Type<LeftBehindPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_left_behind"));

    public static final StreamCodec<FriendlyByteBuf, LeftBehindPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> buf.writeUtf(p.hostName, 64),
        buf -> new LeftBehindPacket(buf.readUtf(64)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound: only runs on the physical client. */
    public static void handle(LeftBehindPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> GuestRunClient.onLeftBehind(packet.hostName));
    }
}
