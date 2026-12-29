package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.photo.album.FoundAlbums;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: the player voted on the found album they are looking through ({@code liked} = Yes).
 *
 * <p>Carries only the answer: which album it is, the server reads from the player's hands
 * ({@link FoundAlbums#vote}). Sent just before the view closes, so it lands ahead of the
 * {@link AlbumViewClosedPacket} that burns the album.</p>
 */
public record AlbumVotePacket(boolean liked) implements CustomPacketPayload {

    public static final Type<AlbumVotePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "album_vote"));

    public static final StreamCodec<FriendlyByteBuf, AlbumVotePacket> STREAM_CODEC =
        StreamCodec.of((buf, packet) -> buf.writeBoolean(packet.liked), buf -> new AlbumVotePacket(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(AlbumVotePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) FoundAlbums.vote(player, packet.liked());
        });
    }
}
