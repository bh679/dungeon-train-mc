package games.brennan.dungeontrain.net;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BugReportItemsPacketTest {

    @Test
    void roundTrips() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        BugReportItemsPacket p = new BugReportItemsPacket(List.of(0, 11, 40, 41, 148));
        BugReportItemsPacket.STREAM_CODEC.encode(buf, p);
        assertEquals(p, BugReportItemsPacket.STREAM_CODEC.decode(buf));
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void neverMoreThanAPlayerCarries() {
        assertEquals(HackReportPacket.MAX_SLOTS, new BugReportItemsPacket(Collections.nCopies(HackReportPacket.MAX_SLOTS + 1, 1)).slots().size());
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(5000);
        assertThrows(DecoderException.class, () -> BugReportItemsPacket.STREAM_CODEC.decode(buf));
    }
}
