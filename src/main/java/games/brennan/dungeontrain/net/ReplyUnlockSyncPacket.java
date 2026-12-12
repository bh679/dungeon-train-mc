package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.ReplyUnlockClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: whether this player has written a book in any life, so the Reply button exists
 * ({@link games.brennan.dungeontrain.narrative.reply.ReplyUnlock}). Sent at every login (the client keeps
 * its copy across worlds) and after each signing.
 */
public record ReplyUnlockSyncPacket(boolean unlocked) implements CustomPacketPayload {

    public static final Type<ReplyUnlockSyncPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "reply_unlock_sync"));

    public static final StreamCodec<FriendlyByteBuf, ReplyUnlockSyncPacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> buf.writeBoolean(p.unlocked()), buf -> new ReplyUnlockSyncPacket(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ReplyUnlockSyncPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> ReplyUnlockClient.set(packet.unlocked()));
    }
}
