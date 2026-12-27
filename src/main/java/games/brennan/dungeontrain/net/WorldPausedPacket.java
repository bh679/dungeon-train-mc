package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.WorldPauseClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server to client: the world is held because its host is away, or no longer is
 * ({@code event/HostAwayPause}).
 *
 * @param paused   true while the world is held
 * @param host     true for the away host's own client
 * @param hostName the away host's name, for the guests' screen
 */
public record WorldPausedPacket(boolean paused, boolean host, String hostName) implements CustomPacketPayload {

    private static final int MAX_NAME = 64;

    public static final Type<WorldPausedPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "world_paused"));

    public static final StreamCodec<FriendlyByteBuf, WorldPausedPacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> {
            buf.writeBoolean(p.paused);
            buf.writeBoolean(p.host);
            buf.writeUtf(p.hostName, MAX_NAME);
        }, buf -> new WorldPausedPacket(buf.readBoolean(), buf.readBoolean(), buf.readUtf(MAX_NAME)));

    public static WorldPausedPacket paused(boolean host, String hostName) {
        return new WorldPausedPacket(true, host, hostName);
    }

    public static WorldPausedPacket over() {
        return new WorldPausedPacket(false, false, "");
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(WorldPausedPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> WorldPauseClient.apply(packet.paused, packet.host, packet.hostName));
    }
}
