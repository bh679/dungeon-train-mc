package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.live.LiveChatPlants;
import games.brennan.dungeontrain.train.chatplant.ChatPlantGrower;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * Server → client, to a streamer: whose emoji are still ahead of them ({@code waiting}, the senders of
 * {@link LiveChatSpawnPacket}) and the ticks until their chat may send the next snowman. Their client tells the relay
 * ({@link LiveChatPlants}), which can then answer a sender at once. Sent when either changes ({@link ChatPlantGrower}).
 */
public record LiveChatPlantsPacket(List<String> waiting, int snowmanTicks) implements CustomPacketPayload {

    public static final int MAX_WAITING = 100;

    public static final Type<LiveChatPlantsPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "live_chat_plants"));

    public static final StreamCodec<ByteBuf, LiveChatPlantsPacket> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.stringUtf8(LiveChatSpawnPacket.MAX_TEXT).apply(ByteBufCodecs.list(MAX_WAITING)), LiveChatPlantsPacket::waiting,
        ByteBufCodecs.VAR_INT, LiveChatPlantsPacket::snowmanTicks,
        LiveChatPlantsPacket::new);

    public LiveChatPlantsPacket {
        waiting = List.copyOf(waiting);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LiveChatPlantsPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> LiveChatPlants.onServer(packet));
    }
}
