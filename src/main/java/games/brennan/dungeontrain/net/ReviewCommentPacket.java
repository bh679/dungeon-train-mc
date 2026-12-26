package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.builder.relay.ReviewTally;
import games.brennan.dungeontrain.editor.review.ReviewAnswers;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: what a reviewer has to say about a build. Empty text takes their comment back.
 *
 * <p>Refused unless the player is reviewing and the build is in their list ({@link ReviewAnswers#comment}).
 * The answer is the next {@link ReviewStatePacket}. The text is tidied on construction, so on both sides it
 * is one line, free of formatting codes, and never over {@link #TEXT_MAX}.</p>
 */
public record ReviewCommentPacket(int relayId, String text) implements CustomPacketPayload {

    /** Longest comment, in characters: the relay's own limit. */
    public static final int TEXT_MAX = ReviewTally.COMMENT_MAX;

    public ReviewCommentPacket {
        text = tidy(text);
    }

    public static final Type<ReviewCommentPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "review_comment"));

    public static final StreamCodec<FriendlyByteBuf, ReviewCommentPacket> STREAM_CODEC =
        StreamCodec.of(
            (buf, packet) -> {
                buf.writeVarInt(packet.relayId);
                buf.writeUtf(packet.text, TEXT_MAX);
            },
            buf -> new ReviewCommentPacket(buf.readVarInt(), buf.readUtf(TEXT_MAX)));

    private static String tidy(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder(raw.length());
        for (char c : raw.toCharArray()) {
            if (Character.isWhitespace(c)) {
                out.append(' ');
            } else if (c != '\u00a7' && !Character.isISOControl(c)) {
                out.append(c);
            }
        }
        String text = out.toString().trim();
        return text.length() > TEXT_MAX ? text.substring(0, TEXT_MAX).trim() : text;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ReviewCommentPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player && packet.relayId > 0) {
                ReviewAnswers.comment(player, packet.relayId, packet.text);
            }
        });
    }
}
