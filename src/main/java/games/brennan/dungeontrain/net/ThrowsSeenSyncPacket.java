package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.perks.ThrowsSeenClient;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowKind;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.EnumSet;
import java.util.Set;

/**
 * Server → client: the Throwables this player has thrown in any life
 * ({@link games.brennan.dungeontrain.perks.effects.warlock.GlobalThrowsSeen}), so their hover text shows. Sent
 * at login and on the first throw of each kind. One bit per {@link ThrowKind}, in order.
 */
public record ThrowsSeenSyncPacket(Set<ThrowKind> seen) implements CustomPacketPayload {

    public static final Type<ThrowsSeenSyncPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "throws_seen_sync"));

    public static final StreamCodec<FriendlyByteBuf, ThrowsSeenSyncPacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> buf.writeVarInt(toBits(p.seen())), buf -> new ThrowsSeenSyncPacket(fromBits(buf.readVarInt())));

    public ThrowsSeenSyncPacket {
        seen = Set.copyOf(seen);
    }

    private static int toBits(Set<ThrowKind> seen) {
        int bits = 0;
        for (ThrowKind kind : seen) bits |= 1 << kind.ordinal();
        return bits;
    }

    private static Set<ThrowKind> fromBits(int bits) {
        Set<ThrowKind> seen = EnumSet.noneOf(ThrowKind.class);
        for (ThrowKind kind : ThrowKind.values()) if ((bits & 1 << kind.ordinal()) != 0) seen.add(kind);
        return seen;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ThrowsSeenSyncPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> ThrowsSeenClient.set(packet.seen()));
    }
}
