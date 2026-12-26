package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.review.ReviewClientState;
import games.brennan.dungeontrain.editor.review.ReviewAnchor;
import games.brennan.dungeontrain.editor.review.ReviewPhase;
import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.editor.review.ReviewVote;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * Server → client: everything Review Builds has to show, whole, after every change. The panels and the menu
 * draw this and keep nothing of their own, so they cannot disagree with the server or with each other.
 *
 * @param currentId the build being reviewed, or on its way while {@link ReviewPhase#LOADING}; 0 for none yet
 * @param rows      every build awaiting approval in the order Next will take them, the current one included
 * @param superLeft Super Stars this player may still give today
 * @param kid       Kid mode: they may vote but not comment, and no comment text is in {@code rows}
 * @param anchors   where the panels hang right now
 * @param statusKey a lang key with no arguments saying what just happened, or empty
 */
public record ReviewStatePacket(ReviewPhase phase, int currentId, List<ReviewRow> rows, int superLeft, boolean kid,
                                List<ReviewAnchor> anchors, String statusKey) implements CustomPacketPayload {

    /** The relay lists at most this many. */
    public static final int MAX_ROWS = 512;
    /** An entrance, an exit and the See Build plot, with room to spare. */
    private static final int MAX_ANCHORS = 8;
    private static final int MAX_STRING = 64;
    private static final int MAX_KEY = 128;

    public ReviewStatePacket {
        rows = rows.stream().limit(MAX_ROWS).toList();
        anchors = anchors.stream().limit(MAX_ANCHORS).toList();
        statusKey = statusKey == null ? "" : statusKey;
    }

    /** The review is over, or never began. {@code statusKey} says why when there is a reason. */
    public static ReviewStatePacket ended(ReviewPhase phase, String statusKey) {
        return new ReviewStatePacket(phase, 0, List.of(), 0, false, List.of(), statusKey);
    }

    public static final Type<ReviewStatePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "review_state"));

    public static final StreamCodec<FriendlyByteBuf, ReviewStatePacket> STREAM_CODEC =
        StreamCodec.of(
            (buf, packet) -> {
                buf.writeEnum(packet.phase);
                buf.writeVarInt(packet.currentId);
                buf.writeCollection(packet.rows, ReviewStatePacket::writeRow);
                buf.writeVarInt(packet.superLeft);
                buf.writeBoolean(packet.kid);
                buf.writeCollection(packet.anchors, ReviewStatePacket::writeAnchor);
                buf.writeUtf(packet.statusKey, MAX_KEY);
            },
            buf -> new ReviewStatePacket(buf.readEnum(ReviewPhase.class), buf.readVarInt(),
                buf.readList(ReviewStatePacket::readRow), buf.readVarInt(), buf.readBoolean(),
                buf.readList(ReviewStatePacket::readAnchor), buf.readUtf(MAX_KEY)));

    private static void writeRow(FriendlyByteBuf buf, ReviewRow r) {
        buf.writeVarInt(r.id());
        buf.writeUtf(cut(r.kind(), MAX_STRING), MAX_STRING);
        buf.writeUtf(cut(r.subKind(), MAX_STRING), MAX_STRING);
        buf.writeUtf(cut(r.buildName(), MAX_STRING), MAX_STRING);
        buf.writeUtf(cut(r.ownerName(), MAX_STRING), MAX_STRING);
        buf.writeUtf(cut(r.stage(), MAX_STRING), MAX_STRING);
        buf.writeVarInt(r.l());
        buf.writeVarInt(r.h());
        buf.writeVarInt(r.w());
        buf.writeVarLong(r.updatedTs());
        buf.writeVarInt(r.up());
        buf.writeVarInt(r.down());
        buf.writeVarInt(r.stars());
        buf.writeEnum(r.myVote());
        buf.writeBoolean(r.myVoteStale());
        buf.writeUtf(cut(r.myComment(), ReviewCommentPacket.TEXT_MAX), ReviewCommentPacket.TEXT_MAX);
        buf.writeUtf(cut(r.myCommentState(), MAX_STRING), MAX_STRING);
        buf.writeBoolean(r.testable());
    }

    private static ReviewRow readRow(FriendlyByteBuf buf) {
        return new ReviewRow(buf.readVarInt(), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING),
            buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING),
            buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarLong(),
            buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
            buf.readEnum(ReviewVote.class), buf.readBoolean(),
            buf.readUtf(ReviewCommentPacket.TEXT_MAX), buf.readUtf(MAX_STRING), buf.readBoolean());
    }

    private static void writeAnchor(FriendlyByteBuf buf, ReviewAnchor a) {
        buf.writeEnum(a.spot());
        buf.writeBlockPos(a.pos());
        buf.writeEnum(a.facing());
    }

    private static ReviewAnchor readAnchor(FriendlyByteBuf buf) {
        return new ReviewAnchor(buf.readEnum(ReviewAnchor.Spot.class), buf.readBlockPos(), buf.readEnum(Direction.class));
    }

    /** Relay text, bounded here so an over-long name costs its tail rather than the connection. */
    private static String cut(String text, int max) {
        return text.length() > max ? text.substring(0, max) : text;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ReviewStatePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> ReviewClientState.accept(packet));
    }
}
