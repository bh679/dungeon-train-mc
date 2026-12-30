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

/**
 * Client → server: reverse one level of {@code perkId} on the Archive Bot {@code entityId}. The server checks
 * the program is unlocked, the run is on the record, an apple is handed in and the level can come off.
 */
public record ArchiveReversePacket(int entityId, String perkId) implements CustomPacketPayload {

    public static final Type<ArchiveReversePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "archive_reverse_perk"));

    public static final StreamCodec<FriendlyByteBuf, ArchiveReversePacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeVarInt(p.entityId);
            buf.writeUtf(p.perkId, ArchiveState.MAX_PERK_ID);
        },
        buf -> new ArchiveReversePacket(buf.readVarInt(), buf.readUtf(ArchiveState.MAX_PERK_ID)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ArchiveReversePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (player.level().getEntity(packet.entityId) instanceof ArchiveBotEntity bot && bot.isReader(player)) {
                ArchiveBotBookEvents.onReverse(player, bot, packet.perkId);
            }
        });
    }
}
