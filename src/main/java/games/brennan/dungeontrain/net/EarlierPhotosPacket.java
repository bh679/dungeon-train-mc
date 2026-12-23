package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.EarlierPhotoTiles;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashSet;
import java.util.Set;

/**
 * Client → server, at login and after an advancement reset: the photo advancements this client keeps photos of
 * from before a reset. Photos live only on the client, so this is how the server learns which of their tiles to
 * leave on the screen ({@link EarlierPhotoTiles}).
 */
public record EarlierPhotosPacket(Set<ResourceLocation> advancements) implements CustomPacketPayload {

    public static final Type<EarlierPhotosPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "earlier_photos"));

    /** There are about a hundred photo advancements; a longer list is refused. */
    public static final int MAX_IDS = 512;

    public static final StreamCodec<FriendlyByteBuf, EarlierPhotosPacket> STREAM_CODEC =
        StreamCodec.of((buf, packet) -> packet.encode(buf), EarlierPhotosPacket::decode);

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(advancements.size());
        advancements.forEach(buf::writeResourceLocation);
    }

    public static EarlierPhotosPacket decode(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_IDS) throw new IllegalArgumentException("earlier photos: " + count + " ids");
        Set<ResourceLocation> ids = new HashSet<>();
        for (int i = 0; i < count; i++) ids.add(buf.readResourceLocation());
        return new EarlierPhotosPacket(Set.copyOf(ids));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(EarlierPhotosPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) EarlierPhotoTiles.onReport(player, packet.advancements());
        });
    }
}
