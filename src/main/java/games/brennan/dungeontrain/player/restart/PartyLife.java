package games.brennan.dungeontrain.player.restart;

import net.minecraft.network.FriendlyByteBuf;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Someone other than the host whose run in this world is not over: what the host is warned about before
 * the world closes ({@link PartyLives}).
 */
public record PartyLife(UUID id, String name, State state) {

    public enum State {
        /** Online and living. */
        ALIVE,
        /** Left, and their body still stands on the train. */
        BODY,
        /** Left longer ago, with a life to come back to. */
        AWAY
    }

    /**
     * What is known about one player. The saved half only matters for someone offline.
     *
     * @param living     online and alive, by {@code DeadSpectators#isLiving}
     * @param bodyStands their left body is loaded and alive
     * @param bodyKilled their left body was killed: they still owe that death
     * @param keptRun    a run of theirs is kept with this world, or waits in their own game for it
     * @param savedAlive the saved player has health and is not watching after a death
     */
    public record Seen(boolean online, boolean living, boolean bodyStands, boolean bodyKilled, boolean keptRun,
                       boolean savedAlive) {}

    /** Pure: how a player counts, or null when their run is over. */
    @Nullable
    public static State of(Seen seen) {
        if (seen.online()) return seen.living() ? State.ALIVE : null;
        if (seen.bodyStands()) return State.BODY;
        if (seen.keptRun()) return State.AWAY;
        return seen.savedAlive() && !seen.bodyKilled() ? State.AWAY : null;
    }

    static final int MAX_NAME = 64;

    static void writeName(FriendlyByteBuf buf, String name) {
        buf.writeUtf(name.length() > MAX_NAME ? name.substring(0, MAX_NAME) : name, MAX_NAME);
    }
}
