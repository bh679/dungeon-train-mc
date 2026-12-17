package games.brennan.dungeontrain.perks.net;

import games.brennan.dungeontrain.perks.PerksMod;
import games.brennan.dungeontrain.client.perks.state.PerkClientBalances;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server → client: the receiving player's perk balances, unspent unlock points and active points.
 * Also whether the next cosmic apple opens the sky, so the client can open it while the apple is
 * eaten ({@code client/constellation/ConstellationEating}). Sent by {@link games.brennan.dungeontrain.perks.PerkBalances#sync} whenever either can have changed.
 */
public record PerkBalancesPacket(int unlockPoints, int activePoints, boolean appleOpensSky) implements CustomPacketPayload {

    public static final Type<PerkBalancesPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(PerksMod.NAMESPACE, "perk_balances"));

    public static final StreamCodec<ByteBuf, PerkBalancesPacket> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, PerkBalancesPacket::unlockPoints,
        ByteBufCodecs.VAR_INT, PerkBalancesPacket::activePoints,
        ByteBufCodecs.BOOL, PerkBalancesPacket::appleOpensSky,
        PerkBalancesPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(PerkBalancesPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> PerkClientBalances.apply(packet.unlockPoints(), packet.activePoints(), packet.appleOpensSky()));
    }
}
