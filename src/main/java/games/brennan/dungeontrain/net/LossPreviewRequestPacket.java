package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.player.SharedDeathToll;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S: a player on someone else's server is about to start their next life and asks what it would take
 * from them. Answered with {@link LossPreviewPacket}. The host of a world reads it in-process instead.
 */
public record LossPreviewRequestPacket() implements CustomPacketPayload {

    public static final Type<LossPreviewRequestPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "loss_preview_request"));

    public static final StreamCodec<FriendlyByteBuf, LossPreviewRequestPacket> STREAM_CODEC =
        StreamCodec.unit(new LossPreviewRequestPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LossPreviewRequestPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            SharedDeathToll.Preview preview;
            try {
                preview = SharedDeathToll.preview(player);
            } catch (RuntimeException e) {
                // Never in the way of boarding: with no answer worth showing, the client goes straight on.
                preview = SharedDeathToll.Preview.NOTHING;
            }
            DungeonTrainNet.sendTo(player,
                new LossPreviewPacket(preview.rule(), preview.carried(), preview.enderChest(), preview.safe()));
        });
    }
}
