package games.brennan.dungeontrain.net;

import games.brennan.dungeonperks.perks.PerkDisplayMode;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.PerkViewClient;
import games.brennan.dungeontrain.event.PerkViewSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * How a cosmic apple shows this player's perks, both ways: the server says the current view on login and
 * after {@code /perks <view>}; the client says a new one picked on the Options screen's Perk view row.
 *
 * <p>The choice itself lives in the player's perk file on the server ({@link PerkViewSync}), so the row
 * and the command can never disagree.</p>
 */
public record PerkViewPacket(PerkDisplayMode mode) implements CustomPacketPayload {

    public static final Type<PerkViewPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "perk_view"));

    /** Longest mode id accepted off the wire. */
    private static final int MAX_ID = 16;

    public static final StreamCodec<FriendlyByteBuf, PerkViewPacket> STREAM_CODEC =
        StreamCodec.of(PerkViewPacket::encode, PerkViewPacket::decode);

    private static void encode(FriendlyByteBuf buf, PerkViewPacket pkt) {
        buf.writeUtf(pkt.mode().id(), MAX_ID);
    }

    /** An unknown view reads as {@link PerkDisplayMode#AUTO}. */
    private static PerkViewPacket decode(FriendlyByteBuf buf) {
        return new PerkViewPacket(PerkDisplayMode.parse(buf.readUtf(MAX_ID)).orElse(PerkDisplayMode.AUTO));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(PerkViewPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) {
                PerkViewSync.pickedOnClient(player, packet.mode());
            } else {
                PerkViewClient.fromServer(packet.mode());
            }
        });
    }
}
