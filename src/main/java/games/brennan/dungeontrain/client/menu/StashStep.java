package games.brennan.dungeontrain.client.menu;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.dungeonchest.TributeStashScreen;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.tribute.stash.StashOffer;
import games.brennan.dungeontrain.tribute.stash.TributeStashMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The stash screen's place on the way out of a finished run ({@link NewRunWarning}): asks the integrated server
 * to open it, and goes on once the player is done with it and the chests are saved. With nothing worth stashing,
 * or after <i>Don't ask again</i>, it goes straight on. Client thread only.
 */
@OnlyIn(Dist.CLIENT)
public final class StashStep {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Longest the way out may be held up by looking for items. */
    private static final long TIMEOUT_MS = 2_000L;

    /** What the open screen goes on to, and back to. */
    @Nullable
    private static StashStep current;

    @Nullable
    private final Screen parent;
    private final MinecraftServer server;
    private final UUID player;
    private final Runnable next;
    private final Runnable onBack;

    private StashStep(@Nullable Screen parent, MinecraftServer server, UUID player, Runnable next, Runnable onBack) {
        this.parent = parent;
        this.server = server;
        this.player = player;
        this.next = next;
        this.onBack = onBack;
    }

    /** Show the stash screen over {@code parent} if it is needed, then {@code next}; or {@code onBack}. */
    static void run(@Nullable Screen parent, ServerPlayer owner, Runnable next, Runnable onBack) {
        MinecraftServer server = owner.getServer();
        if (server == null || ClientDisplayConfig.isStashScreenOptedOut()) {
            next.run();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        UUID id = owner.getUUID();
        StashOffer.Room room = TributeStashScreen.roomIn(mc.font, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        current = new StashStep(parent, server, id, next, onBack);
        AtomicBoolean tooLate = new AtomicBoolean();
        server.submit(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            return player != null && !tooLate.get() && TributeStashMenu.offer(player, room);
        }).orTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS).whenCompleteAsync((opened, error) -> {
            if (mc.getSingleplayerServer() != server) return;
            if (error != null) {
                // Never in the way of leaving: without it the way out is as it always was.
                tooLate.set(true);
                LOGGER.warn("[DungeonTrain] stash screen: could not look for items to stash", error);
            }
            if (error != null || !opened) next.run();
        }, mc);
    }

    /** The player is done: close the menu, wait until it is saved, then on or back. */
    public static void finish(boolean goOn) {
        StashStep step = current;
        current = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.containerMenu = mc.player.inventoryMenu;
        // Straight back to where it was asked: closing it the usual way would put up vanilla's death screen.
        mc.setScreen(step == null ? null : step.parent);
        if (step == null) return;
        step.server.submit(() -> {
            ServerPlayer player = step.server.getPlayerList().getPlayer(step.player);
            if (player != null && player.containerMenu instanceof TributeStashMenu) player.doCloseContainer();
        }).whenCompleteAsync((done, error) -> {
            if (mc.getSingleplayerServer() != step.server) return;
            if (error != null) LOGGER.error("[DungeonTrain] stash screen: closing the chests failed", error);
            (goOn ? step.next : step.onBack).run();
        }, mc);
    }
}
