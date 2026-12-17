package games.brennan.dungeontrain.perks.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.perks.state.PerkClientState;
import games.brennan.dungeontrain.perks.PerkState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: the receiving player's whole {@link PerkState}. Sent on login, respawn,
 * dimension change and after every change ({@link games.brennan.dungeontrain.perks.Perks#sync}).
 * The state is small (a handful of ids and ints) so it is always sent whole, never as a delta.
 * {@code perksOn} carries {@link games.brennan.dungeontrain.perks.PerksGate#isOn()} with it.
 */
public record PerkStatePacket(PerkState state, boolean perksOn) implements CustomPacketPayload {

    public static final Type<PerkStatePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "perk_state"));

    public static final StreamCodec<FriendlyByteBuf, PerkStatePacket> STREAM_CODEC =
        StreamCodec.composite(
            PerkState.STREAM_CODEC.<FriendlyByteBuf>cast(), PerkStatePacket::state,
            ByteBufCodecs.BOOL.<FriendlyByteBuf>cast(), PerkStatePacket::perksOn,
            PerkStatePacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** The first world with perks on unlocks the perk items in the creative tab, from then on. */
    private static void rememberPerksWorld(boolean perksOn) {
        var marker = games.brennan.dungeontrain.client.SeenOnceMarker.perksWorld();
        if (!perksOn || !marker.isFirstEver()) return;
        marker.markSeen();
        games.brennan.dungeontrain.client.CreativeTabRefresh.rebuild();
    }

    /** Client-bound handler; only runs on the physical client. */
    public static void handle(PerkStatePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            games.brennan.dungeontrain.perks.PerksGate.setClient(packet.perksOn());
            rememberPerksWorld(packet.perksOn());
            PerkClientState.apply(ctx.player().getUUID(), packet.state());
        });
    }
}
