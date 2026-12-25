package games.brennan.dungeontrain.net;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HackReportPacketTest {

    @Test
    @DisplayName("Several slots survive the round trip, in order")
    void roundTrip() {
        HackReportPacket p = new HackReportPacket("item", "box of junk", "echo", "today", "command", List.of(3, 12, 40, 41, 148));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        HackReportPacket.STREAM_CODEC.encode(buf, p);
        HackReportPacket back = HackReportPacket.STREAM_CODEC.decode(buf);
        assertEquals(p, back);
        assertEquals(3, back.slot());
        assertEquals("echo", back.found());
        assertEquals("today", back.when());
    }

    @Test
    @DisplayName("The one-slot form is a list of one; no slots reads as NONE")
    void oneSlot() {
        assertEquals(List.of(HackReportPacket.HELD), new HackReportPacket("other", "", "", "", "bug", HackReportPacket.HELD).slots());
        assertEquals(HackReportPacket.NONE, new HackReportPacket("other", "", "", "", "bug", List.of()).slot());
    }

    @Test
    @DisplayName("A packet naming more slots than a player carries is refused")
    void tooManySlots() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeUtf("item");
        buf.writeUtf("");
        buf.writeUtf("");
        buf.writeUtf("");
        buf.writeUtf("command");
        buf.writeVarInt(HackReportPacket.MAX_SLOTS + 1);
        for (int i = 0; i <= HackReportPacket.MAX_SLOTS; i++) buf.writeVarInt(i);
        assertThrows(DecoderException.class, () -> HackReportPacket.STREAM_CODEC.decode(buf));
    }

    @Test
    @DisplayName("Encoding a too-long list sends only the first MAX_SLOTS")
    void encodeClamps() {
        List<Integer> many = new ArrayList<>();
        for (int i = 0; i < HackReportPacket.MAX_SLOTS + 20; i++) many.add(i);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        HackReportPacket.STREAM_CODEC.encode(buf, new HackReportPacket("item", "", "", "", "command", many));
        assertEquals(HackReportPacket.MAX_SLOTS, HackReportPacket.STREAM_CODEC.decode(buf).slots().size());
    }

    @Test
    @DisplayName("Unknown answers are dropped; When only follows a drifting carriage or an echo")
    void foundAndWhenAreChecked() {
        HackReportPacket bad = new HackReportPacket("item", "x", "spawned", "yesterday", "command", HackReportPacket.HELD);
        assertEquals("", bad.found());
        assertEquals("", bad.when());
        HackReportPacket dupe = new HackReportPacket("item", "x", "dupe", "today", "command", HackReportPacket.HELD);
        assertEquals("dupe", dupe.found());
        assertEquals("", dupe.when());
    }

    @Test
    @DisplayName("a 5000-character survey note is clipped, never throws on send")
    void longNoteIsClippedNotThrown() {
        String note = "x".repeat(5000);
        HackReportPacket p = new HackReportPacket("other", note, "", "", "bug", HackReportPacket.HELD);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        assertDoesNotThrow(() -> HackReportPacket.STREAM_CODEC.encode(buf, p));
        assertEquals(games.brennan.dungeontrain.hack.HackReports.MAX_COMMENT,
            HackReportPacket.STREAM_CODEC.decode(buf).comment().length());
    }
}
