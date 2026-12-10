package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.hack.HackReportReply;
import games.brennan.dungeontrain.hack.HackReports;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: the player reported a hack. Sent from the {@code /reporthack} form, a "Hack" answer to the
 * bug question ({@code /bug} or the death screen), or the chat prompt's [Report].
 *
 * <p>{@code slot} is the inventory slot of the item being reported, or {@link #HELD} for whatever is in the main
 * hand when the server reads it, or {@link #NONE}. The server reads the stack itself; the client only names a
 * slot, so a modified client cannot invent an item. Uuid, name and time are the server's.</p>
 */
public record HackReportPacket(String category, String comment, String source, int slot) implements CustomPacketPayload {

    public static final int HELD = -1;
    public static final int NONE = -2;

    private static final int MAX_TOKEN = 16;

    public static final Type<HackReportPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "hack_report"));

    public static final StreamCodec<FriendlyByteBuf, HackReportPacket> STREAM_CODEC =
        StreamCodec.of(HackReportPacket::encode, HackReportPacket::decode);

    private static void encode(FriendlyByteBuf buf, HackReportPacket p) {
        buf.writeUtf(p.category == null ? "" : p.category, MAX_TOKEN);
        buf.writeUtf(p.comment == null ? "" : p.comment, HackReports.MAX_COMMENT * 4);
        buf.writeUtf(p.source == null ? "" : p.source, MAX_TOKEN);
        buf.writeVarInt(p.slot);
    }

    private static HackReportPacket decode(FriendlyByteBuf buf) {
        return new HackReportPacket(buf.readUtf(MAX_TOKEN), buf.readUtf(HackReports.MAX_COMMENT * 4),
            buf.readUtf(MAX_TOKEN), buf.readVarInt());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(HackReportPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            ItemStack stack = stackFor(player, packet.slot);
            if (HackReports.report(player, packet.category, packet.comment, packet.source, stack)) {
                HackReportReply.send(player);
            } else {
                HackReportReply.sendBusy(player);
            }
        });
    }

    static ItemStack stackFor(ServerPlayer player, int slot) {
        if (slot == HELD) return player.getMainHandItem();
        var inv = player.getInventory();
        if (slot >= 0 && slot < inv.getContainerSize()) return inv.getItem(slot);
        return ItemStack.EMPTY;
    }
}
