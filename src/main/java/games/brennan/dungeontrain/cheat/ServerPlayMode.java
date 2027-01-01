package games.brennan.dungeontrain.cheat;

/** What a dedicated server is set to ({@code playMode} in {@code dungeontrain-multiplayer-server.toml}). */
public enum ServerPlayMode {
    /** Runs count: whoever would go into Free Play is warned, kicked, and in the end banned. */
    LIVE,
    /** Everyone on the server is in Free Play: nothing is asked, nobody is kicked. */
    FREE_PLAY
}
