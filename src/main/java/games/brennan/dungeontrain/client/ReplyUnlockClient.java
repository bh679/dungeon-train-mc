package games.brennan.dungeontrain.client;

/**
 * Client copy of {@link games.brennan.dungeontrain.narrative.reply.ReplyUnlock}: has this player written
 * a book in any life? Until the server says so, the Reply button does not exist. Advisory only: the
 * server refuses a locked reply regardless.
 */
public final class ReplyUnlockClient {

    private static volatile boolean unlocked;

    private ReplyUnlockClient() {}

    public static void set(boolean value) {
        unlocked = value;
    }

    public static boolean isUnlocked() {
        return unlocked;
    }
}
