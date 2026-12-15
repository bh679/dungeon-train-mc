package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.client.perks.PathDenial;
import games.brennan.dungeontrain.client.perks.PerkMenuSnapshot;
import games.brennan.dungeontrain.perks.PerkSupport;
import games.brennan.dungeontrain.perks.PerkTree;

/**
 * Whether a click on an Engine Star star can put a point in, before asking the server: the checks the
 * Perks menu makes ({@code PerksScreen#activateAction}). The server judges again; this only saves a
 * round trip and says why on the spot.
 */
public final class EngineStarSpendCheck {

    static final String LOCKED = "gui.dungeontrain.perks.refused.locked";
    static final String FULL = "gui.dungeontrain.perks.refused.full";
    static final String NEEDS_PATH = "gui.dungeontrain.perks.card.needs_active_path";
    static final String NO_ACTIVE = "gui.dungeontrain.perks.refused.no_active";

    private EngineStarSpendCheck() {}

    /** The refusal's lang key, or null when the point can go in. Null for The Engine means nothing to do. */
    public static String refusal(PerkTree tree, PerkMenuSnapshot s, PerkTree.Perk p) {
        int level = s.unlockLevel(p.id());
        if (level <= 0) return LOCKED;
        if (s.points(p.id()) >= level) return FULL;
        PerkSupport.Block block = PerkSupport.activeBlock(tree, p.id(), s::points);
        if (block == PerkSupport.Block.PATH) return NEEDS_PATH;
        if (block == PerkSupport.Block.SUPPORT) return PathDenial.SUPPORT_KEY;
        if (!s.canAffordRank()) return NO_ACTIVE;
        return null;
    }
}
