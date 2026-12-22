package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.train.AfkRewind;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: {@code AfkAutoPause} is about to open the pause menu after {@code idleMs} of no
 * input. The server rolls the train back over the ground it covered meanwhile ({@link AfkRewind}) and
 * answers with {@link AfkRewindAckPacket}; the client pauses on that answer, or after a short wait
 * without one. The idle time only ever shortens the server's own measure, never lengthens it.
 */
public record AfkRewindPacket(long idleMs) implements CustomPacketPayload {

    public static final Type<AfkRewindPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "afk_rewind"));

    public static final StreamCodec<FriendlyByteBuf, AfkRewindPacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> buf.writeVarLong(Math.max(0L, p.idleMs)),
            buf -> new AfkRewindPacket(Math.max(0L, buf.readVarLong())));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(AfkRewindPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) AfkRewind.request(player, packet.idleMs);
        });
    }
}
