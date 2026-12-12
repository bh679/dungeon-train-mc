package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.PerkTree;

import java.util.Set;

/** Which names an Engine Star's cluster shows this frame: its class names and its stars' names. */
final class EngineStarLabels {

    private EngineStarLabels() {}

    /**
     * Which class names hang in the cluster: every shown class's while nothing is selected; only the kept
     * class's own while a class is kept (click it again to let go); none while a star is kept.
     */
    static Set<String> labelledClasses(Set<String> titled, EngineStarClient.Target keptStar,
                                       EngineStarClient.ClassTarget keptClass) {
        if (keptStar != null) return Set.of();
        if (keptClass != null) return titled.contains(keptClass.classId()) ? Set.of(keptClass.classId()) : Set.of();
        return titled;
    }

    /** The stars that show their names: the looked-at one, the kept one, and every shown star of a kept class. */
    static Set<String> namedStars(EngineStarScene s, PerkTree tree, Set<String> shown) {
        Set<String> out = new java.util.HashSet<>();
        EngineStarClient.Target hovered = EngineStarClient.hovered(), selected = EngineStarClient.selected();
        if (hovered != null && hovered.block().equals(s.block())) out.add(hovered.perkId());
        if (selected != null && selected.block().equals(s.block())) out.add(selected.perkId());
        EngineStarClient.ClassTarget keptClass = EngineStarClient.selectedClass();
        if (keptClass != null && keptClass.block().equals(s.block())) {
            for (PerkTree.Perk p : tree.perksOf(keptClass.classId())) if (shown.contains(p.id())) out.add(p.id());
        }
        return out;
    }
}
