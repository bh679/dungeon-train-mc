package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.nap.party.PartySave;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client to server: a guest's answer to being left behind. */
public record PartyAnswerPacket(boolean yes) implements CustomPacketPayload {

    public static final Type<PartyAnswerPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_answer"));

    public static final StreamCodec<FriendlyByteBuf, PartyAnswerPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> buf.writeBoolean(p.yes),
        buf -> new PartyAnswerPacket(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(PartyAnswerPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) PartySave.onAnswer(player, packet.yes);
        });
    }
}
