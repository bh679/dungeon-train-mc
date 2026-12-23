package games.brennan.dungeontrain.config;

/**
 * What the loading screen's story line shows ({@link ClientDisplayConfig#getLoadingChangelogMode()}).
 * Read by {@code client.loadingnews.LoadingChangelog}.
 */
public enum LoadingChangelogMode {
    /** The usual stories until every one has been shown twice, then the same as {@link #ON}. */
    DEFAULT,
    /** The usual stories. */
    OFF,
    /** The changes since the version last played on this computer, each once, then the stories again. */
    ON,
    /** The changelog on every loading screen, looping; never the stories. */
    ONLY;

    /** What this setting means right now: {@link #DEFAULT} becomes {@link #ON} or {@link #OFF}. */
    public LoadingChangelogMode resolve(boolean storiesReadTwice) {
        if (this != DEFAULT) return this;
        return storiesReadTwice ? ON : OFF;
    }

    /**
     * The setting after the one-time move to {@link #DEFAULT}. {@link #OFF} used to be the default and
     * was written to every config file, so an {@code OFF} saved before the move isn't a choice.
     */
    public LoadingChangelogMode movedToDefault(boolean alreadyMoved) {
        return this == OFF && !alreadyMoved ? DEFAULT : this;
    }
}
