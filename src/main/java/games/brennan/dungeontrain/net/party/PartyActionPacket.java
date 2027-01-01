package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.nap.party.PartySave;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client to server: the host pressed a button on the bed screen ({@code nap/party/PartySave}). The server decides again whether it counts. */
public record PartyActionPacket(Action action) implements CustomPacketPayload {

    public enum Action { REQUEST_SLEEP, LEAVE_BEHIND, CANCEL, SAVE_ALL, STAY_AWAKE }

    public static final Type<PartyActionPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_action"));

    public static final StreamCodec<FriendlyByteBuf, PartyActionPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> buf.writeEnum(p.action),
        buf -> new PartyActionPacket(buf.readEnum(Action.class)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(PartyActionPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) PartySave.onAction(player, packet.action);
        });
    }
}
