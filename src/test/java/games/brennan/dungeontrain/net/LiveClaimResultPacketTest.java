package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.player.LiveStage;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Wire round-trip for the claim result, including the stage durations the Live effect follows. */
final class LiveClaimResultPacketTest {

    @Test
    @DisplayName("round-trips every result with its cut-off name and both stage durations")
    void roundTrip() {
        for (LiveClaimResultPacket.Result r : LiveClaimResultPacket.Result.values()) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            LiveClaimResultPacket p = new LiveClaimResultPacket(r, "Dev2", new LiveStage.Times(300_000, 900_000));
            LiveClaimResultPacket.STREAM_CODEC.encode(buf, p);
            assertEquals(p, LiveClaimResultPacket.STREAM_CODEC.decode(buf));
        }
    }

    @Test
    @DisplayName("a never-taken-over stream (second channel) survives the wire")
    void neverRoundTrip() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        LiveClaimResultPacket p = new LiveClaimResultPacket(LiveClaimResultPacket.Result.LIVE, "", LiveStage.Times.NEVER);
        LiveClaimResultPacket.STREAM_CODEC.encode(buf, p);
        assertEquals(LiveStage.Times.NEVER, LiveClaimResultPacket.STREAM_CODEC.decode(buf).stages());
    }
}
