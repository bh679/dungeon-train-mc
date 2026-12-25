package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.AfkLeaveClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client, to the host alone on a shared world who has been idle too long
 * ({@code event/MultiplayerAfk}): leave to the title screen now. {@code napped} says a bed save was
 * taken first, so the world {@code levelId} is deleted on the way out as it is after a bed; without
 * one the world is only saved and closed.
 */
public record AfkLeavePacket(boolean napped, String levelId) implements CustomPacketPayload {

    private static final int MAX_LEVEL_ID = 255;

    public static final Type<AfkLeavePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "afk_leave"));

    public static final StreamCodec<FriendlyByteBuf, AfkLeavePacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> {
            buf.writeBoolean(p.napped);
            buf.writeUtf(p.levelId, MAX_LEVEL_ID);
        }, buf -> new AfkLeavePacket(buf.readBoolean(), buf.readUtf(MAX_LEVEL_ID)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(AfkLeavePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> AfkLeaveClient.leave(packet.napped, packet.levelId));
    }
}
