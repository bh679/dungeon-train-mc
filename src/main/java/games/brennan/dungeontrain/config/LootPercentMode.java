package games.brennan.dungeontrain.config;

/**
 * What the loot (C) menu's % cell shows on each row ({@link ClientDisplayConfig#getLootPercentMode()}).
 * Clicking the cell steps to {@link #next()}: tier, all, hide, tier.
 */
public enum LootPercentMode {
    /** The chance the row's own tier gives its item at least once, tagged {@code t1} / {@code t2} on a vault. */
    TIER,
    /** The chance the whole container, both of a vault's tiers, gives the item at least once. */
    ALL,
    /** A dot: the cell shrinks out of the way but stays clickable. */
    HIDE;

    public LootPercentMode next() {
        return values()[(ordinal() + 1) % values().length];
    }
}
