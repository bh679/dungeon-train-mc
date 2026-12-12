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
 * Client → server: the player answered "what is this book for?" on the Archive Bot {@code entityId}.
 * {@code purpose} is a purpose id, or "" for "not sure, skip"; {@code note} is the player's own words
 * for "other" (cleaned again on the server). Only the book the server is waiting on
 * counts, so a client can't sort books it never handed over.
 */
public record ArchiveSortPacket(int entityId, String bookKey, String purpose, String note) implements CustomPacketPayload {

    private static final int MAX = 128;

    public static final Type<ArchiveSortPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "archive_sort"));

    public static final StreamCodec<FriendlyByteBuf, ArchiveSortPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeVarInt(p.entityId);
            buf.writeUtf(p.bookKey, MAX);
            buf.writeUtf(p.purpose, MAX);
            buf.writeUtf(p.note, MAX);
        },
        buf -> new ArchiveSortPacket(buf.readVarInt(), buf.readUtf(MAX), buf.readUtf(MAX), buf.readUtf(MAX)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ArchiveSortPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (player.level().getEntity(packet.entityId) instanceof ArchiveBotEntity bot && bot.isReader(player)) {
                ArchiveBotBookEvents.onSorted(player, bot, packet.bookKey, packet.purpose, packet.note);
            }
        });
    }
}
