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

/** Client → server: the archive screen on the Archive Bot {@code entityId} opened and wants its data. */
public record ArchiveStateRequestPacket(int entityId) implements CustomPacketPayload {

    public static final Type<ArchiveStateRequestPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "archive_state_request"));

    public static final StreamCodec<FriendlyByteBuf, ArchiveStateRequestPacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> buf.writeVarInt(p.entityId), buf -> new ArchiveStateRequestPacket(buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ArchiveStateRequestPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (player.level().getEntity(packet.entityId) instanceof ArchiveBotEntity bot && bot.isReader(player)) {
                ArchiveBotBookEvents.sendState(player, bot, "");
            }
        });
    }
}
