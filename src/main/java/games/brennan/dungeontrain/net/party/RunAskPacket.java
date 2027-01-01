package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.nap.party.GuestRunClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/**
 * Server to client, while logging in to a LAN world: which run this is, so a guest's game can hand over the
 * one it saved here, or stay out because it has another waiting in {@code slot}.
 */
public record RunAskPacket(UUID runId, String slot) implements CustomPacketPayload {

    public static final Type<RunAskPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_run_ask"));

    public static final StreamCodec<FriendlyByteBuf, RunAskPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeUUID(p.runId);
            buf.writeUtf(p.slot, RunPartPacket.MAX_SLOT);
        },
        buf -> new RunAskPacket(buf.readUUID(), buf.readUtf(RunPartPacket.MAX_SLOT)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound: only runs on the physical client. */
    public static void handle(RunAskPacket packet, IPayloadContext ctx) {
        GuestRunClient.onAsk(packet, ctx);
    }
}
