package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.player.LoseAllOnDeath;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S: the visitor can see their tribute room around them, so their older Ender Chest items have had their
 * chance ({@link LoseAllOnDeath#noteVisit}). The host of a world notes it in-process instead.
 */
public record TributeRoomSeenPacket() implements CustomPacketPayload {

    public static final Type<TributeRoomSeenPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "tribute_room_seen"));

    public static final StreamCodec<FriendlyByteBuf, TributeRoomSeenPacket> STREAM_CODEC =
        StreamCodec.unit(new TributeRoomSeenPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(TributeRoomSeenPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player) || player.getServer() == null) return;
            if (!TributeRoomVisitSessions.isVisiting(player.getUUID())) return;
            LoseAllOnDeath.noteVisit(player.getServer(), player.getUUID());
        });
    }
}
