package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.archivebot.ArchiveBotScreens;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: open the archive screen on the Archive Bot {@code entityId}. {@code intro} is true when
 * the player opened it themselves (an empty-hand right-click): the screen starts with the robot's face.
 * The bot opening it after a hand-over skips that.
 */
public record OpenArchivePacket(int entityId, boolean intro) implements CustomPacketPayload {

    public static final Type<OpenArchivePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "open_archive"));

    public static final StreamCodec<FriendlyByteBuf, OpenArchivePacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> {
            buf.writeVarInt(p.entityId);
            buf.writeBoolean(p.intro);
        }, buf -> new OpenArchivePacket(buf.readVarInt(), buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(OpenArchivePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> ArchiveBotScreens.open(packet.entityId, packet.intro));
    }
}
