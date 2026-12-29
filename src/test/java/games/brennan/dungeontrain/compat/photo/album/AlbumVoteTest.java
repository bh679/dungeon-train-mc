package games.brennan.dungeontrain.compat.photo.album;

import games.brennan.dungeontrain.net.AlbumVotePacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The id the relay keys an album's votes by, and the packet that casts one. */
class AlbumVoteTest {

    @Test
    @DisplayName("an album is voted on as <owner without dashes>:<index>, the relay's album id")
    void voteId() {
        UUID owner = UUID.fromString("33333333-4444-5555-6666-777777777777");
        assertEquals("33333333444455556666777777777777:0", FoundAlbums.voteId(owner, 0));
        assertEquals("33333333444455556666777777777777:12", FoundAlbums.voteId(owner, 12));
    }

    @Test
    @DisplayName("both answers survive the wire")
    void roundTrip() {
        for (boolean liked : new boolean[] {true, false}) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            AlbumVotePacket.STREAM_CODEC.encode(buf, new AlbumVotePacket(liked));
            assertEquals(new AlbumVotePacket(liked), AlbumVotePacket.STREAM_CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
        }
    }
}
