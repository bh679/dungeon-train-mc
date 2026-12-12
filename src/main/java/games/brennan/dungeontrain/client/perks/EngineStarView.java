package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkTree;
import net.minecraft.Util;
import net.minecraft.world.entity.player.Player;

import java.util.HashSet;
import java.util.Set;

/**
 * Which perks the Engine Star draws: the Perks menu's own rules ({@link ClassVisibility}, the classes the
 * player hid in {@link ClassChoiceStore}), outside the death screen, so an unrevealed class and a perk not
 * yet unlocked never show.
 * The class choice comes from {@link ClassChoiceStore}'s in-memory copy, never the disk: this runs every frame.
 */
public final class EngineStarView {

    private EngineStarView() {}

    public static ClassVisibility visibility(Player player, PerkTree tree, PerkMenuSnapshot snap) {
        return new ClassVisibility(tree, hiddenClasses(player, tree, snap), null, snap.unlocks(), snap.active(), 0)
            .activating()
            .showing(PathDenial.pathNow(Util.getMillis()));
    }

    private static Set<String> hiddenClasses(Player player, PerkTree tree, PerkMenuSnapshot snap) {
        // as the menu: never chosen, or nothing unlocked yet, means every class hidden; so does a choice
        // still being read at login (a frame or two)
        if (snap.unlocks().isEmpty()) return allClasses(tree);
        return ClassChoiceStore.peek(player.getUUID()).hidden().orElseGet(() -> allClasses(tree));
    }

    /** Every live class of the last tree seen: worked out once per tree, not per frame. */
    private static volatile AllClasses allOf;

    private record AllClasses(PerkTree tree, Set<String> ids) {}

    private static Set<String> allClasses(PerkTree tree) {
        AllClasses cached = allOf;
        if (cached != null && cached.tree() == tree) return cached.ids();
        Set<String> ids = computeAllClasses(tree);
        allOf = new AllClasses(tree, ids);
        return ids;
    }

    private static Set<String> computeAllClasses(PerkTree tree) {
        Set<String> all = new HashSet<>();
        ClassVisibility.liveClasses(tree).forEach(c -> all.add(c.id()));
        return Set.copyOf(all);
    }
}
