package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.party.PartyRestartClient;
import games.brennan.dungeontrain.player.restart.RestartRow;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.Optional;

/**
 * Server to client: everyone in the party is dead. The host gets the list and chooses; guests see that they
 * are waiting.
 *
 * @param seconds what is left of the host's time to choose; 0 when it isn't running
 * @param mayGoBack a guest need not wait for the host any longer
 */
public record RestartPromptPacket(Stage stage, String hostName, int seconds, boolean mayGoBack, List<RestartRow> rows,
                                  Optional<Component> note) implements CustomPacketPayload {

    public enum Stage {
        /** Nothing to show: it is over. */
        CLOSED,
        /** For a guest: the host has still to choose. */
        WAITING_FOR_HOST,
        /** For the host: choose. */
        CHOOSE,
        /** For the host: someone has been asked. */
        ASKING,
        /** Too late to press anything. */
        LEAVING
    }

    public static final Type<RestartPromptPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_restart_prompt"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RestartPromptPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeEnum(p.stage);
            buf.writeUtf(p.hostName, 64);
            buf.writeVarInt(p.seconds);
            buf.writeBoolean(p.mayGoBack);
            buf.writeCollection(p.rows, (b, row) -> RestartRow.STREAM_CODEC.encode(b, row));
            ByteBufCodecs.optional(ComponentSerialization.STREAM_CODEC).encode(buf, p.note);
        },
        buf -> new RestartPromptPacket(buf.readEnum(Stage.class), buf.readUtf(64), buf.readVarInt(), buf.readBoolean(),
            List.copyOf(buf.readList(b -> RestartRow.STREAM_CODEC.decode(b))),
            ByteBufCodecs.optional(ComponentSerialization.STREAM_CODEC).decode(buf)));

    public static RestartPromptPacket closed() {
        return new RestartPromptPacket(Stage.CLOSED, "", 0, false, List.of(), Optional.empty());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound: only runs on the physical client. */
    public static void handle(RestartPromptPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> PartyRestartClient.onPrompt(packet));
    }
}
