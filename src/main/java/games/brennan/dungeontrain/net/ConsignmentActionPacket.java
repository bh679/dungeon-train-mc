package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.trader.consign.ConsignmentAction;
import games.brennan.dungeontrain.trader.consign.ConsignmentActions;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * Client → server: a press in the broker's window ({@link ConsignmentAction}). {@code arg} is the
 * listing, offer or lot id; {@code ask} is the exact ask typed into the ghost slots and {@code note} the typed note (List) or the report reason (Report). The
 * server re-checks everything ({@link ConsignmentActions}).
 */
public record ConsignmentActionPacket(int containerId, ConsignmentAction action, String arg, List<ItemStack> ask,
                                      String note)
        implements CustomPacketPayload {

    private static final int MAX_ARG = 64;
    private static final int MAX_NOTE = ConsignmentActions.MAX_NOTE;

    public static final Type<ConsignmentActionPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "consignment_action"));

    private static final StreamCodec<RegistryFriendlyByteBuf, List<ItemStack>> ASK_CODEC =
        ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list(MarketService.MAX_STACKS));

    public static final StreamCodec<RegistryFriendlyByteBuf, ConsignmentActionPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeVarInt(p.containerId);
            buf.writeVarInt(p.action.ordinal());
            buf.writeUtf(p.arg.length() > MAX_ARG ? "" : p.arg, MAX_ARG);
            ASK_CODEC.encode(buf, p.ask.size() > MarketService.MAX_STACKS ? List.of() : p.ask);
            buf.writeUtf(p.note.length() > MAX_NOTE ? p.note.substring(0, MAX_NOTE) : p.note, MAX_NOTE);
        },
        buf -> new ConsignmentActionPacket(buf.readVarInt(), ConsignmentAction.byId(buf.readVarInt()),
            buf.readUtf(MAX_ARG), ASK_CODEC.decode(buf), buf.readUtf(MAX_NOTE)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ConsignmentActionPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) {
                ConsignmentActions.handle(player, packet.containerId, packet.action, packet.arg, packet.ask, packet.note);
            }
        });
    }
}
