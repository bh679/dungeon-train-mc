package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.nap.NapPromptClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: the relay has stored the backup taken when the open nap prompt was offered
 * ({@code nap/NapService}), so its Main Menu needs no confirmation.
 */
public record NapBackedUpPacket() implements CustomPacketPayload {

    public static final Type<NapBackedUpPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "nap_backed_up"));

    public static final StreamCodec<FriendlyByteBuf, NapBackedUpPacket> STREAM_CODEC =
        StreamCodec.unit(new NapBackedUpPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound — only runs on the physical client. */
    public static void handle(NapBackedUpPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(NapPromptClient::onBackedUp);
    }
}
