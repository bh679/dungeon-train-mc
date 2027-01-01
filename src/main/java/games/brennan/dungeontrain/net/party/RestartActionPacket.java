package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.player.restart.PartyRestart;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client to server: a press in a party that has died. The server decides again whether it counts. */
public record RestartActionPacket(Action action) implements CustomPacketPayload {

    /** The first three are the host's (guests may go back too, once the host has kept them waiting). */
    public enum Action { NEW_TRAIN, CANCEL, BACK_TO_TRAIN, ALLOW, NOT_YET }

    public static final Type<RestartActionPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_restart_action"));

    public static final StreamCodec<FriendlyByteBuf, RestartActionPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> buf.writeEnum(p.action),
        buf -> new RestartActionPacket(buf.readEnum(Action.class)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(RestartActionPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) PartyRestart.onAction(player, packet.action);
        });
    }
}
