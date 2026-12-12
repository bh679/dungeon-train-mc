package games.brennan.dungeontrain.perks;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The perks the Perks effect's tooltip lists: every perk held at rank 1 or more, by class in the tree's
 * order and nearest the Engine first within a class, then any perk outside a class. Long lists are cut
 * at {@link #MAX_LINES} with the rest counted. Plain data, no client classes, so it is unit tested.
 */
public final class PerksEffectLines {

    public static final int MAX_LINES = 12;

    /** One listed perk and its rank. */
    public record Line(PerkTree.Perk perk, int rank) {}

    /** The lines shown, and how many more were left off. */
    public record Listing(List<Line> lines, int more) {}

    private PerksEffectLines() {}

    public static Listing of(PerkTree tree, PerkState state, int maxLines) {
        Set<PerkTree.Perk> ordered = new LinkedHashSet<>();
        for (PerkTree.PerkClass c : tree.classes()) ordered.addAll(tree.perksOf(c.id()));
        ordered.addAll(tree.perks());
        List<Line> held = new ArrayList<>();
        for (PerkTree.Perk p : ordered) {
            if (p.isRoot()) continue;
            int rank = state.rank(p.id());
            if (rank > 0) held.add(new Line(p, rank));
        }
        if (held.size() <= maxLines) return new Listing(List.copyOf(held), 0);
        // one line goes to "and N more"
        int shown = Math.max(0, maxLines - 1);
        return new Listing(List.copyOf(held.subList(0, shown)), held.size() - shown);
    }
}
