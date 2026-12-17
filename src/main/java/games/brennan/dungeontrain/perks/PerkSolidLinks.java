package games.brennan.dungeontrain.perks;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which dashed links (chords) have gone solid this life. Perks are taken in the order they were
 * activated: each joins the ones before it over solid links first, and only a chord to a perk still not
 * joined to it by a solid way goes solid. A chord that went solid counts as a solid way from then on and
 * stays solid, even once a solid link reaches the same perk. Pure: the same order always gives the same
 * answer, so nothing beyond the order ({@link PerkState#active()}) is saved.
 */
public final class PerkSolidLinks {

    private PerkSolidLinks() {}

    /** The chords drawn solid, for {@code activeInOrder} perks (the Engine, always active, comes before them all). */
    public static Set<PerkTree.Link> of(PerkTree tree, Collection<String> activeInOrder) {
        Set<PerkTree.Link> solid = new LinkedHashSet<>();
        Map<String, String> group = new HashMap<>(); // each active perk to its group's leader, as a union-find
        group.put(PerkTree.ROOT, PerkTree.ROOT);
        for (String id : activeInOrder) {
            if (group.putIfAbsent(id, id) != null) continue;
            List<PerkTree.Link> chords = new ArrayList<>();
            for (PerkTree.Link l : tree.linksOf(id)) {
                if (!group.containsKey(l.other(id))) continue;
                if (l.kind() == PerkTree.LinkKind.REQ) join(group, id, l.other(id));
                else if (l.touches(PerkTree.ROOT)) chords.add(0, l); // the Engine's chord goes first
                else chords.add(l);
            }
            for (PerkTree.Link l : chords) {
                if (join(group, id, l.other(id))) solid.add(l);
            }
        }
        return Set.copyOf(solid);
    }

    /** Puts {@code a} and {@code b} in one group; false when a solid way already joined them. */
    private static boolean join(Map<String, String> group, String a, String b) {
        String la = leader(group, a), lb = leader(group, b);
        if (la.equals(lb)) return false;
        group.put(la, lb);
        return true;
    }

    private static String leader(Map<String, String> group, String id) {
        String at = id;
        while (!group.get(at).equals(at)) at = group.get(at);
        return at;
    }
}
