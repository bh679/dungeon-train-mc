package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import games.brennan.dungeontrain.archivebot.archive.ArchiveBotBookEvents;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: print book {@code bookKey} from My Reads on the Archive Bot {@code entityId}. The
 * server checks the book is on the player's list, can be built again, and that they have a print point.
 */
public record ArchivePrintPacket(int entityId, String bookKey) implements CustomPacketPayload {

    private static final int MAX = games.brennan.dungeontrain.archivebot.archive.ArchiveState.MAX_STRING;

    public static final Type<ArchivePrintPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "archive_print"));

    public static final StreamCodec<FriendlyByteBuf, ArchivePrintPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeVarInt(p.entityId);
            buf.writeUtf(p.bookKey, MAX);
        },
        buf -> new ArchivePrintPacket(buf.readVarInt(), buf.readUtf(MAX)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ArchivePrintPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (player.level().getEntity(packet.entityId) instanceof ArchiveBotEntity bot && bot.isReader(player)) {
                ArchiveBotBookEvents.onPrint(player, bot, packet.bookKey);
            }
        });
    }
}
