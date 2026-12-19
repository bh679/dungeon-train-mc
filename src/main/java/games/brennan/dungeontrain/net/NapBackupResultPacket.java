package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.nap.NapPromptClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: how the backup taken for the open nap prompt went ({@code nap/NapService}).
 * {@code stored} means the relay has it, so Main Menu needs no confirmation.
 */
public record NapBackupResultPacket(boolean stored) implements CustomPacketPayload {

    public static final Type<NapBackupResultPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "nap_backup_result"));

    public static final StreamCodec<FriendlyByteBuf, NapBackupResultPacket> STREAM_CODEC =
        StreamCodec.of(
            (buf, pkt) -> buf.writeBoolean(pkt.stored()),
            buf -> new NapBackupResultPacket(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound — only runs on the physical client. */
    public static void handle(NapBackupResultPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> NapPromptClient.onBackupResult(packet.stored()));
    }
}
