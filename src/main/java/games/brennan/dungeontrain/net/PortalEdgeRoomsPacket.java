package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.portal.ClientPortalRoomHide;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Server → client: the boxes of the rooms standing across the sunk band's edge, which the client must not
 * draw from outside them (see {@link ClientPortalRoomHide}). The whole list each time, sent only when it
 * changes; empty almost everywhere on the track.
 */
public record PortalEdgeRoomsPacket(List<BoundingBox> rooms) implements CustomPacketPayload {

    public static final Type<PortalEdgeRoomsPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "portal_edge_rooms"));

    public static final StreamCodec<FriendlyByteBuf, PortalEdgeRoomsPacket> STREAM_CODEC =
        StreamCodec.of((buf, packet) -> packet.encode(buf), PortalEdgeRoomsPacket::decode);

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(rooms.size());
        for (BoundingBox room : rooms) {
            buf.writeInt(room.minX());
            buf.writeInt(room.minY());
            buf.writeInt(room.minZ());
            buf.writeInt(room.maxX());
            buf.writeInt(room.maxY());
            buf.writeInt(room.maxZ());
        }
    }

    public static PortalEdgeRoomsPacket decode(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        List<BoundingBox> rooms = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            rooms.add(new BoundingBox(buf.readInt(), buf.readInt(), buf.readInt(),
                buf.readInt(), buf.readInt(), buf.readInt()));
        }
        return new PortalEdgeRoomsPacket(List.copyOf(rooms));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(PortalEdgeRoomsPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientPortalRoomHide.update(packet.rooms()));
    }
}
