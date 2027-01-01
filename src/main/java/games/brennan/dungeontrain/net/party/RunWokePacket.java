package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.nap.party.GuestRunClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/** Server to client: run {@code napId} is alive in this world again, so the guest's own copy is used up. */
public record RunWokePacket(UUID napId) implements CustomPacketPayload {

    public static final Type<RunWokePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_run_woke"));

    public static final StreamCodec<FriendlyByteBuf, RunWokePacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> buf.writeUUID(p.napId),
        buf -> new RunWokePacket(buf.readUUID()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound: only runs on the physical client. */
    public static void handle(RunWokePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> GuestRunClient.onWoke(packet.napId));
    }
}
