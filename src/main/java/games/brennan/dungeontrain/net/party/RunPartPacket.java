package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.nap.party.GuestRunClient;
import games.brennan.dungeontrain.nap.party.RunParts;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server to client: one part of the run the host just saved for this guest ({@code nap/party/GuestHandOver}).
 * {@code alone}: they saved by themselves and the host plays on. */
public record RunPartPacket(boolean first, boolean last, boolean alone, String slot, byte[] bytes) implements CustomPacketPayload {

    static final int MAX_SLOT = 48;

    public static final Type<RunPartPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_run_part"));

    public static final StreamCodec<FriendlyByteBuf, RunPartPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeBoolean(p.first);
            buf.writeBoolean(p.last);
            buf.writeBoolean(p.alone);
            buf.writeUtf(p.slot, MAX_SLOT);
            buf.writeByteArray(p.bytes);
        },
        buf -> new RunPartPacket(buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readUtf(MAX_SLOT),
            buf.readByteArray(RunParts.PART_BYTES)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound: only runs on the physical client. */
    public static void handle(RunPartPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> GuestRunClient.onPart(packet));
    }
}
