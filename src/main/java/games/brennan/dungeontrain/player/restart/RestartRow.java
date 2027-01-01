package games.brennan.dungeontrain.player.restart;

import games.brennan.dungeontrain.nap.party.PartyRow.Answer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

/**
 * One player in the list a party that has died sees ({@link PartyRestart}).
 *
 * @param self    the host's own row
 * @param seconds what is left of their time to answer, when {@code answer} is {@link Answer#ASKED}
 */
public record RestartRow(UUID id, String name, boolean self, State state, Answer answer, int seconds) {

    public enum State {
        /** Back from their death and waiting. */
        READY,
        IN_ROOM,
        ON_DEATH_SCREEN
    }

    public boolean ready() {
        return state == State.READY;
    }

    public static final StreamCodec<FriendlyByteBuf, RestartRow> STREAM_CODEC = StreamCodec.of(
        (buf, r) -> {
            buf.writeUUID(r.id);
            PartyLife.writeName(buf, r.name);
            buf.writeBoolean(r.self);
            buf.writeEnum(r.state);
            buf.writeEnum(r.answer);
            buf.writeVarInt(r.seconds);
        },
        buf -> new RestartRow(buf.readUUID(), buf.readUtf(PartyLife.MAX_NAME), buf.readBoolean(),
            buf.readEnum(State.class), buf.readEnum(Answer.class), buf.readVarInt()));
}
