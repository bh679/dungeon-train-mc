package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import games.brennan.dungeontrain.archivebot.archive.ArchiveBotBookEvents;
import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client → server: the player opened the leaderboard {@code boardId} on the Archive Bot {@code entityId}. */
public record ArchiveBoardRequestPacket(int entityId, String boardId) implements CustomPacketPayload {

    public static final Type<ArchiveBoardRequestPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "archive_board_request"));

    public static final StreamCodec<FriendlyByteBuf, ArchiveBoardRequestPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeVarInt(p.entityId);
            buf.writeUtf(p.boardId, ArchiveState.MAX_STRING);
        },
        buf -> new ArchiveBoardRequestPacket(buf.readVarInt(), buf.readUtf(ArchiveState.MAX_STRING)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ArchiveBoardRequestPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (player.level().getEntity(packet.entityId) instanceof ArchiveBotEntity bot && bot.isReader(player)) {
                ArchiveBotBookEvents.sendBoard(player, bot, packet.boardId);
            }
        });
    }
}
