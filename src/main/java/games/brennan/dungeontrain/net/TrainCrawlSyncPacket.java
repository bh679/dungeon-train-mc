package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.TrainCrawlMirror;
import games.brennan.dungeontrain.ship.sable.TrainCrawlMode;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: this player's Train Crawl choice (on, off or fixed), sent on login and again
 * whenever they change it while connected.
 *
 * <p>The preference is a CLIENT-scope config ({@code ClientDisplayConfig.TRAIN_CRAWL}) but the
 * server picks each player's pose too ({@code SubLevelPoseFit}), so the client has to tell the
 * server, exactly as {@link BookAuthorChatSyncPacket} does for the book-author line.</p>
 */
public record TrainCrawlSyncPacket(TrainCrawlMode mode) implements CustomPacketPayload {

    public static final Type<TrainCrawlSyncPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "train_crawl_sync"));

    public static final StreamCodec<FriendlyByteBuf, TrainCrawlSyncPacket> STREAM_CODEC =
        StreamCodec.of(TrainCrawlSyncPacket::encode, TrainCrawlSyncPacket::decode);

    private static void encode(FriendlyByteBuf buf, TrainCrawlSyncPacket pkt) {
        buf.writeByte(pkt.mode().id());
    }

    private static TrainCrawlSyncPacket decode(FriendlyByteBuf buf) {
        return new TrainCrawlSyncPacket(TrainCrawlMode.byId(buf.readByte()));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(TrainCrawlSyncPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            TrainCrawlMirror.set(player, packet.mode());
        });
    }
}
