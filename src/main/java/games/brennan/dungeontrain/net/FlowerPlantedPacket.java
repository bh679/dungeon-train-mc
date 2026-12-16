package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.live.LiveHonourChat;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: this player just planted {@code flower} (a block id) with a TV or Live Eye on
 * ({@code event/FlowerTributeEvents}). Only the server knows a placement stood; only the client knows who
 * died in its Live chat, so {@link LiveHonourChat} decides whether to ask who it is for.
 */
public record FlowerPlantedPacket(ResourceLocation flower) implements CustomPacketPayload {

    public static final Type<FlowerPlantedPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "flower_planted"));

    public static final StreamCodec<FriendlyByteBuf, FlowerPlantedPacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> buf.writeResourceLocation(p.flower), buf -> new FlowerPlantedPacket(buf.readResourceLocation()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(FlowerPlantedPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> LiveHonourChat.onPlanted(packet.flower()));
    }
}
