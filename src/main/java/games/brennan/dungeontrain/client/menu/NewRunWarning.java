package games.brennan.dungeontrain.client.menu;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.player.LoseAllOnDeath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * The gate in front of every way a new singleplayer run starts (Board anew, the tribute room's reboard,
 * a fresh run after a salvage, {@code /newworld}, a difficulty restart). Where perks are on the new run
 * starts empty and wipes the Ender Chest, so when the player or their Ender Chest holds anything,
 * {@link NewRunConfirmScreen} asks first; otherwise the run starts straight away. Out of the tribute room
 * {@link TributeLeaveConfirmScreen} then asks once more, until the player ticks it away.
 *
 * <p>Singleplayer only: the run is a new world there, and the integrated server is in this process, so
 * the owner's Ender Chest is read from it directly (copies, on the client thread: the player is dead or
 * the game paused at every caller, so nothing is moving it). On a remote server {@code proceed} runs as
 * before.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class NewRunWarning {

    private static final Logger LOGGER = LogUtils.getLogger();

    private NewRunWarning() {}

    /** Run {@code proceed} now, or once the player has confirmed on {@link NewRunConfirmScreen} over {@code parent}. */
    public static void confirmThen(Screen parent, Runnable proceed) {
        confirmThen(parent, proceed, () -> {});
    }

    /** {@link #confirmThen(Screen, Runnable)}, with {@code onBack} run if the player backs out instead. */
    public static void confirmThen(Screen parent, Runnable proceed, Runnable onBack) {
        confirm(parent, false, proceed, onBack);
    }

    /**
     * Leaving a finished run (Main Menu or Quit after a death): the next run is a new one, so the Ender
     * Chest is wiped on the way out and the same warning asks first, worded for leaving.
     */
    public static void confirmLeaveThen(Screen parent, Runnable proceed) {
        confirm(parent, true, proceed, () -> {});
    }

    /** {@link #confirmThen(Screen, Runnable, Runnable)} out of the tribute room, which asks a second time. */
    public static void confirmTributeThen(Screen parent, Runnable proceed, Runnable onBack) {
        confirm(parent, false, askAgain(parent, proceed, onBack), proceed, onBack);
    }

    /** {@link #confirmLeaveThen} out of the tribute room, which asks a second time. */
    public static void confirmTributeLeaveThen(Screen parent, Runnable proceed) {
        Runnable onBack = () -> {};
        confirm(parent, true, askAgain(parent, proceed, onBack), proceed, onBack);
    }

    /** {@link TributeLeaveConfirmScreen} in front of {@code proceed}, unless the player ticked it away. */
    private static Runnable askAgain(Screen parent, Runnable proceed, Runnable onBack) {
        return () -> {
            if (ClientDisplayConfig.isTributeLeaveConfirmOptedOut()) {
                proceed.run();
            } else {
                Minecraft.getInstance().setScreen(new TributeLeaveConfirmScreen(parent, proceed, onBack));
            }
        };
    }

    private static void confirm(Screen parent, boolean leaving, Runnable proceed, Runnable onBack) {
        confirm(parent, leaving, proceed, proceed, onBack);
    }

    /**
     * @param confirmed run once the player has confirmed the loss
     * @param proceed   run straight away when there is nothing to lose or nothing to ask
     */
    private static void confirm(Screen parent, boolean leaving, Runnable confirmed, Runnable proceed, Runnable onBack) {
        Minecraft mc = Minecraft.getInstance();
        ServerPlayer owner = owner(mc.getSingleplayerServer());
        if (owner == null) {
            proceed.run();
            return;
        }
        List<ItemStack> carried;
        List<ItemStack> enderChest;
        boolean rule;
        try {
            rule = LoseAllOnDeath.applies(owner);
            carried = AbandonInventoryGrid.carriedBy(owner);
            enderChest = enderChest(owner);
        } catch (RuntimeException e) {
            // Never block a new run on the warning: without it the run starts as it always did.
            LOGGER.warn("[DungeonTrain] new-run warning: could not read what {} would lose", owner.getName().getString(), e);
            proceed.run();
            return;
        }
        if (!LoseAllOnDeath.warnBeforeNewRun(rule, carried.size(), enderChest.size())) {
            proceed.run();
            return;
        }
        mc.setScreen(new NewRunConfirmScreen(parent, leaving, carried, enderChest, confirmed, onBack));
    }

    private static ServerPlayer owner(MinecraftServer server) {
        if (server == null || server.getSingleplayerProfile() == null) return null;
        return server.getPlayerList().getPlayer(server.getSingleplayerProfile().getId());
    }

    private static List<ItemStack> enderChest(ServerPlayer player) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack stack : player.getEnderChestInventory().getItems()) {
            if (!stack.isEmpty()) out.add(stack.copy());
        }
        return out;
    }
}
