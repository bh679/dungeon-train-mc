package games.brennan.dungeontrain.trainperks;

/**
 * Dungeon Train's launch switch for perks. They are on for everyone once this build says so
 * ({@link #LAUNCHED}) or once the relay says this version has them ({@link PerksLiveFetcher}), so a
 * version already installed can switch over on launch day without an update. A perks tester can have them
 * sooner in their own worlds ({@link EarlyPerks}).
 *
 * <p>A world keeps the answer it started with ({@link #latch}): perk saves load as players log in, so
 * perks coming on half-way through a session would miss them.</p>
 */
public final class PerksLaunch {

    /** Perks are live in this build whatever the relay says. False until the launch. */
    public static final boolean LAUNCHED = false;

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
     * is the only answer, so this one stays out of it.
     */
    public static boolean launchedHere() {
        if (LAUNCHED) return true;
        Boolean world = latched;
        if (world != null) return world;
        return !inRemoteWorld && (PerksLiveAnswer.isYes() || EarlyPerks.isLocalPlayerIn());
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
