package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.ClientPortalRoomBorder;
import net.minecraft.Util;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * S2C: the player just built past the edge of their own tribute room, where nothing is saved, so the border
 * {@link PortalRoomBorderPacket} named turns red for a moment. Changes nothing for a client drawing no border.
 */
public record PortalRoomBorderAlertPacket() implements CustomPacketPayload {

    public static final PortalRoomBorderAlertPacket INSTANCE = new PortalRoomBorderAlertPacket();

    public static final Type<PortalRoomBorderAlertPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "portal_room_border_alert"));

    public static final StreamCodec<FriendlyByteBuf, PortalRoomBorderAlertPacket> STREAM_CODEC =
        StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(PortalRoomBorderAlertPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientPortalRoomBorder.alert(Util.getMillis()));
    }
}
