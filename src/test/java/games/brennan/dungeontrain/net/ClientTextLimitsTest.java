package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.world.CustomContentChoice;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Text a client sends is trimmed by the sender and refused by the reader when it is still too long. */
class ClientTextLimitsTest {

    private static final int LABEL = BugReportLogsPacket.MAX_LABEL;
    private static final int TEXT = BookReadClosedPacket.MAX_TEXT_CHARS;

    private static RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
    }

    private static BugReportLogsPacket roundTrip(BugReportLogsPacket p) {
        RegistryFriendlyByteBuf buf = buffer();
        BugReportLogsPacket.STREAM_CODEC.encode(buf, p);
        BugReportLogsPacket back = BugReportLogsPacket.STREAM_CODEC.decode(buf);
        assertEquals(0, buf.readableBytes());
        return back;
    }

    private static BookReadClosedPacket bookRead(String type, String text) {
        return new BookReadClosedPacket(type, text, text, text, 3, 2, 1, false, 900L, List.of(400, 500, 0), text, 2, 1);
    }

    private static BookReadClosedPacket roundTrip(BookReadClosedPacket p) {
        FriendlyByteBuf buf = buffer();
        BookReadClosedPacket.STREAM_CODEC.encode(buf, p);
        BookReadClosedPacket back = BookReadClosedPacket.STREAM_CODEC.decode(buf);
        assertEquals(0, buf.readableBytes());
        return back;
    }

    @Test
    void bugReportKeepsOrdinaryTextAndTrimsTheRest() {
        byte[] bytes = {1, 2, 3};
        BugReportLogsPacket ok = roundTrip(new BugReportLogsPacket("Lag", "spec",
            List.of(new BugReportLogsPacket.LogBlob("latest.log.gz", bytes))));
        assertEquals("Lag", ok.optionLabel());
        assertEquals("latest.log.gz", ok.files().get(0).filename());
        assertArrayEquals(bytes, ok.files().get(0).bytes());

        BugReportLogsPacket cut = roundTrip(new BugReportLogsPacket("l".repeat(LABEL + 1), "",
            List.of(new BugReportLogsPacket.LogBlob("f".repeat(LABEL + 1), bytes))));
        assertEquals("l".repeat(LABEL), cut.optionLabel());
        assertEquals("f".repeat(LABEL), cut.files().get(0).filename());
    }

    @Test
    void bugReportRefusesOverlongText() {
        RegistryFriendlyByteBuf label = buffer();
        label.writeUtf("l".repeat(LABEL + 1));
        assertThrows(DecoderException.class, () -> BugReportLogsPacket.STREAM_CODEC.decode(label));

        RegistryFriendlyByteBuf file = buffer();
        file.writeUtf("Lag");
        file.writeUtf("");
        file.writeVarInt(1);
        file.writeUtf("f".repeat(LABEL + 1));
        assertThrows(DecoderException.class, () -> BugReportLogsPacket.STREAM_CODEC.decode(file));
    }

    @Test
    void bookReadKeepsOrdinaryTextAndTrimsTheRest() {
        BookReadClosedPacket ok = bookRead("narrative", "The Long Night");
        assertEquals(ok, roundTrip(ok));
        assertEquals(bookRead("t".repeat(BookReadClosedPacket.MAX_TYPE_CHARS), "x".repeat(TEXT)),
            roundTrip(bookRead("t".repeat(BookReadClosedPacket.MAX_TYPE_CHARS + 1), "x".repeat(TEXT + 1))));
    }

    @Test
    void bookReadRefusesOverlongText() {
        FriendlyByteBuf type = buffer();
        type.writeUtf("t".repeat(BookReadClosedPacket.MAX_TYPE_CHARS + 1));
        assertThrows(DecoderException.class, () -> BookReadClosedPacket.STREAM_CODEC.decode(type));

        FriendlyByteBuf id = buffer();
        id.writeUtf("narrative");
        id.writeUtf("x".repeat(TEXT + 1));
        assertThrows(DecoderException.class, () -> BookReadClosedPacket.STREAM_CODEC.decode(id));
    }

    @Test
    void everyCustomContentAnswerFitsAndLongOnesAreRefused() {
        for (CustomContentChoice choice : CustomContentChoice.values()) {
            FriendlyByteBuf buf = buffer();
            CustomContentChoicePacket.STREAM_CODEC.encode(buf, new CustomContentChoicePacket(choice));
            assertEquals(choice, CustomContentChoicePacket.STREAM_CODEC.decode(buf).choice());
        }
        FriendlyByteBuf buf = buffer();
        buf.writeUtf("x".repeat(CustomContentChoicePacket.MAX_ID_CHARS + 1));
        assertThrows(DecoderException.class, () -> CustomContentChoicePacket.STREAM_CODEC.decode(buf));
    }
}
