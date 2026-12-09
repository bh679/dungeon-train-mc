package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.hack.HackReportPrompt;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: the item in inventory slot {@code slot} looks hacked; print the "[Report]" chat prompt
 * ({@link HackReportPrompt}). Sent by {@code hack.HackReports#offer}. The client reads the stack from its own
 * synced inventory, so nothing about the item travels here.
 */
public record HackPromptPacket(int slot) implements CustomPacketPayload {

    public static final Type<HackPromptPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "hack_prompt"));

    public static final StreamCodec<FriendlyByteBuf, HackPromptPacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> buf.writeVarInt(p.slot), buf -> new HackPromptPacket(buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(HackPromptPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> HackReportPrompt.show(packet.slot));
    }
}
