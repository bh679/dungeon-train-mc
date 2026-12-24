package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.AfkAutoPause;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: the answer to {@link AfkRewindPacket}. {@code rewound} says whether the train was
 * rolled back; either way the client may now open the pause menu.
 */
public record AfkRewindAckPacket(boolean rewound) implements CustomPacketPayload {

    public static final Type<AfkRewindAckPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "afk_rewind_ack"));

    public static final StreamCodec<FriendlyByteBuf, AfkRewindAckPacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> buf.writeBoolean(p.rewound),
            buf -> new AfkRewindAckPacket(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(AfkRewindAckPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> AfkAutoPause.onRewindAck(packet.rewound));
    }
}
