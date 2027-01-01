package games.brennan.dungeontrain.player.restart;

import games.brennan.dungeontrain.nap.party.PartyRow.Answer;
import games.brennan.dungeontrain.net.party.NextTrainPacket;
import games.brennan.dungeontrain.net.party.RestartActionPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RestartPacketTest {

    private static FriendlyByteBuf buf() {
        return new FriendlyByteBuf(Unpooled.buffer());
    }

    @Test
    void rowRoundTrips() {
        RestartRow row = new RestartRow(new UUID(3, 4), "Kit", false, RestartRow.State.IN_ROOM, Answer.ASKED, 102);
        FriendlyByteBuf buf = buf();
        RestartRow.STREAM_CODEC.encode(buf, row);
        assertEquals(row, RestartRow.STREAM_CODEC.decode(buf));
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void nextTrainRoundTripsWithAndWithoutAPort() {
        for (int port : new int[] {-1, 0, 25565}) {
            NextTrainPacket packet = new NextTrainPacket(new UUID(1, 2), "Sam", port);
            FriendlyByteBuf buf = buf();
            NextTrainPacket.STREAM_CODEC.encode(buf, packet);
            assertEquals(packet, NextTrainPacket.STREAM_CODEC.decode(buf));
        }
    }

    @Test
    void everyActionRoundTrips() {
        for (RestartActionPacket.Action action : RestartActionPacket.Action.values()) {
            FriendlyByteBuf buf = buf();
            RestartActionPacket.STREAM_CODEC.encode(buf, new RestartActionPacket(action));
            assertEquals(action, RestartActionPacket.STREAM_CODEC.decode(buf).action());
        }
    }
}
