package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import games.brennan.dungeontrain.client.archivebot.ArchiveBotScreens;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server → client: every row of one leaderboard, for the archive screen on the Archive Bot {@code entityId}. */
public record ArchiveBoardPacket(int entityId, ArchiveState.Board board) implements CustomPacketPayload {

    public static final Type<ArchiveBoardPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "archive_board"));

    public static final StreamCodec<FriendlyByteBuf, ArchiveBoardPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeVarInt(p.entityId);
            p.board.write(buf);
        },
        buf -> new ArchiveBoardPacket(buf.readVarInt(), ArchiveState.Board.read(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ArchiveBoardPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> ArchiveBotScreens.updateBoard(packet.entityId, packet.board));
    }
}
