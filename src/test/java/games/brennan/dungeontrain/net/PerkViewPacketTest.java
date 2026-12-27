package games.brennan.dungeontrain.net;

import games.brennan.dungeonperks.perks.PerkDisplayMode;
import games.brennan.dungeontrain.event.PerkViewSync;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The Perk view packet's wire round-trip, and what the Options row makes of each view. */
final class PerkViewPacketTest {

    private static PerkViewPacket decode(FriendlyByteBuf buf) {
        PerkViewPacket back = PerkViewPacket.STREAM_CODEC.decode(buf);
        assertEquals(0, buf.readableBytes());
        return back;
    }

    @Test
    void everyViewRoundTrips() {
        for (PerkDisplayMode mode : PerkDisplayMode.values()) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            PerkViewPacket.STREAM_CODEC.encode(buf, new PerkViewPacket(mode));
            assertEquals(mode, decode(buf).mode());
        }
    }

    @Test
    void anUnknownViewReadsAsAuto() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeUtf("4d");
        assertEquals(PerkDisplayMode.AUTO, decode(buf).mode());
    }

    @Test
    void autoShowsAsSky() {
        PerkViewSync.receivedFromServer(PerkDisplayMode.TWO_D);
        assertEquals(PerkDisplayMode.TWO_D, PerkViewSync.clientView());
        PerkViewSync.receivedFromServer(PerkDisplayMode.AUTO);
        assertEquals(PerkDisplayMode.SKY, PerkViewSync.clientView());
    }
}
