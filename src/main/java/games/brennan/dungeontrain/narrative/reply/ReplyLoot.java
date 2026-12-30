package games.brennan.dungeontrain.narrative.reply;

import games.brennan.dungeontrain.narrative.SharedBookPool.PoolBook;
import games.brennan.dungeontrain.narrative.SharedBookSelector;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Replies in train loot: when a community book resolves for a player, it is sometimes the next reply in
 * a chain they have been reading. Only replies they have UNLOCKED (read the book just before) are ever
 * candidates, and only per player, so a locked reply never sits in anyone else's window.
 */
public final class ReplyLoot {

    /** Share of community-book pickups that serve an unlocked reply, while one is waiting. */
    static final double REPLY_SHARE = 0.2;

    private ReplyLoot() {}

    public static Optional<PoolBook> pick(UUID player, SharedBookSelector.PlayerContext ctx, long seed) {
        return pick(ReplyCaches.unlocked(player), ctx, seed);
    }

    /** Pure: an unread, unserved, allowed reply from {@code unlocked}, on {@link #REPLY_SHARE} of seeds. */
    static Optional<PoolBook> pick(List<ReplyBooks.ReplyBook> unlocked, SharedBookSelector.PlayerContext ctx,
                                   long seed) {
        if (unlocked.isEmpty()) return Optional.empty();
        List<PoolBook> eligible = new ArrayList<>();
        for (ReplyBooks.ReplyBook r : unlocked) {
            PoolBook b = r.book();
            if (ctx.hasRead().test(b.id()) || ctx.wasServed().test(b.id())) continue;
            if (ctx.named().test(b.id())) continue;
            if (ctx.kidMode() && !b.kidSafe()) continue;
            if (ctx.politicalFilter() && b.political()) continue;
            if (ctx.isOwn().test(b)) continue;
            eligible.add(b);
        }
        if (eligible.isEmpty()) return Optional.empty();
        long mixed = mix(seed);
        if ((mixed >>> 11) * 0x1.0p-53 >= REPLY_SHARE) return Optional.empty();
        // Oldest first: the relay lists a chain in order, so the earliest unlocked reply comes first.
        return Optional.of(eligible.get(0));
    }

    private static long mix(long seed) {
        long z = seed ^ 0x5245504C59L; // "REPLY"
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
