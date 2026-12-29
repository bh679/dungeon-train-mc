package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.AdvancementCountsClient;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * Server → client: how far along the local player is on advancements that count something, for the bar the
 * advancements screen draws on hover. Vanilla only knows criteria done, and these have a single one.
 * Only the entries that changed are sent; the client keeps the rest.
 */
public record AdvancementCountPacket(List<Entry> entries) implements CustomPacketPayload {

    /** {@code count} of the {@code target} advancement {@code id} asks for. */
    public record Entry(ResourceLocation id, long count, long target) {
        static final StreamCodec<RegistryFriendlyByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, Entry::id,
            ByteBufCodecs.VAR_LONG, Entry::count,
            ByteBufCodecs.VAR_LONG, Entry::target,
            Entry::new
        );
    }

    public static final Type<AdvancementCountPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "advancement_count"));

    public static final StreamCodec<RegistryFriendlyByteBuf, AdvancementCountPacket> STREAM_CODEC = StreamCodec.composite(
        Entry.STREAM_CODEC.apply(ByteBufCodecs.list()), AdvancementCountPacket::entries,
        AdvancementCountPacket::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound handler: only ever runs on the physical client. */
    public static void handle(AdvancementCountPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> AdvancementCountsClient.apply(packet.entries()));
    }
}
