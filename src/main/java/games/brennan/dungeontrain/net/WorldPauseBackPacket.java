package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.HostAwayPause;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client to server: the away host pressed a key or clicked on their pause screen, so the world
 * they held up can run again ({@code event/HostAwayPause}). Carries nothing; the server only
 * listens to it from the player the pause is for.
 */
public record WorldPauseBackPacket() implements CustomPacketPayload {

    public static final Type<WorldPauseBackPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "world_pause_back"));

    public static final StreamCodec<FriendlyByteBuf, WorldPauseBackPacket> STREAM_CODEC =
        StreamCodec.unit(new WorldPauseBackPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(WorldPauseBackPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) HostAwayPause.onHostBack(player);
        });
    }
}
