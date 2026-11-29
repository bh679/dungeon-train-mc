package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.snapshot.NapRideSnapshots;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: this login woke a nap taken in {@code levelId} ({@code nap/NapWakeEvents}), so the
 * client brings back the ride photos it kept from before the nap ({@link NapRideSnapshots#adopt}).
 */
public record NapWokePacket(String levelId) implements CustomPacketPayload {

    /** Longest save-folder name sent; longer ones are cut (the client then finds no folder). */
    private static final int MAX_LEVEL_ID = 256;

    public static final Type<NapWokePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "nap_woke"));

    public static final StreamCodec<FriendlyByteBuf, NapWokePacket> STREAM_CODEC =
        StreamCodec.of(
            (buf, pkt) -> buf.writeUtf(pkt.levelId(), MAX_LEVEL_ID),
            buf -> new NapWokePacket(buf.readUtf(MAX_LEVEL_ID)));

    public NapWokePacket {
        levelId = levelId == null ? "" : levelId.length() > MAX_LEVEL_ID ? levelId.substring(0, MAX_LEVEL_ID) : levelId;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound — only runs on the physical client. */
    public static void handle(NapWokePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> NapRideSnapshots.adopt(packet.levelId()));
    }
}
