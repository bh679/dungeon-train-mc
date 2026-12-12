package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.hack.HackFound;
import games.brennan.dungeontrain.hack.HackReportReply;
import games.brennan.dungeontrain.hack.HackReports;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Client → server: the player reported a hack. Sent from the {@code /reporthack} form, a "Hack" answer to the
 * bug question ({@code /bug} or the death screen), or the chat prompt's [Report], all through
 * {@code client.hack.HackReportFlowScreen}. {@code found} / {@code when} answer "How did you find it?" and
 * "When?" for a hacked item ({@link HackFound}; "" when not asked), and the server refuses a blank comment.
 *
 * <p>{@code slots} are the inventory slots of the items being reported (the picker sends several), or one of
 * {@link #HELD} for whatever is in the main hand when the server reads it, or {@link #NONE}. The server reads
 * the stacks itself; the client only names slots, so a modified client cannot invent an item. Uuid, name and
 * time are the server's.</p>
 */
public record HackReportPacket(String category, String comment, String found, String when, String source,
                               List<Integer> slots)
    implements CustomPacketPayload {

    public static final int HELD = -1;
    public static final int NONE = -2;

    /** Most slots one packet names: the whole inventory (36 + armour + offhand). */
    public static final int MAX_SLOTS = 41;

    private static final int MAX_TOKEN = 16;

    public HackReportPacket {
        slots = slots == null ? List.of() : List.copyOf(slots);
        found = HackFound.how(found);
        when = HackFound.when(found, when);
        // A survey note runs to 5000 characters; the report keeps HackReports.MAX_COMMENT and the encoder
        // throws past MAX_COMMENT * 4, so clip here rather than drop the player's connection on send.
        if (comment != null && comment.length() > HackReports.MAX_COMMENT) {
            comment = comment.substring(0, HackReports.MAX_COMMENT);
        }
    }

    /** A report about one slot (or {@link #HELD} / {@link #NONE}). */
    public HackReportPacket(String category, String comment, String found, String when, String source, int slot) {
        this(category, comment, found, when, source, List.of(slot));
    }

    /** The first slot named, or {@link #NONE}. */
    public int slot() {
        return slots.isEmpty() ? NONE : slots.get(0);
    }

    public static final Type<HackReportPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "hack_report"));

    public static final StreamCodec<FriendlyByteBuf, HackReportPacket> STREAM_CODEC =
        StreamCodec.of(HackReportPacket::encode, HackReportPacket::decode);

    private static void encode(FriendlyByteBuf buf, HackReportPacket p) {
        buf.writeUtf(p.category == null ? "" : p.category, MAX_TOKEN);
        buf.writeUtf(p.comment == null ? "" : p.comment, HackReports.MAX_COMMENT * 4);
        buf.writeUtf(p.found, MAX_TOKEN);
        buf.writeUtf(p.when, MAX_TOKEN);
        buf.writeUtf(p.source == null ? "" : p.source, MAX_TOKEN);
        List<Integer> slots = p.slots.size() > MAX_SLOTS ? p.slots.subList(0, MAX_SLOTS) : p.slots;
        buf.writeVarInt(slots.size());
        for (int slot : slots) buf.writeVarInt(slot);
    }

    private static HackReportPacket decode(FriendlyByteBuf buf) {
        String category = buf.readUtf(MAX_TOKEN);
        String comment = buf.readUtf(HackReports.MAX_COMMENT * 4);
        String found = buf.readUtf(MAX_TOKEN);
        String when = buf.readUtf(MAX_TOKEN);
        String source = buf.readUtf(MAX_TOKEN);
        int n = buf.readVarInt();
        if (n < 0 || n > MAX_SLOTS) throw new DecoderException("hack report names " + n + " slots");
        List<Integer> slots = new ArrayList<>(n);
        for (int i = 0; i < n; i++) slots.add(buf.readVarInt());
        return new HackReportPacket(category, comment, found, when, source, slots);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(HackReportPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (packet.comment == null || packet.comment.isBlank()) {
                HackReportReply.sendNeedComment(player);
                return;
            }
            HackReports.Outcome outcome = HackReports.reportMany(player, packet.category, packet.comment,
                packet.found, packet.when, packet.source, stacksFor(player, packet.slots));
            if (outcome.taken()) {
                HackReportReply.send(player, outcome);
            } else {
                HackReportReply.sendBusy(player);
            }
        });
    }

    /** The stacks the named slots hold, each slot once; unknown slots are skipped. */
    static List<ItemStack> stacksFor(ServerPlayer player, List<Integer> slots) {
        Set<Integer> seen = new LinkedHashSet<>();
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot : slots) {
            if (!seen.add(slot)) continue;
            ItemStack stack = stackFor(player, slot);
            if (!stack.isEmpty()) stacks.add(stack);
        }
        return stacks;
    }

    static ItemStack stackFor(ServerPlayer player, int slot) {
        if (slot == HELD) return player.getMainHandItem();
        var inv = player.getInventory();
        if (slot >= 0 && slot < inv.getContainerSize()) return inv.getItem(slot);
        return ItemStack.EMPTY;
    }
}
