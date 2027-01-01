package games.brennan.dungeontrain.client.party;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.DeathScreenLayoutHandler;
import games.brennan.dungeontrain.nap.party.LanRun;
import games.brennan.dungeontrain.player.restart.PartyLives;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * In front of everything that closes the host's world: when anyone else's run in it is not over, the host is
 * asked first ({@link CloseWorldScreen}). Alone, or on someone else's world, it goes straight on.
 */
public final class CloseWorldWarning {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Longest the way out may be held up by finding out. */
    private static final long TIMEOUT_MS = 1_500L;

    private static boolean finding;

    private CloseWorldWarning() {}

    public static void confirmThen(@Nullable Screen parent, Runnable proceed) {
        confirmThen(parent, proceed, () -> {});
    }

    /** Boarding a new train only closes the world when it is the host's alone to end. */
    public static void confirmBoardingThen(@Nullable Screen parent, Runnable proceed, Runnable onStay) {
        if (DeathScreenLayoutHandler.ownsWorld()) confirmThen(parent, proceed, onStay);
        else proceed.run();
    }

    /** Run {@code proceed} now, or once the host has chosen to close the world; {@code onStay} if they stay. */
    public static void confirmThen(@Nullable Screen parent, Runnable proceed, Runnable onStay) {
        Minecraft mc = Minecraft.getInstance();
        IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || LanRun.current() == null) {
            proceed.run();
            return;
        }
        if (finding) return;
        finding = true;
        UUID host = mc.getGameProfile().getId();
        server.submit(() -> PartyLives.others(server, host)).orTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .whenCompleteAsync((friends, error) -> {
                finding = false;
                if (mc.getSingleplayerServer() != server) return;
                if (error != null) LOGGER.warn("[DungeonTrain] Could not tell who is still alive; closing without asking", error);
                if (error != null || friends.isEmpty()) proceed.run();
                else mc.setScreen(new CloseWorldScreen(parent, friends, proceed, onStay));
            }, mc);
    }
}
