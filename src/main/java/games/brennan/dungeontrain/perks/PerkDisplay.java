package games.brennan.dungeontrain.perks;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

/**
 * Shows the perks when a cosmic apple is eaten, the way the player picked ({@link PerkDisplayMode}),
 * and counts ended lives so {@link PerkDisplayMode#AUTO} can take turns between 3D and sky.
 *
 * <p>Both are kept in the player's perk file ({@link PerkProfileStore}), which outlives DT's
 * world-per-death, so the choice and the turn carry from world to world. A nap continues the life it
 * saves, so only a death counts. Server thread only.</p>
 */
public final class PerkDisplay {

    private static final Logger LOGGER = LogUtils.getLogger();

    private PerkDisplay() {}

    /**
     * Open the view this apple uses. Exactly one runs: the other view's star or carpet is taken away
     * first. The sky is the client's alone, so nothing is placed for it. When perks are off, or the
     * star won't fit, the 2D menu opens. The 3D star also
     * waits for a first unlocked perk; the sky opens without one (just The Engine until then).
     */
    public static void show(ServerPlayer player) {
        if (!PerksGate.isOn()) {
            PerkMenu.openPerksMenu(player);
            return;
        }
        PerkDisplayMode mode = resolve(player);
        boolean shown = switch (mode) {
            case THREE_D -> {
                ConstellationWindowPlacement.remove(player);
                yield EngineStarPlacement.place(player);
            }
            case SKY -> {
                // The client opens the sky as the apple is eaten and keeps it open while the player
                // looks into it: nothing is placed (a carpet left from before goes too).
                EngineStarPlacement.remove(player);
                ConstellationWindowPlacement.remove(player);
                yield true;
            }
            default -> false;
        };
        if (!shown) PerkMenu.openPerksMenu(player);
    }

    /**
     * Will the next cosmic apple open the sky? Synced to the client ({@link PerkBalances#sync}) so the
     * crack can open while the apple is eaten.
     */
    public static boolean appleOpensSky(ServerPlayer player) {
        return PerksGate.isOn() && resolve(player) == PerkDisplayMode.SKY;
    }

    /** The view this life's apples use. */
    public static PerkDisplayMode resolve(ServerPlayer player) {
        PerkProfileStore.Display d = PerkProfileStore.display(player.getUUID());
        return PerkDisplayMode.resolve(d.mode(), d.lives());
    }

    /** The mode the player picked ({@link PerkDisplayMode#AUTO} unless they set one). */
    public static PerkDisplayMode setting(ServerPlayer player) {
        return PerkProfileStore.display(player.getUUID()).mode();
    }

    /** Pick how apples show the perks, from now on, in every world. */
    public static void set(ServerPlayer player, PerkDisplayMode mode) {
        PerkProfileStore.setDisplayMode(player.getUUID(), mode);
        PerkBalances.sync(player); // the client's "apple opens the sky" flag
        LOGGER.info("[DungeonTrain] perk display for {} set to {}", player.getScoreboardName(), mode.id());
    }

    /** A life ended: the next one takes the other turn. Counted only while perks are on. */
    static void onLifeEnded(ServerPlayer player) {
        if (!PerksGate.isOn()) return;
        int lives = PerkProfileStore.countLifeEnded(player.getUUID());
        PerkBalances.sync(player); // the next life takes the other view
        LOGGER.debug("[DungeonTrain] perk display: {} has ended {} li(fe/ves)", player.getScoreboardName(), lives);
    }
}
