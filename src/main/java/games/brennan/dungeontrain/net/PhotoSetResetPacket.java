package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.EarnedPhotos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: the local player reset their advancements, so the photos kept so far become an earlier
 * set and a new one starts. Carries nothing: the client numbers its own sets. See {@link EarnedPhotos#startNewSet}.
 */
public record PhotoSetResetPacket() implements CustomPacketPayload {

    public static final PhotoSetResetPacket INSTANCE = new PhotoSetResetPacket();

    public static final Type<PhotoSetResetPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "photo_set_reset"));

    public static final StreamCodec<FriendlyByteBuf, PhotoSetResetPacket> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound handler — only ever runs on the physical client. */
    public static void handle(PhotoSetResetPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(EarnedPhotos::startNewSet);
    }
}
