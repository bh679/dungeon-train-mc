package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: the player closed the archive screen of the Archive Bot {@code entityId}, so it can
 * go back to its rounds. Only releases the bot when this player is the one it is serving.
 */
public record ArchiveClosedPacket(int entityId) implements CustomPacketPayload {

    public static final Type<ArchiveClosedPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "archive_closed"));

    public static final StreamCodec<FriendlyByteBuf, ArchiveClosedPacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> buf.writeVarInt(p.entityId), buf -> new ArchiveClosedPacket(buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ArchiveClosedPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (player.level().getEntity(packet.entityId) instanceof ArchiveBotEntity bot) {
                bot.readerClosed(player);
            }
        });
    }
}
