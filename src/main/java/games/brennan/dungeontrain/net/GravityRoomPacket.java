package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.GravityRoomClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * S2C: whether the player is inside a dimensional room (not its corridors), where rolled gravity snaps
 * back to normal ({@code worldgen.GravityBody}). Only the server knows where the rooms' bodies end and the
 * corridors start; sent when it changes, and reset with the connection.
 */
public record GravityRoomPacket(boolean inRoom) implements CustomPacketPayload {

    public static final Type<GravityRoomPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "gravity_room"));

    public static final StreamCodec<FriendlyByteBuf, GravityRoomPacket> STREAM_CODEC =
            StreamCodec.of((buf, packet) -> buf.writeBoolean(packet.inRoom), buf -> new GravityRoomPacket(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(GravityRoomPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> GravityRoomClient.set(packet.inRoom));
    }
}
