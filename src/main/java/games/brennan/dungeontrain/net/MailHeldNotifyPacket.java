package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server → client: the player now holds reply letter {@code id}; remember it on this machine. */
public record MailHeldNotifyPacket(int id) implements CustomPacketPayload {

    public static final Type<MailHeldNotifyPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "mail_held_notify"));

    public static final StreamCodec<FriendlyByteBuf, MailHeldNotifyPacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> buf.writeVarInt(p.id()), buf -> new MailHeldNotifyPacket(buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound: only runs on the physical client. */
    public static void handle(MailHeldNotifyPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> games.brennan.dungeontrain.client.BookReplyStore.markHeld(packet.id()));
    }
}
