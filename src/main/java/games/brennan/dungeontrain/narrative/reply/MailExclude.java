package games.brennan.dungeontrain.narrative.reply;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The {@code exclude} list a mail fetch sends: only this player's own mail ids, never their whole read
 * history. Held ids come first, then the other letters they already have (read, filtered out, or already
 * cached), each run oldest first: the relay scans a writer's mail from the oldest id, so the oldest are the
 * ones that must not be cut by {@link #MAX}.
 */
public final class MailExclude {

    /** The relay reads at most this many. */
    public static final int MAX = 2000;

    private MailExclude() {}

    public static List<Integer> build(Collection<Integer> held, Collection<Integer> alsoHad, int max) {
        Set<Integer> out = new LinkedHashSet<>();
        addSorted(out, held, max);
        addSorted(out, alsoHad, max);
        return new ArrayList<>(out);
    }

    private static void addSorted(Set<Integer> out, Collection<Integer> ids, int max) {
        if (ids == null) return;
        for (Integer id : new TreeSet<>(ids.stream().filter(i -> i != null && i > 0).toList())) {
            if (out.size() >= max) return;
            out.add(id);
        }
    }
}
