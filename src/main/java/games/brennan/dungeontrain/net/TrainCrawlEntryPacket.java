package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.TrainCrawlMirror;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: this player started crawling under a low train block ({@code TrainCrawlEntry}),
 * or is upright again.
 *
 * <p>The client picks the moment a player drops into a crawl under a low train block; the server
 * picks each player's pose too ({@code SubLevelPoseFit}), and other players see the server's pick,
 * so the client has to tell it. The server only acts on it beside a train.</p>
 */
public record TrainCrawlEntryPacket(boolean active) implements CustomPacketPayload {

    public static final Type<TrainCrawlEntryPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "train_crawl_entry"));

    public static final StreamCodec<FriendlyByteBuf, TrainCrawlEntryPacket> STREAM_CODEC =
        StreamCodec.of(TrainCrawlEntryPacket::encode, TrainCrawlEntryPacket::decode);

    private static void encode(FriendlyByteBuf buf, TrainCrawlEntryPacket pkt) {
        buf.writeBoolean(pkt.active());
    }

    private static TrainCrawlEntryPacket decode(FriendlyByteBuf buf) {
        return new TrainCrawlEntryPacket(buf.readBoolean());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(TrainCrawlEntryPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            TrainCrawlMirror.setEntry(player, packet.active());
        });
    }
}
