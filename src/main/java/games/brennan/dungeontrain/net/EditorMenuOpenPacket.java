package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.BuildingTimeEvents;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: the X menu (either surface, or a screen reached from it) just opened or closed.
 * Sent on the change only. The server cannot see a client's menu, and time spent in this one counts
 * as building ({@link BuildingTimeEvents}).
 *
 * <p>Not a trust concern: it only counts in an editor or Train Builder world, and the idle rules
 * still stop the clock on a player who is not using it.</p>
 */
public record EditorMenuOpenPacket(boolean open) implements CustomPacketPayload {

    public static final Type<EditorMenuOpenPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "editor_menu_open"));

    public static final StreamCodec<FriendlyByteBuf, EditorMenuOpenPacket> STREAM_CODEC =
        StreamCodec.of(EditorMenuOpenPacket::encode, EditorMenuOpenPacket::decode);

    private static void encode(FriendlyByteBuf buf, EditorMenuOpenPacket p) {
        buf.writeBoolean(p.open);
    }

    private static EditorMenuOpenPacket decode(FriendlyByteBuf buf) {
        return new EditorMenuOpenPacket(buf.readBoolean());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(EditorMenuOpenPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            BuildingTimeEvents.setMenuOpen(player.getUUID(), packet.open);
        });
    }
}
