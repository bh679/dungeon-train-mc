package games.brennan.dungeontrain.net;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.component.WritableBookContent;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** A draft fits a real book and nothing bigger: the page count and page length come from the client. */
class LetterDraftToLecternPacketTest {

    private static final BlockPos POS = new BlockPos(-20_000_000, 70, 1234);
    private static final int MAX_PAGES = WritableBookContent.MAX_PAGES;
    private static final int PAGE = WritableBookContent.PAGE_EDIT_LENGTH;

    private static LetterDraftToLecternPacket roundTrip(LetterDraftToLecternPacket p) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        LetterDraftToLecternPacket.STREAM_CODEC.encode(buf, p);
        LetterDraftToLecternPacket back = LetterDraftToLecternPacket.STREAM_CODEC.decode(buf);
        assertEquals(0, buf.readableBytes());
        return back;
    }

    private static FriendlyByteBuf header(int pageCount) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeBlockPos(POS);
        buf.writeVarInt(pageCount);
        return buf;
    }

    private static void assertRefused(FriendlyByteBuf buf) {
        assertThrows(DecoderException.class, () -> LetterDraftToLecternPacket.STREAM_CODEC.decode(buf));
    }

    @Test
    void ordinaryDraftRoundTrips() {
        LetterDraftToLecternPacket p = new LetterDraftToLecternPacket(POS, List.of("Dear train,", "", "死亡笔记 🚂"));
        assertEquals(p, roundTrip(p));
        LetterDraftToLecternPacket empty = new LetterDraftToLecternPacket(POS, List.of());
        assertEquals(empty, roundTrip(empty));
    }

    @Test
    void fullBookRoundTrips() {
        LetterDraftToLecternPacket p = new LetterDraftToLecternPacket(POS, Collections.nCopies(MAX_PAGES, "字".repeat(PAGE)));
        assertEquals(p, roundTrip(p));
    }

    @Test
    void senderTrimsAnOversizedDraft() {
        LetterDraftToLecternPacket p = roundTrip(
            new LetterDraftToLecternPacket(POS, Collections.nCopies(MAX_PAGES + 5, "x".repeat(PAGE + 5))));
        assertEquals(Collections.nCopies(MAX_PAGES, "x".repeat(PAGE)), p.pages());
    }

    @Test
    void impossiblePageCountsAreRefused() {
        assertRefused(header(MAX_PAGES + 1));
        assertRefused(header(Integer.MAX_VALUE));
        assertRefused(header(-1));
    }

    @Test
    void overlongPageIsRefused() {
        FriendlyByteBuf buf = header(1);
        buf.writeUtf("x".repeat(PAGE + 1));
        assertRefused(buf);
    }
}
