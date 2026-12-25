package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.discord.BugReportItems;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Client → server: the slots ({@code CarriedSlots}) of the items a bug report is about, sent just before the survey answer
 * itself (same connection, so it is handled first). Only slots travel: the server reads the stacks, so a modified
 * client cannot invent an item. {@link BugReportItems} holds them for the answer.
 */
public record BugReportItemsPacket(List<Integer> slots) implements CustomPacketPayload {

    public static final Type<BugReportItemsPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "bug_report_items"));

    public static final StreamCodec<FriendlyByteBuf, BugReportItemsPacket> STREAM_CODEC =
        StreamCodec.of(BugReportItemsPacket::encode, BugReportItemsPacket::decode);

    public BugReportItemsPacket {
        slots = slots == null ? List.of() : slots.stream().limit(HackReportPacket.MAX_SLOTS).toList();
    }

    private static void encode(FriendlyByteBuf buf, BugReportItemsPacket p) {
        buf.writeVarInt(p.slots.size());
        for (int slot : p.slots) buf.writeVarInt(slot);
    }

    private static BugReportItemsPacket decode(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        if (n < 0 || n > HackReportPacket.MAX_SLOTS) throw new DecoderException("bug report names " + n + " slots");
        List<Integer> slots = new ArrayList<>(n);
        for (int i = 0; i < n; i++) slots.add(buf.readVarInt());
        return new BugReportItemsPacket(slots);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BugReportItemsPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            List<Integer> slots = packet.slots.stream().filter(s -> s >= 0).toList();
            BugReportItems.hold(player.getUUID(), HackReportPacket.stacksFor(player, slots));
        });
    }
}
