package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.nap.party.PartyPromptClient;
import games.brennan.dungeontrain.nap.party.PartyRow;
import games.brennan.dungeontrain.nap.party.PartySave;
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

/** Server to client: the host's bed screen while others are on: everyone and whether they are ready, and what the
 * main button does. {@code open} false closes it. {@code session} tells one use of a bed from the next, so a
 * late list never brings back a screen the host closed. */
public record PartyPromptPacket(int session, boolean open, boolean night, PartySave.Button button, List<PartyRow> rows, Optional<Component> note) implements CustomPacketPayload {

    /** Far more than a LAN world holds. */
    private static final int MAX_ROWS = 256;

    private static final StreamCodec<RegistryFriendlyByteBuf, List<PartyRow>> ROWS =
        PartyRow.STREAM_CODEC.<RegistryFriendlyByteBuf>cast().apply(ByteBufCodecs.list(MAX_ROWS));
    private static final StreamCodec<RegistryFriendlyByteBuf, Optional<Component>> NOTE =
        ByteBufCodecs.optional(ComponentSerialization.STREAM_CODEC);

    public static PartyPromptPacket closed(int session) {
        return new PartyPromptPacket(session, false, false, PartySave.Button.SAVE_ALL, List.of(), Optional.empty());
    }

    public static final Type<PartyPromptPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_prompt"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PartyPromptPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeVarInt(p.session);
            buf.writeBoolean(p.open);
            buf.writeBoolean(p.night);
            buf.writeEnum(p.button);
            ROWS.encode(buf, p.rows);
            NOTE.encode(buf, p.note);
        },
        buf -> new PartyPromptPacket(buf.readVarInt(), buf.readBoolean(), buf.readBoolean(), buf.readEnum(PartySave.Button.class),
            ROWS.decode(buf), NOTE.decode(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound: only runs on the physical client. */
    public static void handle(PartyPromptPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> PartyPromptClient.on(packet));
    }
}
