package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.narrative.reply.ReplyMail;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Client → server, once per login (sent even when empty): the reply letters this player has already held
 * (kept on their machine, so it follows them across worlds). Public pool ids only, like
 * {@link SharedBookReadSyncPacket}. The server takes the first one of each login and ignores the rest
 * ({@link ReplyMail#syncHeld}), and holds the player's mail back until it has arrived.
 */
public record MailHeldSyncPacket(List<Integer> ids) implements CustomPacketPayload {

    private static final int MAX_IDS = 10_000;

    public static final Type<MailHeldSyncPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "mail_held_sync"));

    public static final StreamCodec<FriendlyByteBuf, MailHeldSyncPacket> STREAM_CODEC =
        StreamCodec.of(MailHeldSyncPacket::encode, MailHeldSyncPacket::decode);

    private static void encode(FriendlyByteBuf buf, MailHeldSyncPacket p) {
        int n = Math.min(p.ids().size(), MAX_IDS);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) buf.writeVarInt(p.ids().get(i));
    }

    private static MailHeldSyncPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(Math.max(0, buf.readVarInt()), MAX_IDS);
        List<Integer> ids = new ArrayList<>(n);
        for (int i = 0; i < n; i++) ids.add(buf.readVarInt());
        return new MailHeldSyncPacket(ids);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(MailHeldSyncPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            ReplyMail.syncHeld(player, packet.ids());
        });
    }
}
