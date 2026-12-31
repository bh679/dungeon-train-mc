package games.brennan.dungeontrain.net;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class LiveChatPlantsPacketTest {

    @Test
    @DisplayName("nobody, a few and as many as can wait all round-trip")
    void roundTrip() {
        for (List<String> waiting : List.of(List.<String>of(), List.of("abc", "twitch:maya"),
            Collections.nCopies(LiveChatPlantsPacket.MAX_WAITING, "x".repeat(LiveChatSpawnPacket.MAX_TEXT)))) {
            LiveChatPlantsPacket packet = new LiveChatPlantsPacket(waiting, 6000);
            ByteBuf buf = Unpooled.buffer();
            LiveChatPlantsPacket.STREAM_CODEC.encode(buf, packet);
            assertEquals(packet, LiveChatPlantsPacket.STREAM_CODEC.decode(buf));
        }
    }
}
