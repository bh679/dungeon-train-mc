package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.trader.consign.ConsignmentMenu;
import games.brennan.dungeontrain.trader.consign.ConsignmentView;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: what an open broker window shows ({@link ConsignmentView}), as the market's own JSON.
 * Ignored unless that exact window is still open.
 */
public record ConsignmentStatePacket(int containerId, String json) implements CustomPacketPayload {

    /** Room for one listing's full item (the relay caps a blob at 256 KB) plus everything else. */
    public static final int MAX_JSON = 900_000;

    public static final Type<ConsignmentStatePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "consignment_state"));

    public static final StreamCodec<FriendlyByteBuf, ConsignmentStatePacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeVarInt(p.containerId);
            buf.writeUtf(p.json.length() > MAX_JSON ? "{}" : p.json, MAX_JSON);
        },
        buf -> new ConsignmentStatePacket(buf.readVarInt(), buf.readUtf(MAX_JSON)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ConsignmentStatePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player().containerMenu instanceof ConsignmentMenu menu && menu.containerId == packet.containerId) {
                menu.acceptView(ConsignmentView.parse(packet.json));
            }
        });
    }
}
