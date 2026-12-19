package games.brennan.dungeontrain.narrative;

/**
 * When a life's welcome strike carries the perk book ({@link StartingBookContext#PERKS}).
 *
 * <p>From the first life a player starts with an unlocked perk, it is the only welcome book they get,
 * every life, until they have read it or eaten {@link #APPLES_ENOUGH} Cosmic Apples, whichever comes
 * first. From then on it is one more book in the random welcome pool. A player without perks (switched
 * off, or none unlocked) never sees it.</p>
 *
 * <p>Pure: no registry, server or IO. Progress lives in {@link PlayerPlayedMarker#perkBookProgress}.</p>
 */
public final class PerkWelcomeBook {

    /** Cosmic Apples eaten, over every life, after which the player no longer needs the book. */
    public static final int APPLES_ENOUGH = 10;

    /** What the perk book does for a player's next welcome strike. */
    public enum Delivery {
        /** Not in the running at all. */
        NEVER,
        /** It is the book. */
        ALWAYS,
        /** One more book in the random welcome pool. */
        RANDOM
    }

    /** One player's progress, kept across worlds. */
    public record Progress(boolean read, int applesEaten) {

        public static final Progress NONE = new Progress(false, 0);

        public Progress {
            applesEaten = Math.clamp(applesEaten, 0, APPLES_ENOUGH);
        }

        public Progress withRead() {
            return new Progress(true, applesEaten);
        }

        /** {@code more} apples on top, counted only as far as {@link #APPLES_ENOUGH}. */
        public Progress withApples(int more) {
            return new Progress(read, applesEaten + Math.clamp(more, 0, APPLES_ENOUGH));
        }

        public boolean done() {
            return read || applesEaten >= APPLES_ENOUGH;
        }
    }

    private PerkWelcomeBook() {}

    public static Delivery delivery(boolean perksOn, boolean anyPerkUnlocked, Progress progress) {
        if (!perksOn || !anyPerkUnlocked) return Delivery.NEVER;
        return progress.done() ? Delivery.RANDOM : Delivery.ALWAYS;
    }
}
