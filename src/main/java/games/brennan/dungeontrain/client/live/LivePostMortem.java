package games.brennan.dungeontrain.client.live;

import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * A stream that carries on after its streamer died, through the death screens ("post mortem").
 *
 * <p>The server still burns the Live Eye at death and says {@code STOP_DIED}; a client that is already
 * broadcasting keeps going on the same relay claim instead of stopping. It ends on the End Stream
 * button ({@link LiveRecOverlay}), on leaving the world, on a respawn, when a viewer takes the
 * stream over (the relay cuts this one off), or when no Dungeon Train death screen shows up at all
 * (a Train Builder world or another server keeps vanilla's).</p>
 *
 * <p>Render-thread state, held by {@link LiveStreamController}; the decisions are pure so they can be tested.</p>
 */
final class LivePostMortem {

    /** How long after death a Dungeon Train death screen has to show up before the stream ends as before. */
    static final int SCREEN_GRACE_TICKS = 40;

    private static final String RECAP_SCREEN = "games.brennan.dungeontrain.client.NarrativeDeathScreen";

    /** The death screens, by class name (no compile-time link back into client/). */
    static final Set<String> DEATH_SCREENS = Set.of(
        "games.brennan.dungeontrain.client.DeathMomentScreen",
        RECAP_SCREEN);

    private static final String PERKS_SCREEN = "games.brennan.dungeonperks.client.perks.PerksScreen";

    private boolean active;
    private int ticks;
    private boolean sawDeathScreen;
    private boolean sawDead;

    boolean active() {
        return active;
    }

    void begin() {
        active = true;
        ticks = 0;
        sawDeathScreen = false;
        sawDead = false;
    }

    void clear() {
        active = false;
    }

    /**
     * One client tick while active. True when the stream should end: no death screen came up in
     * time, or the player is alive again after having been seen dead (a server respawn).
     */
    boolean tick(@Nullable Class<?> screen, boolean playerDead, boolean playerAlive) {
        if (!active) return false;
        ticks++;
        if (playerDead) sawDead = true;
        if (screen != null && isDeathScreen(screen.getName())) sawDeathScreen = true;
        return shouldEnd(ticks, sawDeathScreen, sawDead, playerAlive);
    }

    static boolean shouldEnd(int ticksSinceDeath, boolean sawDeathScreen, boolean sawDead, boolean playerAlive) {
        if (!sawDeathScreen && ticksSinceDeath >= SCREEN_GRACE_TICKS) return true;
        return sawDead && playerAlive;
    }

    /**
     * A screen a post-mortem stream shows even with Show GUI to viewers off: the death screens, and the
     * perks menu that opens between the moment and the recap. Not in {@link #DEATH_SCREENS}, which also
     * puts the stream's chat on the page ({@link LiveDeathChat}).
     */
    static boolean alwaysShown(@Nullable String className) {
        return isDeathScreen(className) || PERKS_SCREEN.equals(className);
    }

    /** Pages with a title and an exit along the top, which the stream's HUD must not cover. */
    static boolean hasTopRow(@Nullable String className) {
        return PERKS_SCREEN.equals(className) || RECAP_SCREEN.equals(className);
    }

    static boolean isDeathScreen(@Nullable String className) {
        return className != null && DEATH_SCREENS.contains(className);
    }
}
