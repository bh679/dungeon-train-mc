package games.brennan.dungeontrain.perks.net;

import games.brennan.dungeontrain.perks.PerksMod;
import games.brennan.dungeontrain.client.perks.ThrowsSeenClient;
import games.brennan.dungeontrain.perks.effects.warlock.PerkThrow;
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
 * at login and on the first throw of each kind. One bit per {@link PerkThrow}, in order.
 */
public record ThrowsSeenSyncPacket(Set<PerkThrow> seen) implements CustomPacketPayload {

    public static final Type<ThrowsSeenSyncPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(PerksMod.NAMESPACE, "throws_seen_sync"));

    public static final StreamCodec<FriendlyByteBuf, ThrowsSeenSyncPacket> STREAM_CODEC =
        StreamCodec.of((buf, p) -> buf.writeVarInt(toBits(p.seen())), buf -> new ThrowsSeenSyncPacket(fromBits(buf.readVarInt())));

    public ThrowsSeenSyncPacket {
        seen = Set.copyOf(seen);
    }

    private static int toBits(Set<PerkThrow> seen) {
        int bits = 0;
        for (PerkThrow kind : seen) bits |= 1 << kind.ordinal();
        return bits;
    }

    private static Set<PerkThrow> fromBits(int bits) {
        Set<PerkThrow> seen = EnumSet.noneOf(PerkThrow.class);
        for (PerkThrow kind : PerkThrow.values()) if ((bits & 1 << kind.ordinal()) != 0) seen.add(kind);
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
