package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.trader.consign.ConsignmentMenu;
import games.brennan.dungeontrain.trader.consign.ConsignmentView;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

/**
 * Server → client: what an open broker window shows ({@link ConsignmentView}), as the market's own JSON.
 * Ignored unless that exact window is still open. A push may leave out the selected listing
 * ({@code selSame}) or the item book ({@code bookSame}) when they haven't changed: the window keeps the
 * ones it had. The server keeps a push under {@link #MAX_JSON} itself (see {@code ConsignmentSession}).
 */
public record ConsignmentStatePacket(int containerId, String json) implements CustomPacketPayload {

    /** Room for one listing's full item (the relay caps a blob at 96 KB) plus everything else. */
    public static final int MAX_JSON = 900_000;

    public static final Type<ConsignmentStatePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "consignment_state"));

    public static final StreamCodec<FriendlyByteBuf, ConsignmentStatePacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeVarInt(p.containerId);
            buf.writeUtf(p.json.length() > MAX_JSON ? "{}" : p.json, MAX_JSON);
        },
        buf -> new ConsignmentStatePacket(buf.readVarInt(), buf.readUtf(MAX_JSON)));

    /**
     * {@code json} with the parts it left out as unchanged ({@code selSame}, {@code bookSame}, {@code offerSelSame}) taken from
     * {@code previous}; null when {@code json} isn't an object. Pure, for tests.
     */
    @Nullable
    public static JsonObject merge(@Nullable JsonObject previous, String json) {
        JsonObject next;
        try {
            next = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
        keep(previous, next, "selSame", "sel");
        keep(previous, next, "bookSame", "book");
        keep(previous, next, "offerSelSame", "offerSel");
        return next;
    }

    private static void keep(@Nullable JsonObject previous, JsonObject next, String flag, String field) {
        if (!next.has(flag)) return;
        next.remove(flag);
        if (previous != null && previous.has(field)) next.add(field, previous.get(field));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ConsignmentStatePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player().containerMenu instanceof ConsignmentMenu menu && menu.containerId == packet.containerId) {
                JsonObject next = merge(menu.viewJson(), packet.json);
                if (next == null) {
                    menu.acceptView(ConsignmentView.parse(packet.json));
                    return;
                }
                menu.acceptViewJson(next);
                menu.acceptView(ConsignmentView.of(next));
            }
        });
    }
}
