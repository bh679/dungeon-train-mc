package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.function.Predicate;

/**
 * Which shared-carriage pool a world draws from and contributes to: {@link #FREE_PLAY} or
 * {@link #NORMAL}. The relay keeps the two apart, so a build made in a Free Play session can never
 * turn up as content in a legitimate run, or the reverse.
 *
 * <p>A world is Free Play if <b>any</b> player in it is running cheated
 * ({@link RunIntegrity#isCheated}) — creative/spectator, a known cheat mod, deviated Adventure Item
 * Stats settings, or a non-allowlisted command. "Any" rather than "the host" is the only reading
 * under which a Free Play player can never edit a normal-pool build: the world simply never holds
 * one. It is deliberately the conservative direction — a world is easy to taint and, because the
 * per-player mark is sticky, it does not untaint.</p>
 *
 * <p>Note this is evaluated live rather than cached: a player can flip mid-session by switching to
 * creative, and {@code SharedCarriageEvents} watches for exactly that.</p>
 *
 * <p><b>Sticky per world.</b> Once a Free Play player has been seen in a world, the world stays Free
 * Play for good ({@link DungeonTrainWorldData#carriagePoolFreePlay}), even after they leave: whatever
 * they left behind (items in chests, blocks they placed) must never reach a live run. Every upload
 * also tells the relay which pool it comes from, and the relay moves a live carriage a Free Play
 * upload touches into the Free Play pool.</p>
 */
public final class SharedCarriageMode {

    /** Pool identifiers as the relay stores them. */
    public static final String NORMAL = "normal";
    public static final String FREE_PLAY = "freeplay";

    /**
     * The pool this server's world was in the last time it was asked (every flush tick), which every
     * upload of a held build tells the relay. Uploads run off the build, not a level, so they read this
     * instead of asking again; one server per game process.
     */
    private static volatile String uploadMode = NORMAL;

    private SharedCarriageMode() {}

    /** The pool uploads say they come from: the world's pool as of the latest {@link #current} call. */
    public static String uploadMode() {
        return uploadMode;
    }

    /** Back to {@link #NORMAL} when the server stops, so the next world starts from its own answer. */
    public static void resetUploadMode() {
        uploadMode = NORMAL;
    }

    /**
     * The pool {@code level} belongs to right now. An empty, never-tainted world is {@link #NORMAL}. Marks
     * the world tainted (saved) the first time it finds a Free Play player. Server thread.
     */
    public static String current(ServerLevel level) {
        if (level == null) return NORMAL;
        DungeonTrainWorldData data = worldData(level);
        boolean tainted = data != null && data.carriagePoolFreePlay();
        String mode = sticky(tainted, of(level.players(), RunIntegrity::isOffRecord));
        if (!tainted && FREE_PLAY.equals(mode) && data != null) data.markCarriagePoolFreePlay();
        uploadMode = mode;
        return mode;
    }

    /** A world that was ever Free Play stays Free Play; otherwise the live answer. */
    static String sticky(boolean everFreePlay, String live) {
        return everFreePlay ? FREE_PLAY : live;
    }

    /** The world's saved data, held on the overworld whichever dimension asks. Null without a server. */
    private static DungeonTrainWorldData worldData(ServerLevel level) {
        MinecraftServer server = level.getServer();
        ServerLevel overworld = server == null ? null : server.overworld();
        return overworld == null ? null : DungeonTrainWorldData.get(overworld);
    }

    /**
     * The rule itself, over any list and any "is this one cheated" predicate. Generic so it can be
     * exercised without a server — constructing a real {@link ServerPlayer} needs one, and the rule
     * never looks inside a player anyway.
     */
    public static <T> String of(List<T> players, Predicate<T> cheated) {
        if (players == null || players.isEmpty()) return NORMAL;
        for (T p : players) {
            if (p != null && cheated.test(p)) return FREE_PLAY;
        }
        return NORMAL;
    }
}
