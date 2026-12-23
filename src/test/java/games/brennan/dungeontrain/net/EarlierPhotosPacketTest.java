package games.brennan.dungeontrain.net;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EarlierPhotosPacketTest {

    @Test
    @DisplayName("reads back what was written")
    void roundTrip() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        var packet = new EarlierPhotosPacket(Set.of(ResourceLocation.parse("dungeontrain:enchiridion/say_cheese"),
            ResourceLocation.parse("dungeontrain:enchiridion/most_wanted")));
        packet.encode(buf);
        assertEquals(packet, EarlierPhotosPacket.decode(buf));
        assertEquals(0, buf.readableBytes());
    }

    @Test
    @DisplayName("refuses a list longer than the limit")
    void tooMany() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(EarlierPhotosPacket.MAX_IDS + 1);
        assertThrows(IllegalArgumentException.class, () -> EarlierPhotosPacket.decode(buf));
    }
}
