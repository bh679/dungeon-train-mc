package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.LoadingMenuMobPause;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: the join loading menu has closed (Space, or its story ran out), so the mobs on the
 * train may start moving. Sent before the fly-in shot; {@link CinematicDonePacket} follows after it.
 */
public record LoadingMenuClosedPacket() implements CustomPacketPayload {

    public static final Type<LoadingMenuClosedPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "loading_menu_closed"));

    public static final StreamCodec<FriendlyByteBuf, LoadingMenuClosedPacket> STREAM_CODEC =
        StreamCodec.unit(new LoadingMenuClosedPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LoadingMenuClosedPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            LoadingMenuMobPause.menuClosed(player.getUUID());
        });
    }
}
