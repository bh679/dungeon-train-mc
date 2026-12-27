package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.archivebot.ArchiveBotScreens;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: the Archive Bot {@code entityId} let its reader go (they walked away, it was hit,
 * died or was removed), so close its archive screen if that is the one open.
 */
public record CloseArchivePacket(int entityId) implements CustomPacketPayload {

    public static final Type<CloseArchivePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "close_archive"));

    public static final StreamCodec<FriendlyByteBuf, CloseArchivePacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> buf.writeVarInt(p.entityId), buf -> new CloseArchivePacket(buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(CloseArchivePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> ArchiveBotScreens.close(packet.entityId));
    }
}
