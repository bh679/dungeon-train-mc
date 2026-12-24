package games.brennan.dungeontrain.trainperks;

/**
 * Dungeon Train's launch switch for perks. They launched on 2026-12-21 and this build says so
 * ({@link #LAUNCHED}): perks are on whatever the relay says, so a first start offline has them too. Builds
 * from before the flag flipped waited for the relay to say their version has them ({@link PerksLiveFetcher}),
 * and a perks tester could have them sooner in their own worlds ({@link EarlyPerks}); that code is unused now.
 *
 * <p>A world keeps the answer it started with ({@link #latch}): perk saves load as players log in, so
 * perks coming on half-way through a session would miss them.</p>
 */
public final class PerksLaunch {

    /** Perks are live in this build whatever the relay says. True since the launch. */
    public static final boolean LAUNCHED = true;

    /** The answer the server running in this game started with; null while none runs. */
    private static volatile Boolean latched;

    /** This client is in a world another machine runs, whose own answer counts. */
    private static volatile boolean inRemoteWorld;

    private PerksLaunch() {}

    /** Are perks live: in the world this game runs, else (menus, someone else's server) for this version? */
    public static boolean live() {
        if (LAUNCHED) return true;
        Boolean world = latched;
        return world != null ? world : PerksLiveAnswer.isYes() || (!inRemoteWorld && EarlyPerks.isLocalPlayerIn());
    }

    /**
     * {@link #live} for the perks gate, which adds what the server told this client. On someone else's server that
     * is the only answer, so this one stays out of it, launched build or not.
     */
    public static boolean launchedHere() {
        Boolean world = latched;
        if (world != null) return world;
        if (inRemoteWorld) return false;
        return LAUNCHED || PerksLiveAnswer.isYes() || EarlyPerks.isLocalPlayerIn();
    }

    /** Have perks launched for this version? Says nothing of a tester who has them early. */
    public static boolean released() {
        return LAUNCHED || PerksLiveAnswer.isYes();
    }

    /** A server is starting in this game: fix the answer for as long as it runs. {@code early}: its owner has perks early. */
    static void latch(boolean early) {
        latched = released() || early;
    }

    /** That server has stopped. */
    static void unlatch() {
        latched = null;
    }

    /** The client joined or left a world; {@code remote} when another machine runs it. */
    public static void setInRemoteWorld(boolean remote) {
        inRemoteWorld = remote;
    }
}
