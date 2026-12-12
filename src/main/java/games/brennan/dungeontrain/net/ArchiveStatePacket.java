package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import games.brennan.dungeontrain.client.archivebot.ArchiveBotScreens;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server → client: what the archive screen on the Archive Bot {@code entityId} shows now. */
public record ArchiveStatePacket(int entityId, ArchiveState state) implements CustomPacketPayload {

    public static final Type<ArchiveStatePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "archive_state"));

    public static final StreamCodec<FriendlyByteBuf, ArchiveStatePacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeVarInt(p.entityId);
            p.state.write(buf);
        },
        buf -> new ArchiveStatePacket(buf.readVarInt(), ArchiveState.read(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ArchiveStatePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> ArchiveBotScreens.update(packet.entityId, packet.state));
    }
}
