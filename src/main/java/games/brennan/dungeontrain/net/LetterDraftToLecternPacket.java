package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.narrative.LetterLecternEvents;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.component.WritableBookContent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Client → server: the player closed the lectern-letter book edit/sign screen WITHOUT signing.
 * Carries the lectern {@link BlockPos} the screen was opened from so the server can leave the
 * unsigned book &amp; quill resting on that lectern as an unsigned draft (see
 * {@link LetterLecternEvents#handleDraftToLectern}).
 *
 * <p>The client only sends this when the close was NOT a sign (the sign path is authoritative
 * server-side via {@code ServerGamePacketListenerImplSignBookMixin} and consumes the book). If the
 * player no longer holds the book &amp; quill (e.g. they actually signed), the server handler is a
 * no-op.</p>
 *
 * <p>It carries the screen's {@code pages} rather than letting vanilla's own edit packet supply
 * them. Vanilla's <b>Done</b> button closes the screen <em>before</em> calling
 * {@code saveChanges(false)}, and {@code handleEditBook} then applies the result asynchronously
 * ({@code filterTextPacket(...).thenAcceptAsync}), so there is no ordering we can rely on: parking
 * the book on the lectern first made that edit land on an empty hand slot and the player's writing
 * was silently discarded. Carrying the text removes the race entirely. The pages are untrusted
 * client input: the sender trims them to vanilla's own book limits, and the reader refuses a packet
 * over those limits before it reserves any memory for it.</p>
 */
public record LetterDraftToLecternPacket(BlockPos pos, List<String> pages) implements CustomPacketPayload {

    public static final Type<LetterDraftToLecternPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "letter_draft_to_lectern"));

    public static final StreamCodec<FriendlyByteBuf, LetterDraftToLecternPacket> STREAM_CODEC =
        StreamCodec.of(LetterDraftToLecternPacket::encode, LetterDraftToLecternPacket::decode);

    public LetterDraftToLecternPacket {
        pages = pages == null ? List.of() : pages.stream()
            .limit(WritableBookContent.MAX_PAGES)
            .map(page -> PacketText.clip(page, WritableBookContent.PAGE_EDIT_LENGTH))
            .toList();
    }

    private static void encode(FriendlyByteBuf buf, LetterDraftToLecternPacket packet) {
        buf.writeBlockPos(packet.pos);
        buf.writeVarInt(packet.pages.size());
        for (String page : packet.pages) buf.writeUtf(page, WritableBookContent.PAGE_EDIT_LENGTH);
    }

    private static LetterDraftToLecternPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int n = buf.readVarInt();
        if (n < 0 || n > WritableBookContent.MAX_PAGES) throw new DecoderException("letter draft has " + n + " pages");
        List<String> pages = new ArrayList<>(n);
        for (int i = 0; i < n; i++) pages.add(buf.readUtf(WritableBookContent.PAGE_EDIT_LENGTH));
        return new LetterDraftToLecternPacket(pos, pages);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LetterDraftToLecternPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            LetterLecternEvents.handleDraftToLectern(player, packet.pos(), packet.pages());
        });
    }
}
