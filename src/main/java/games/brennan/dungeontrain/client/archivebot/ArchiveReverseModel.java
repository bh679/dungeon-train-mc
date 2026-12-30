package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeonperks.perks.PerkTree;
import games.brennan.dungeontrain.archivebot.archive.ArchiveReversals;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the Reverse One Point menu shows: each perk's level once the reversals already booked are made, and
 * which of them can't lose their last level because another perk needs them. Built when either changes, since
 * finding out who needs whom walks the whole tree.
 *
 * @param unlocks  the player's unlock levels now
 * @param booked   reversals booked already
 * @param perks    perks with a level left, in the tree's order, class by class
 * @param levels   those levels
 * @param neededBy for a perk that can't be reversed, the perk that needs it
 */
record ArchiveReverseModel(Map<String, Integer> unlocks, List<String> booked, List<PerkTree.Perk> perks,
                           Map<String, Integer> levels, Map<String, PerkTree.Perk> neededBy) {

    static ArchiveReverseModel of(PerkTree tree, Map<String, Integer> unlocks, List<String> booked) {
        Map<String, Integer> levels = ArchiveReversals.apply(tree, unlocks, booked).levels();
        List<PerkTree.Perk> perks = tree.classes().stream().flatMap(cls -> tree.perksOf(cls.id()).stream())
            .filter(p -> levels.getOrDefault(p.id(), 0) > 0).toList();
        Map<String, PerkTree.Perk> needed = new HashMap<>();
        for (PerkTree.Perk p : perks) {
            ArchiveReversals.neededBy(tree, levels, p.id()).ifPresent(by -> needed.put(p.id(), by));
        }
        return new ArchiveReverseModel(Map.copyOf(unlocks), List.copyOf(booked), perks, levels, Map.copyOf(needed));
    }

    boolean isFor(Map<String, Integer> nowUnlocked, List<String> nowBooked) {
        return unlocks.equals(nowUnlocked) && booked.equals(nowBooked);
    }

    int level(String id) {
        return levels.getOrDefault(id, 0);
    }

    boolean free(String id) {
        return level(id) > 0 && !neededBy.containsKey(id);
    }

    /** The perk {@code id} if it still has a level, else the first one that can be reversed, else the first; null with none. */
    PerkTree.Perk pick(String id) {
        PerkTree.Perk first = null;
        for (PerkTree.Perk p : perks) {
            if (p.id().equals(id)) return p;
            if (first == null || (!free(first.id()) && free(p.id()))) first = p;
        }
        return first;
    }
}
