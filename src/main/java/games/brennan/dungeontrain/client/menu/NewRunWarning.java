package games.brennan.dungeontrain.client.menu;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.player.SharedRun;
import games.brennan.dungeontrain.player.EnderChestKeep;
import games.brennan.dungeontrain.player.LoseAllOnDeath;
import games.brennan.dungeontrain.tribute.TributeStakes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.slf4j.Logger;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.LongConsumer;
import java.util.stream.Stream;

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
 *
 * <p>Only what would really go is shown and weighed: Ender Chest items still safe from before perks
 * ({@link LoseAllOnDeath#whatStays}) are counted in a line of their own.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class NewRunWarning {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Longest the question may be held up by working out its countdown. */
    private static final long STAKES_TIMEOUT_MS = 1_000L;

    private NewRunWarning() {}

    /** Run {@code proceed} now, or once the player has confirmed on {@link NewRunConfirmScreen} over {@code parent}. */
    public static void confirmThen(Screen parent, Runnable proceed) {
        confirmThen(parent, proceed, () -> {});
    }

    /** {@link #confirmThen(Screen, Runnable)} from a death screen, where the stash screen comes first. */
    public static void confirmAfterDeathThen(Screen parent, Runnable proceed) {
        stashThenConfirm(parent, false, false, proceed, () -> {});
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
        stashThenConfirm(parent, true, false, proceed, () -> {});
    }

    /** {@link #confirmThen(Screen, Runnable, Runnable)} out of the tribute room, which asks a second time. */
    public static void confirmTributeThen(Screen parent, Runnable proceed, Runnable onBack) {
        stashThenConfirm(parent, false, true, proceed, onBack);
    }

    /** {@link #confirmLeaveThen} out of the tribute room, which asks a second time. */
    public static void confirmTributeLeaveThen(Screen parent, Runnable proceed) {
        stashThenConfirm(parent, true, true, proceed, () -> {});
    }

    /**
     * The run is over: first let the player put what they can in their Dungeon Chest ({@link StashStep}), then
     * warn about what is lost, which is read only once that is done.
     */
    private static void stashThenConfirm(Screen parent, boolean leaving, boolean fromTribute, Runnable proceed, Runnable onBack) {
        Runnable warn = () -> confirm(parent, leaving, fromTribute, proceed, onBack);
        ServerPlayer owner = owner(Minecraft.getInstance().getSingleplayerServer());
        if (owner == null) warn.run();
        else StashStep.run(parent, owner, warn, onBack);
    }

    private static void confirm(Screen parent, boolean leaving, Runnable proceed, Runnable onBack) {
        confirm(parent, leaving, false, proceed, onBack);
    }

    /**
     * @param fromTribute leaving the tribute room: the countdown goes by what is lost, and
     *                    {@link TributeLeaveConfirmScreen} follows the first confirmation, unless ticked away
     */
    private static void confirm(Screen parent, boolean leaving, boolean fromTribute, Runnable proceed, Runnable onBack) {
        Minecraft mc = Minecraft.getInstance();
        ServerPlayer owner = owner(mc.getSingleplayerServer());
        if (owner == null) {
            proceed.run();
            return;
        }
        List<ItemStack> carried;
        List<ItemStack> enderChest;
        int safe;
        boolean rule;
        try {
            rule = LoseAllOnDeath.applies(owner);
            carried = AbandonInventoryGrid.carriedBy(owner);
            EnderChestKeep chest = LoseAllOnDeath.whatStays(owner);
            enderChest = chest.lost();
            safe = chest.keptCount();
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
        List<ItemStack> carriedItems = carried;
        List<ItemStack> enderItems = enderChest;
        int safeItems = safe;
        Runnable confirmed = () -> {
            if (fromTribute && !ClientDisplayConfig.isTributeLeaveConfirmOptedOut()) {
                mc.setScreen(new TributeLeaveConfirmScreen(parent, carriedItems, enderItems, proceed, onBack));
            } else {
                proceed.run();
            }
        };
        LongConsumer ask = waitMs -> mc.setScreen(
                new NewRunConfirmScreen(parent, leaving, carriedItems, enderItems, safeItems, waitMs, confirmed, onBack));
        boolean countdowns = ClientDisplayConfig.isConfirmCountdowns();
        if (!fromTribute || !countdowns) {
            ask.accept(ConfirmCountdown.newRunWaitMs(countdowns));
            return;
        }
        askByStakes(mc, owner, Stream.concat(carriedItems.stream(), enderItems.stream()).toList(), ask);
    }

    /**
     * Out of the tribute room the wait depends on how much is lost next to what is kept. The chests that keep
     * it are the server thread's to read, so {@code ask} runs a moment later, once it has (a paused game still
     * runs server tasks). If they can't be read, or a busy server
     * takes longer than {@link #STAKES_TIMEOUT_MS}, the usual wait applies.
     */
    private static void askByStakes(Minecraft mc, ServerPlayer owner, List<ItemStack> losing, LongConsumer ask) {
        MinecraftServer server = owner.getServer();
        server.submit(() -> TributeStakes.of(owner, losing))
                .orTimeout(STAKES_TIMEOUT_MS, TimeUnit.MILLISECONDS).whenCompleteAsync((stakes, error) -> {
            if (mc.getSingleplayerServer() != server) return;
            if (error != null) {
                LOGGER.warn("[DungeonTrain] new-run warning: could not weigh what leaving the tribute room loses", error);
                ask.accept(ConfirmCountdown.newRunWaitMs(true));
                return;
            }
            ask.accept(ConfirmCountdown.tributeLeaveWaitMs(true, stakes.lost(), stakes.kept()));
        }, mc);
    }

    /**
     * The player whose run is ending with this world, or null when there is none to warn: a remote server,
     * or the host's own world while other players are on it ({@link SharedRun#othersHere}). There the host
     * respawns as a guest does; no new run starts, nothing is wiped, so there is nothing to warn about.
     */
    private static ServerPlayer owner(MinecraftServer server) {
        if (server == null || server.getSingleplayerProfile() == null) return null;
        if (SharedRun.othersHere(server)) return null;
        return server.getPlayerList().getPlayer(server.getSingleplayerProfile().getId());
    }
}
