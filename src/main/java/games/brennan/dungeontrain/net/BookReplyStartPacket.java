package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.narrative.reply.ReplyStart;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: the player pressed Reply on the last page of the community book with pool id
 * {@code sharedId}. Sent just BEFORE the client closes the book, so the server can still check the
 * held book is that one ({@link ReplyStart#begin}). {@code priorReplies} is how many replies this
 * player's machine remembers sending to that chain, for the title's number when the relay can't say.
 */
public record BookReplyStartPacket(int sharedId, int priorReplies) implements CustomPacketPayload {

    public static final Type<BookReplyStartPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "book_reply_start"));

    public static final StreamCodec<FriendlyByteBuf, BookReplyStartPacket> STREAM_CODEC =
        StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.sharedId());
                buf.writeVarInt(Math.max(0, p.priorReplies()));
            },
            buf -> new BookReplyStartPacket(buf.readVarInt(), buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BookReplyStartPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            ReplyStart.begin(player, packet.sharedId(), packet.priorReplies());
        });
    }
}
