package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.player.MinionKill;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The lost-this-life packet, with and without the mob whose kill caused it. */
final class LifeDisqualifiedPacketTest {

    private static final List<ResourceLocation> IDS = List.of(ResourceLocation.parse("dungeontrain:dungeon_train/pacifist_100"));

    @Test
    @DisplayName("LifeDisqualifiedPacket round-trips with and without a minion kill")
    void roundTrips() {
        MinionKill kill = new MinionKill(true, Component.literal("Memka"), Component.translatable("entity.minecraft.husk"));
        for (Optional<MinionKill> reason : List.of(Optional.of(kill), Optional.<MinionKill>empty())) {
            LifeDisqualifiedPacket sent = new LifeDisqualifiedPacket(IDS, IDS, List.of(), reason);
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
            LifeDisqualifiedPacket.STREAM_CODEC.encode(buf, sent);
            assertEquals(sent, LifeDisqualifiedPacket.STREAM_CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
        }
    }
}
