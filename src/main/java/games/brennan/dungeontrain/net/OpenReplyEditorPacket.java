package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Server → client: the Book and Quill for a reply is now in {@code hand}; open the editor on it with
 * {@code pages} (its text, the author's name already on line 1) and the reply's {@code title} ready on
 * the sign page. Pages travel in the packet because the slot update may not have reached the client
 * yet (the same reason as {@link OpenLetterEditorPacket}). {@code rootId} keys the reply counter.
 */
public record OpenReplyEditorPacket(int hand, List<String> pages, String title, int rootId)
        implements CustomPacketPayload {

    private static final int MAX_PAGES = 100;

    public static final Type<OpenReplyEditorPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "open_reply_editor"));

    public static final StreamCodec<FriendlyByteBuf, OpenReplyEditorPacket> STREAM_CODEC =
        StreamCodec.of(OpenReplyEditorPacket::encode, OpenReplyEditorPacket::decode);

    private static void encode(FriendlyByteBuf buf, OpenReplyEditorPacket p) {
        buf.writeVarInt(p.hand());
        int n = Math.min(p.pages().size(), MAX_PAGES);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) buf.writeUtf(p.pages().get(i));
        buf.writeUtf(p.title() == null ? "" : p.title(), 128);
        buf.writeVarInt(p.rootId());
    }

    private static OpenReplyEditorPacket decode(FriendlyByteBuf buf) {
        int hand = buf.readVarInt();
        int n = Math.min(Math.max(0, buf.readVarInt()), MAX_PAGES);
        List<String> pages = new ArrayList<>(n);
        for (int i = 0; i < n; i++) pages.add(buf.readUtf());
        return new OpenReplyEditorPacket(hand, pages, buf.readUtf(128), buf.readVarInt());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound: only runs on the physical client. */
    public static void handle(OpenReplyEditorPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> games.brennan.dungeontrain.client.BookReplyEditorClient.open(
            packet.hand(), packet.pages(), packet.title(), packet.rootId()));
    }
}
