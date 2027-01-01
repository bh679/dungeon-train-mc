package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.FreePlayConfirmClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: a tainting action (a creative/spectator switch or a cheat
 * command) was intercepted and held; ask the player to confirm entering Free
 * Play before it commits.
 *
 * <p>Carries a short human-readable label of what triggered it (e.g.
 * {@code "/gamemode creative"}). The client either opens
 * {@link games.brennan.dungeontrain.client.FreePlayConfirmScreen} or, if the
 * player has opted out of the prompt, immediately replies confirmed — see
 * {@link FreePlayConfirmClient}.</p>
 *
 * <p>On a dedicated server set to Live ({@code cheat/LiveServer}) the same packet carries the warning
 * instead: {@code live}, with the player's kicks so far and how many come before a ban.</p>
 */
public record ShowFreePlayConfirmPacket(String label, boolean live, int kicks, int kicksBeforeBan)
        implements CustomPacketPayload {

    /** The ordinary Free Play question. */
    public ShowFreePlayConfirmPacket(String label) {
        this(label, false, 0, 0);
    }

    /** The warning on a Live server, where going ahead is a kick or a ban. */
    public static ShowFreePlayConfirmPacket live(String label, int kicks, int kicksBeforeBan) {
        return new ShowFreePlayConfirmPacket(label, true, kicks, kicksBeforeBan);
    }

    public static final Type<ShowFreePlayConfirmPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "show_free_play_confirm"));

    public static final StreamCodec<FriendlyByteBuf, ShowFreePlayConfirmPacket> STREAM_CODEC =
        StreamCodec.of(
            (buf, pkt) -> {
                buf.writeUtf(pkt.label());
                buf.writeBoolean(pkt.live());
                buf.writeVarInt(pkt.kicks());
                buf.writeVarInt(pkt.kicksBeforeBan());
            },
            buf -> new ShowFreePlayConfirmPacket(buf.readUtf(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound — only runs on the physical client (mirrors {@code CinematicIntroPacket}). */
    public static void handle(ShowFreePlayConfirmPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> FreePlayConfirmClient.onShow(packet));
    }
}
