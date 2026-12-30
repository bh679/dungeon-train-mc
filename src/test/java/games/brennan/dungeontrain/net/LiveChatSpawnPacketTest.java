package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.chat.ChatSpawn;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class LiveChatSpawnPacketTest {

    @Test
    @DisplayName("every plant round-trips, with a name or without")
    void roundTrip() {
        for (ChatSpawn spawn : ChatSpawn.values()) {
            LiveChatSpawnPacket packet = new LiveChatSpawnPacket("twitch:maya", spawn.ordinal() % 2 == 0 ? "Maya" : "", spawn);
            ByteBuf buf = Unpooled.buffer();
            LiveChatSpawnPacket.STREAM_CODEC.encode(buf, packet);
            assertEquals(packet, LiveChatSpawnPacket.STREAM_CODEC.decode(buf));
        }
    }

    @Test
    @DisplayName("text is cut to fit without splitting an emoji")
    void clip() {
        assertEquals("Maya", LiveChatSpawnPacket.clip("Maya"));
        assertEquals(63, LiveChatSpawnPacket.clip("a".repeat(63) + "\uD83D\uDE00").length());
        assertEquals(64, LiveChatSpawnPacket.clip("a".repeat(90)).length());
    }
}
