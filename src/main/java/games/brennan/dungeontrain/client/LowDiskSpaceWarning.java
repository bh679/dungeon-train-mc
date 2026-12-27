package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.live.LiveOptionsCommand;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.LowDiskWarningMode;
import games.brennan.dungeontrain.util.DiskSpace;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Warns the player, with a toast and a chat line, when the drive holding the game folder (and so
 * their saves) is nearly full, before a full drive crashes the game mid-run. Thresholds and cadence
 * live in {@link DiskSpace}; {@link LowDiskWarningMode} (Options, Performance) picks which of them show.
 *
 * <p>Client-side only, so it covers singleplayer (the integrated server writes to the same drive)
 * and a player's own drive on any server. Dedicated servers watch their own drive in
 * {@code event.ServerLowDiskSpaceWarning}. The drive is read off the render thread.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class LowDiskSpaceWarning {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final long CHECK_INTERVAL_MS = 30_000L;
    /** First check waits this long after the loading screen clears, past the join plaques and chat. */
    private static final long SETTLE_MS = 10_000L;

    private static final AtomicBoolean IN_FLIGHT = new AtomicBoolean(false);

    private static long lastCheckMs;
    /** When the loading screen and intro last cleared; 0 while they're up. */
    private static long inGameSinceMs;
    private static DiskSpace.Alarm alarm = DiskSpace.Alarm.START;

    private LowDiskSpaceWarning() {}

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        lastCheckMs = 0; // check soon after the world is up
        inGameSinceMs = 0;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        alarm = DiskSpace.Alarm.START; // a new session warns again
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        // Behind the loading screen or intro cinematic the toast would be missed; wait them out.
        long now = System.currentTimeMillis();
        if (CinematicPreloadGate.isActive() || CinematicCameraController.isActive()) {
            inGameSinceMs = 0;
            return;
        }
        if (inGameSinceMs == 0) inGameSinceMs = now;
        if (now - inGameSinceMs < SETTLE_MS) return;
        if (now - lastCheckMs < CHECK_INTERVAL_MS || !IN_FLIGHT.compareAndSet(false, true)) return;
        lastCheckMs = now;

        Path gameDir = mc.gameDirectory.toPath().toAbsolutePath();
        boolean dev = DungeonTrain.isDevBuild();
        CompletableFuture.supplyAsync(() -> DiskSpace.usableBytes(gameDir, dev), Util.ioPool())
            .whenCompleteAsync((free, error) -> {
                IN_FLIGHT.set(false);
                if (free != null) onReading(free, gameDir);
            }, mc);
    }

    private static void onReading(OptionalLong free, Path gameDir) {
        if (free.isEmpty()) return;
        long bytes = free.getAsLong();
        DiskSpace.Alarm.Step step = alarm.next(bytes, System.currentTimeMillis());
        alarm = step.alarm();
        if (step.announce() == DiskSpace.Level.OK) return;
        LOGGER.warn("[DungeonTrain] Low disk space ({}): {} free on the drive holding {}",
            step.announce(), DiskSpace.format(bytes), gameDir);
        announce(step.announce(), DiskSpace.format(bytes), ClientDisplayConfig.getLowDiskWarningMode());
    }

    private static void announce(DiskSpace.Level level, String free, LowDiskWarningMode mode) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;
        boolean critical = level == DiskSpace.Level.CRITICAL;
        if (mode.showsPopup(level)) {
            SystemToast.add(mc.getToasts(), SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                critical
                    ? Component.translatable("toast.dungeontrain.low_disk.critical_title").withStyle(ChatFormatting.RED)
                    : Component.translatable("toast.dungeontrain.low_disk.title"),
                Component.translatable(critical
                    ? "toast.dungeontrain.low_disk.critical_body" : "toast.dungeontrain.low_disk.body", free));
        }
        if (mode.showsChat(level)) player.displayClientMessage(chatLine(critical, free), false);
    }

    /** The chat warning, ending in a small [x] that opens Options at the setting that quiets it. */
    static Component chatLine(boolean critical, String free) {
        MutableComponent settings = Component.literal("[x]").withStyle(s -> s
            .withColor(ChatFormatting.GRAY).withUnderlined(true)
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                LiveOptionsCommand.linkValue(ClientOptionsTab.PERFORMANCE, ClientOptionsTab.Row.LOW_DISK_WARNING)))
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                Component.translatable("chat.dungeontrain.low_disk.settings"))));
        return Component.translatable(critical ? "chat.dungeontrain.low_disk.critical" : "chat.dungeontrain.low_disk", free)
            .withStyle(critical ? ChatFormatting.RED : ChatFormatting.GOLD)
            .append(" ")
            .append(settings);
    }
}
