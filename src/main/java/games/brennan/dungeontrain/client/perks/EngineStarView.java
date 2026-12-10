package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.client.PerkClientState;
import games.brennan.dungeontrain.perks.PerkTree;
import net.minecraft.Util;
import net.minecraft.world.entity.player.Player;

import java.util.HashSet;
import java.util.Set;

/**
 * Which perks the Engine Star draws: the Perks menu's own rules ({@link ClassVisibility}, the classes the
 * player hid in {@link ClassChoiceStore}), outside the death screen, so an unrevealed class and a perk not
 * yet unlocked never show.
 * The class choice is a file on disk, so it is read at most every {@link #RELOAD_MS}.
 */
public final class EngineStarView {

    static final long RELOAD_MS = 2000;

    private static Set<String> off;
    private static int offRevision = -1;
    private static long offAt;

    private EngineStarView() {}

    public static ClassVisibility visibility(Player player, PerkTree tree, PerkMenuSnapshot snap) {
        return new ClassVisibility(tree, hiddenClasses(player, tree, snap), null, snap.unlocks(), snap.active(), 0)
            .activating()
            .showing(PathDenial.pathNow(Util.getMillis()));
    }

    private static Set<String> hiddenClasses(Player player, PerkTree tree, PerkMenuSnapshot snap) {
        long now = Util.getMillis();
        int revision = PerkClientState.revision();
        if (off == null || revision != offRevision || now - offAt > RELOAD_MS) {
            // as the menu: never chosen, or nothing unlocked yet, means every class hidden
            off = snap.unlocks().isEmpty() ? allClasses(tree) : ClassChoiceStore.load(player.getUUID()).orElseGet(() -> allClasses(tree));
            offRevision = revision;
            offAt = now;
        }
        return off;
    }

    private static Set<String> allClasses(PerkTree tree) {
        Set<String> all = new HashSet<>();
        ClassVisibility.liveClasses(tree).forEach(c -> all.add(c.id()));
        return Set.copyOf(all);
    }
}
