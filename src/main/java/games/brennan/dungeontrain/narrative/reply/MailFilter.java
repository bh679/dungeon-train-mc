package games.brennan.dungeontrain.narrative.reply;

import games.brennan.dungeontrain.narrative.SharedBookPool.PoolBook;

/**
 * The content filters a reply letter must pass to reach a player's mailbox: the same two that guard
 * community books and replies in loot ({@link ReplyLoot#pick}). A kid-mode player gets only kid-safe
 * letters; a player who asked not to see political content gets none the relay tagged political.
 */
public final class MailFilter {

    private MailFilter() {}

    /** Whether {@code book} may be delivered to a player with these settings. */
    public static boolean allowed(PoolBook book, boolean kidMode, boolean politicalFilter) {
        if (book == null) return false;
        if (kidMode && !book.kidSafe()) return false;
        return !(politicalFilter && book.political());
    }
}
