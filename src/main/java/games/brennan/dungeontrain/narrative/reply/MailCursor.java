package games.brennan.dungeontrain.narrative.reply;

import java.util.Collection;

/**
 * The {@code afterId} cursor a mail poll sends: the relay may skip every letter up to it. It only moves
 * past letters the player already has for good, and never past one they still might be offered, so a
 * heavy reader's mail is paged forward instead of the same already-held page coming back forever.
 */
public final class MailCursor {

    private MailCursor() {}

    /**
     * @param current  the cursor so far
     * @param seenTo   every letter of the player's up to this id has been seen
     * @param stillDue ids of seen letters the player does not have for good (waiting, travelling)
     */
    public static int advance(int current, int seenTo, Collection<Integer> stillDue) {
        int limit = seenTo;
        for (Integer id : stillDue) {
            if (id != null && id > 0 && id - 1 < limit) limit = id - 1;
        }
        return Math.max(current, limit);
    }
}
