package games.brennan.dungeontrain.nap.party;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

/**
 * One player in the host's list, as the server sees them and as the screen shows them.
 *
 * @param self       the host's own row
 * @param seconds    what is left of their time to answer, when {@code answer} is {@link Answer#ASKED}
 */
public record PartyRow(UUID id, String name, boolean self, State state, Place place, Answer answer, int seconds) {

    /** Whether a player's run would be saved if the host saved now, and why not. */
    public enum State {
        /** On solid ground with nothing hostile near. */
        SAFE(true),
        /** At a bed, Respawn Anchor or Respawn Obelisk. */
        AT_SPOT(true),
        MOBS(false),
        IN_AIR(false),
        /** Still connecting. */
        JOINING(false),
        /** Has no life to save: nothing about them holds a save up. */
        DEAD(true);

        private final boolean ready;

        State(boolean ready) {
            this.ready = ready;
        }

        public boolean ready() {
            return ready;
        }
    }

    /** What a player rests at where they are now. */
    public enum Place { BED, ANCHOR, OBELISK }

    /** What a player who isn't ready has been asked and said. */
    public enum Answer { NONE, SLEEP_ASKED, ASKED, YES, NO }

    static final int MAX_NAME = 64;

    public static final StreamCodec<FriendlyByteBuf, PartyRow> STREAM_CODEC = StreamCodec.of(
        (buf, r) -> {
            buf.writeUUID(r.id);
            buf.writeUtf(r.name.length() > MAX_NAME ? r.name.substring(0, MAX_NAME) : r.name, MAX_NAME);
            buf.writeBoolean(r.self);
            buf.writeEnum(r.state);
            buf.writeEnum(r.place);
            buf.writeEnum(r.answer);
            buf.writeVarInt(r.seconds);
        },
        buf -> new PartyRow(buf.readUUID(), buf.readUtf(MAX_NAME), buf.readBoolean(), buf.readEnum(State.class),
            buf.readEnum(Place.class), buf.readEnum(Answer.class), buf.readVarInt()));
}
