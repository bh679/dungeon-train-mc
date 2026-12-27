package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.hack.HackReportFlow;
import games.brennan.dungeontrain.client.hack.HackReportFlowScreen;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: open the hack report form ({@link HackReportFlowScreen}) on its first question. Sent by
 * {@code /reporthack}; carries nothing.
 */
public record HackReportOpenPacket() implements CustomPacketPayload {

    public static final Type<HackReportOpenPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "hack_report_open"));

    public static final StreamCodec<FriendlyByteBuf, HackReportOpenPacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> { }, buf -> new HackReportOpenPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(HackReportOpenPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> HackReportFlowScreen.open(null, "", "", "command", HackReportFlow.NO_SLOTS));
    }
}
