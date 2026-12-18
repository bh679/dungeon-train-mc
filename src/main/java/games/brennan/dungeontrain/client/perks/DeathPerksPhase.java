package games.brennan.dungeontrain.client.perks;

import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.function.Supplier;

/**
 * Where the perks menu stands when it opens on death, ahead of the death recap. The menu builds up one
 * layer at a time ({@link MenuReveal}); the perks that held points this life light up in their own
 * layer, still holding the points they had at death. Once everything is up their rings empty over
 * {@link #DRAIN_MS}, leaving the tree as the next life starts it. The menu is unlocking only.
 *
 * <p>The menu takes no input until the build-up is done; a click, Enter or Space during it brings
 * everything up at once, except the first time the story plays on this computer
 * ({@link games.brennan.dungeontrain.client.perks.host.PerksClientHost#deathStory}), which can't be cut short.
 * A player who has never unlocked a perk gets the guided first time ({@link MenuReveal}): input as soon
 * as the tree is there, and the classes list waits for their first unlock. The points shown are the
 * ones held at death, frozen when the screen opens; unlocks are read live, so ones made in the menu
 * show at once.</p>
 */
@OnlyIn(Dist.CLIENT)
final class DeathPerksPhase {

    /** The rings empty over this long once the menu is up. */
    static final long DRAIN_MS = 1000;

    private final PerkMenuSnapshot carried;
    private final Supplier<Screen> next;
    private final MenuReveal reveal;
    private final DeathStory story;
    /** The story has never played to its end on this computer: no press may cut it short. */
    private final boolean skipLocked;
    /** Remembers that the story has played to its end; run once. */
    private final Runnable markSeen;
    private boolean seen;

    /** Skippable, remembering nothing: for tests. */
    DeathPerksPhase(PerkMenuSnapshot atDeath, DeathStory story, Supplier<Screen> next, long openedAt) {
        this(atDeath, story, next, openedAt, false, () -> { });
    }

    DeathPerksPhase(PerkMenuSnapshot atDeath, DeathStory story, Supplier<Screen> next, long openedAt,
                    boolean skipLocked, Runnable markSeen) {
        this.carried = atDeath;
        this.story = story;
        this.next = next;
        this.skipLocked = skipLocked;
        this.markSeen = markSeen;
        // never unlocked a perk: the guided first time
        this.reveal = new MenuReveal(openedAt, story.beats(), atDeath.unlocks().isEmpty());
    }

    /** The lines told as the menu builds up. */
    DeathStory story() {
        return story;
    }

    /** The points held at death, as the screen opened. */
    PerkMenuSnapshot carried() {
        return carried;
    }

    MenuReveal reveal() {
        return reveal;
    }

    /** The menu's controls take input once every layer is up (on the first time, once the tree is there). */
    boolean menuLive(long now) {
        return reveal.live(now);
    }

    /** A click or key during the build-up: bring everything up now, unless the story has never played out. */
    void advance(long now) {
        if (!skipLocked) reveal.skip(now);
    }

    /** Whether a press may cut the story short. */
    boolean skippable() {
        return !skipLocked;
    }

    /**
     * Called every frame: once the story has told its last line ("select a perk"), it counts as seen and
     * the next death's story may be skipped.
     */
    void notePlayed(long now) {
        if (seen || now < reveal.beatStart(MenuReveal.BEAT_SELECT) && !reveal.done(now)) return;
        seen = true;
        markSeen.run();
    }

    /** Share of each ring still filled: full through the build-up, then emptying to 0. */
    double ringsLeft(long now) {
        if (!reveal.done(now)) return 1;
        long t = now - reveal.doneAt();
        return t >= DRAIN_MS ? 0 : 1 - t / (double) DRAIN_MS;
    }

    /** What the sky draws this frame: the live unlocks, the points held at death as they drain, no points to spend. */
    PerkMenuSnapshot view(PerkMenuSnapshot live, long now) {
        return new PerkMenuSnapshot(live.unlocks(), carried.drained(ringsLeft(now)).active(), live.unlockPoints(), 0);
    }

    /** Whether the menu has finished: everything up and the points held at death drained away. */
    boolean finished(long now) {
        return reveal.done(now) && ringsLeft(now) <= 0;
    }

    /** An unlock was made since this menu opened: {@code live} holds more levels than at death. */
    boolean spentHere(PerkMenuSnapshot live) {
        return levels(live) > levels(carried);
    }

    private static int levels(PerkMenuSnapshot s) {
        return s.unlocks().values().stream().mapToInt(Integer::intValue).sum();
    }

    /** The death recap, opened when the player moves on from the menu. */
    Screen next() {
        return next.get();
    }
}
