package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.chest.ChestWrites;
import games.brennan.dungeontrain.compat.BackpackContents;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeonperks.perks.effects.alchemist.PocketBrewing;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

/**
 * Where perks are on, a death takes everything: the only things that last from one life to the next are
 * what the player put in their Dungeon Chest or a chest in their tribute room. So the tribute room hands
 * back no kit, whatever is carried out of it is gone ({@link #strip}), and the next run wipes the Ender
 * Chest ({@code client.menu.NewRunWarning}).
 *
 * <p>Free Play keeps the old rules: it is a sandbox (keepInventory is one of the ways in) and its Ender
 * Chest is a locker walled off from every legit one ({@code EnderChestLockBridge}).</p>
 */
public final class LoseAllOnDeath {

    private static final Logger LOGGER = LogUtils.getLogger();

    private LoseAllOnDeath() {}

    /** Whether the rule holds for {@code player} on this server right now. */
    public static boolean applies(ServerPlayer player) {
        return applies(PerksGate.isOn(), EnderChestLockBridge.usesFreePlayChest(player));
    }

    /** The rule itself: perks on and a legit run. */
    public static boolean applies(boolean perksOn, boolean freePlay) {
        return perksOn && !freePlay;
    }

    /**
     * Whether a new run should be confirmed first: the rule holds and there is something to lose, carried
     * or in the Ender Chest.
     */
    public static boolean warnBeforeNewRun(boolean rule, int carriedStacks, int enderChestStacks) {
        return rule && (carriedStacks > 0 || enderChestStacks > 0);
    }

    /**
     * A new run is starting: empty {@code player}'s live Ender Chest when the rule holds. The live chest is
     * the current profile's slot (one per difficulty, {@code EnderChestLockBridge}), and EnderChestPersistence
     * saves it at logout, so only this profile's chest is wiped.
     *
     * @return true when the chest was wiped
     */
    public static boolean wipeEnderChest(ServerPlayer player) {
        if (!applies(player)) return false;
        ChestWrites.write(player, "new run", () -> player.getEnderChestInventory().clearContent());
        LOGGER.info("[DungeonTrain] new run: wiped {}'s Ender Chest", player.getGameProfile().getName());
        return true;
    }

    /**
     * Empty everything {@code player} carries: inventory (armour and offhand included), XP, the Edible
     * Backpacks slots and the Pocket Brewing stand.
     */
    public static void strip(ServerPlayer player) {
        player.getInventory().clearContent();
        player.setExperienceLevels(0);
        player.setExperiencePoints(0);
        BackpackContents.clear(player);
        PocketBrewing.stand(player).clearContent();
        player.containerMenu.broadcastChanges();
    }
}
