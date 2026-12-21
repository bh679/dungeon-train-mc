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
 * Client → server: reset my perks on the Archive Bot {@code entityId}. The server checks the program is
 * unlocked, the run is on the record and the whole price is paid.
 */
public record ArchiveResetPacket(int entityId) implements CustomPacketPayload {

    public static final Type<ArchiveResetPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "archive_reset_perks"));

    public static final StreamCodec<FriendlyByteBuf, ArchiveResetPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> buf.writeVarInt(p.entityId),
        buf -> new ArchiveResetPacket(buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ArchiveResetPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (player.level().getEntity(packet.entityId) instanceof ArchiveBotEntity bot && bot.isReader(player)) {
                ArchiveBotBookEvents.onReset(player, bot);
            }
        });
    }
}
