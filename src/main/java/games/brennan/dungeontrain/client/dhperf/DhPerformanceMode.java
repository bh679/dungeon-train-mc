package games.brennan.dungeontrain.client.dhperf;

/**
 * The player's choice for how Dungeon Train treats <b>Distant Horizons</b> when the game runs slow
 * (Options, Dungeon Train, Performance).
 */
public enum DhPerformanceMode {
    /** Guess from the hardware at world load, then follow measured frame rate and tick rate. */
    AUTO,
    /** Never change Distant Horizons for performance. */
    ON,
    /** No distant drawing and no distant terrain building while a world is open. */
    OFF;

    /** The value after this one in the options row, wrapping. */
    public DhPerformanceMode next() {
        DhPerformanceMode[] all = values();
        return all[(ordinal() + 1) % all.length];
    }
}
