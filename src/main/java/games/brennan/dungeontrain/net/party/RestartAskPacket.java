package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.party.PartyRestartClient;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * Server to client: the host wants a new train, and this player isn't done with their death.
 *
 * @param kind       {@link Kind#ASK} is the question; the rest say how it ended
 * @param inRoom     they are in their tribute room, else still on the death screen
 * @param seconds    how long they have; no answer is a yes
 * @param carried    what they carry and would lose
 * @param enderChest what their Ender Chest would lose
 */
public record RestartAskPacket(Kind kind, String hostName, boolean inRoom, int seconds, List<ItemStack> carried,
                               List<ItemStack> enderChest) implements CustomPacketPayload {

    public enum Kind { ASK, CANCELLED, SOMEONE_SAID_NO, OVER }

    public static final Type<RestartAskPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_restart_ask"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RestartAskPacket> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT.map(i -> Kind.values()[Math.floorMod(i, Kind.values().length)], Kind::ordinal), RestartAskPacket::kind,
        ByteBufCodecs.stringUtf8(64), RestartAskPacket::hostName,
        ByteBufCodecs.BOOL, RestartAskPacket::inRoom,
        ByteBufCodecs.VAR_INT, RestartAskPacket::seconds,
        ItemStack.OPTIONAL_LIST_STREAM_CODEC, RestartAskPacket::carried,
        ItemStack.OPTIONAL_LIST_STREAM_CODEC, RestartAskPacket::enderChest,
        RestartAskPacket::new);

    public static RestartAskPacket ended(Kind why, String hostName) {
        return new RestartAskPacket(why, hostName, false, 0, List.of(), List.of());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound: only runs on the physical client. */
    public static void handle(RestartAskPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> PartyRestartClient.onAsk(packet));
    }
}
