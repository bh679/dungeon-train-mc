package games.brennan.dungeontrain.client.archivebot;

/**
 * Client entry points for the Archive Bot's archive screen. A seam: the archive UI fills these in;
 * until then the bot behaves (stops, faces the player) but no screen opens.
 */
public final class ArchiveBotScreens {

    private ArchiveBotScreens() {}

    /** Open the archive on the bot {@code entityId}. Called on the client thread. */
    public static void open(int entityId) {
        // Filled in by the archive UI.
    }

    /** Close the archive if it is open on the bot {@code entityId}. Called on the client thread. */
    public static void close(int entityId) {
        // Filled in by the archive UI.
    }
}
