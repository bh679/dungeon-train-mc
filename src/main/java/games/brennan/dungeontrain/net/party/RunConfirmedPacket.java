package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.nap.party.GuestRunClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/** Server to client: the host kept no copy of run {@code napId}; the guest's own is the only one. */
public record RunConfirmedPacket(UUID napId) implements CustomPacketPayload {

    public static final Type<RunConfirmedPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_run_confirmed"));

    public static final StreamCodec<FriendlyByteBuf, RunConfirmedPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> buf.writeUUID(p.napId),
        buf -> new RunConfirmedPacket(buf.readUUID()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound: only runs on the physical client. */
    public static void handle(RunConfirmedPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> GuestRunClient.onConfirmed(packet.napId));
    }
}
