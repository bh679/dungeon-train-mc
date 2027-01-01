package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.party.PartyRestartClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/**
 * Server to client: the new train is on. A guest leaves and looks for the world with {@code runId}; the host,
 * told once they are gone, makes it and opens it to LAN on {@code port}.
 */
public record NextTrainPacket(UUID runId, String hostName, int port) implements CustomPacketPayload {

    public static final Type<NextTrainPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_next_train"));

    public static final StreamCodec<FriendlyByteBuf, NextTrainPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeUUID(p.runId);
            buf.writeUtf(p.hostName, 64);
            buf.writeInt(p.port);
        },
        buf -> new NextTrainPacket(buf.readUUID(), buf.readUtf(64), buf.readInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound: only runs on the physical client. */
    public static void handle(NextTrainPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> PartyRestartClient.onNextTrain(packet));
    }
}
