package games.brennan.dungeontrain.net;

import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DeathStatsPacketTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("what this life and past lives earned survive the wire, each in its own place")
    void unlockEarningsRoundTrip() {
        ItemStack none = ItemStack.EMPTY;
        DeathStatsPacket in = new DeathStatsPacket(1, 2, 3, 4, 5, 6, 7, none, none, none, none, none,
            8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27,
            DeathNarrative.EMPTY, "", (byte) 0, null, List.of(), 28, List.of(), List.of(),
            29, 30, 31, 32, 3, 5, 71, 96, null);
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(),
            RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        in.encode(buf);
        DeathStatsPacket out = DeathStatsPacket.decode(buf);
        assertEquals(3, out.lifeUnlockAdvancements());
        assertEquals(5, out.lifeUnlockPoints());
        assertEquals(71, out.pastUnlockAdvancements());
        assertEquals(96, out.pastUnlockPoints());
        assertNull(out.echo());
        assertEquals(0, buf.readableBytes());
    }
}
