package games.brennan.dungeontrain.net.handshake;

import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The two handshake packets are the only ones two different builds must both read, so their bytes
 * are pinned here. <strong>If one of these hex strings has to change, every older build stops being
 * able to tell its player which version to install.</strong> Put new data in the spare block.
 */
final class HelloPacketTest {

    private static Map<String, String> prints() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("net/CometPacket", "0a1b2c3d");
        return m;
    }

    private static String hex(FriendlyByteBuf buf) {
        return ByteBufUtil.hexDump(buf);
    }

    @Test
    void helloBytesAreFrozen() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        HelloPacket.STREAM_CODEC.encode(buf, new HelloPacket("0.2792.0", "b33599c91de3", prints(), new byte[] {7}));
        assertEquals(
            "01" + "08" + "302e323739322e30" + "0c" + "623333353939633931646533"
                + "01" + "0f" + "6e65742f436f6d65745061636b6574" + "08" + "3061316232633364"
                + "01" + "07",
            hex(buf));
    }

    @Test
    void replyBytesAreFrozen() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        HelloReplyPacket.STREAM_CODEC.encode(buf,
            new HelloReplyPacket("0.2780.0", "aaaaaaaaaaaa", List.of("net/CometPacket"), new byte[0]));
        assertEquals(
            "01" + "08" + "302e323738302e30" + "0c" + "616161616161616161616161"
                + "01" + "0f" + "6e65742f436f6d65745061636b6574"
                + "00",
            hex(buf));
    }

    @Test
    void helloRoundTrips() {
        HelloPacket sent = new HelloPacket("0.2792.0", "b33599c91de3", prints(), new byte[] {1, 2, 3});
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        HelloPacket.STREAM_CODEC.encode(buf, sent);
        HelloPacket back = HelloPacket.STREAM_CODEC.decode(buf);
        assertEquals(0, buf.readableBytes());
        assertEquals(sent.modVersion(), back.modVersion());
        assertEquals(sent.protocol(), back.protocol());
        assertEquals(sent.fingerprints(), back.fingerprints());
        assertArrayEquals(sent.spare(), back.spare());
    }

    @Test
    void replyRoundTrips() {
        HelloReplyPacket sent = new HelloReplyPacket("0.2780.0", "aaaaaaaaaaaa", List.of("net/A", "net/B"), new byte[] {9});
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        HelloReplyPacket.STREAM_CODEC.encode(buf, sent);
        HelloReplyPacket back = HelloReplyPacket.STREAM_CODEC.decode(buf);
        assertEquals(0, buf.readableBytes());
        assertEquals(sent.modVersion(), back.modVersion());
        assertEquals(sent.protocol(), back.protocol());
        assertEquals(sent.differing(), back.differing());
        assertArrayEquals(sent.spare(), back.spare());
    }

    /** A later build may write a higher format number and fill the spare block; today's reader still copes. */
    @Test
    void aLaterFormatWithSpareDataStillReads() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(9);
        buf.writeUtf("0.3000.0");
        buf.writeUtf("cccccccccccc");
        buf.writeVarInt(0);
        buf.writeByteArray(new byte[200]);
        HelloPacket back = HelloPacket.STREAM_CODEC.decode(buf);
        assertEquals("0.3000.0", back.modVersion());
        assertEquals(200, back.spare().length);
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void aReplyWithTooManyNamesIsRefused() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(1);
        buf.writeUtf("0.2780.0");
        buf.writeUtf("aaaaaaaaaaaa");
        buf.writeVarInt(HelloReplyPacket.MAX_DIFFERING + 1);
        assertThrows(DecoderException.class, () -> HelloReplyPacket.STREAM_CODEC.decode(buf));
    }

    @Test
    void aLongDifferingListIsCutOnTheWayOut() {
        List<String> many = java.util.stream.IntStream.range(0, 100).mapToObj(i -> "net/P" + i).toList();
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        HelloReplyPacket.STREAM_CODEC.encode(buf, new HelloReplyPacket("0.1.0", "a", many, new byte[0]));
        assertEquals(HelloReplyPacket.MAX_DIFFERING, HelloReplyPacket.STREAM_CODEC.decode(buf).differing().size());
    }
}
