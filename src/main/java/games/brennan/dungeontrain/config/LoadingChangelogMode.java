package games.brennan.dungeontrain.config;

/**
 * What the loading screen's story line shows ({@link ClientDisplayConfig#getLoadingChangelogMode()}).
 * Read by {@code client.loadingnews.LoadingChangelog}.
 */
public enum LoadingChangelogMode {
    /** The usual stories. */
    OFF,
    /** The changes since the version last played on this computer, each once, then the stories again. */
    ON,
    /** The changelog on every loading screen, looping; never the stories. */
    ONLY
}
