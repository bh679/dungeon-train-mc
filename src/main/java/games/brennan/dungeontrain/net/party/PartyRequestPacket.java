package games.brennan.dungeontrain.net.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.nap.party.PartyRequestClient;
import games.brennan.dungeontrain.nap.party.PartyRow;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server to client: what the host is asking this guest, or that it is over. {@code seconds} is the time left to
 * answer, counted down by the client; {@code who} the player who said no. */
public record PartyRequestPacket(Kind kind, String hostName, PartyRow.Place place, int seconds, String who) implements CustomPacketPayload {

    public enum Kind {
        /** Get to a bed. */
        SLEEP,
        /** Let the host save without you? */
        ASK,
        SAID_YES,
        SAID_NO,
        NOW_SAFE,
        /** Someone else said no. */
        SOMEONE_SAID_NO,
        CANCELLED,
        STAYED_AWAKE
    }

    public static final Type<PartyRequestPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_request"));

    public static final StreamCodec<FriendlyByteBuf, PartyRequestPacket> STREAM_CODEC = StreamCodec.of(
        (buf, p) -> {
            buf.writeEnum(p.kind);
            buf.writeUtf(p.hostName, 64);
            buf.writeEnum(p.place);
            buf.writeVarInt(p.seconds);
            buf.writeUtf(p.who, 64);
        },
        buf -> new PartyRequestPacket(buf.readEnum(Kind.class), buf.readUtf(64), buf.readEnum(PartyRow.Place.class),
            buf.readVarInt(), buf.readUtf(64)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client-bound: only runs on the physical client. */
    public static void handle(PartyRequestPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> PartyRequestClient.on(packet));
    }
}
