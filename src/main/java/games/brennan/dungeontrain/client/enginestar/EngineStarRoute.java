package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.PerkTree;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The way to a perk from what is already walked: the fewest lines from {@code target} back to the Engine
 * or a perk holding points, over lines between drawn stars (either way round, solid before dashed when
 * both are as short). Hovering a star draws these as if they were active, so the player sees what
 * activating it would light up. Pure.
 */
public final class EngineStarRoute {

    private EngineStarRoute() {}

    /** The lines on the way to {@code target}, or none when it is already walked or can't be reached. */
    public static Set<PerkTree.Link> to(PerkTree tree, String target, Predicate<String> active, Predicate<String> drawn) {
        if (target == null || active.test(target)) return Set.of();
        Map<String, PerkTree.Link> via = new HashMap<>();
        Deque<String> queue = new ArrayDeque<>();
        queue.add(target);
        via.put(target, null);
        String reached = null;
        while (!queue.isEmpty() && reached == null) {
            String at = queue.poll();
            for (PerkTree.LinkKind kind : PerkTree.LinkKind.values()) {
                for (PerkTree.Link l : tree.linksOf(at)) {
                    if (l.kind() != kind) continue;
                    String next = l.other(at);
                    if (via.containsKey(next) || !drawn.test(next)) continue;
                    via.put(next, l);
                    if (active.test(next)) {
                        reached = next;
                        break;
                    }
                    queue.add(next);
                }
                if (reached != null) break;
            }
        }
        if (reached == null) return Set.of();
        Set<PerkTree.Link> out = new LinkedHashSet<>();
        for (String at = reached; via.get(at) != null; at = via.get(at).other(at)) out.add(via.get(at));
        return out;
    }
}
