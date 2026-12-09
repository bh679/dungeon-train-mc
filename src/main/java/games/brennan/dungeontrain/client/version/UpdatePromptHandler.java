package games.brennan.dungeontrain.client.version;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.BotLaunch;
import games.brennan.dungeontrain.client.version.compare.FullSemver;
import games.brennan.dungeontrain.client.version.compare.InstalledVersion;
import games.brennan.dungeontrain.client.version.compare.NewestRelease;
import games.brennan.dungeontrain.client.version.compare.Platform;
import games.brennan.dungeontrain.client.version.compare.VersionCompareState;
import games.brennan.dungeontrain.version.MinimumVersion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * Opens the {@link UpdatePromptScreen} card once per session when the build is behind the newest real
 * release on <em>any</em> launcher ({@link NewestRelease}) — not just the player's own, which for
 * CurseForge players can lag for as long as a build sits in review.
 *
 * <p>The answer needs the launchers' pack listings, which {@code TitleScreenLayoutHandler} starts
 * fetching at the first title screen. Until both have landed or failed, an "up to date" reading is
 * provisional — a slow listing must not hide the other's newer release — so this keeps checking.</p>
 *
 * <p>Tick-driven like {@code LowMemoryNotice}: the first title screen exists while the resource-loading
 * splash is still up, and a screen opened then gets displaced. So the card only opens over a title
 * screen with no overlay, after a short delay, with that same title screen still showing. If another
 * title-screen card is up first, this one waits its turn.</p>
 *
 * <p><b>Required.</b> A build below the {@link MinimumVersion} gets the card in required mode instead, and
 * not once per session: over every title screen, until the player updates or picks "Continue in Free
 * Play" on its help screen. That choice holds for the title screen it was made on; quitting a world
 * builds a new title screen, and the card is back. Dev builds never see it unless
 * {@code -PmockInstalledVersion} pretends to be an older one, and a bot launch never does.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class UpdatePromptHandler {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Ticks to wait after arming before checking — matches the sibling title-screen prompts. */
    private static final int OPEN_DELAY_TICKS = 24;

    private static int openDelayRemaining = -1;
    private static TitleScreen pendingParent;
    /** Once per game session: set when the card has opened or is known not to be needed. */
    private static boolean decided;
    /** The title screen "Continue in Free Play" returned to: the required card stays away from it. */
    @Nullable private static Screen continuedOver;
    /** The installed version could not be read: no card of either kind, and no asking again. */
    private static boolean versionUnreadable;

    private UpdatePromptHandler() {}

    /** The required card's "Continue in Free Play" was chosen over {@code titleScreen}. */
    static void continuedInFreePlay(Screen titleScreen) {
        continuedOver = titleScreen;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof TitleScreen titleScreen) || mc.getOverlay() != null) {
            openDelayRemaining = -1;
            pendingParent = null;
            return;
        }
        if (versionUnreadable || (decided && !mayRequire(titleScreen))) return;
        if (openDelayRemaining < 0) {
            MinimumVersion.refreshIfStale();
            openDelayRemaining = OPEN_DELAY_TICKS;
            pendingParent = titleScreen;
            return;
        }
        if (--openDelayRemaining > 0) return;

        TitleScreen parent = pendingParent;
        openDelayRemaining = -1;
        pendingParent = null;
        if (parent == null || mc.screen != parent) return;

        Optional<FullSemver> installed = InstalledVersion.get();
        if (installed.isEmpty()) {
            decided = true;
            versionUnreadable = true;
            return;
        }
        Platform launcher = Platform.current();
        if (mayRequire(parent) && MinimumVersion.isBelow(launcher)) {
            openRequired(mc, parent, installed.get(), launcher);
            return;
        }
        if (decided) return;
        Optional<NewestRelease.Target> target = NewestRelease.across(installed.get(), launcher,
                VersionCompareState.versions(launcher), VersionCompareState.versions(launcher.other()));
        if (target.isEmpty()) {
            // Up to date on what has loaded so far; settle only once neither listing is still loading.
            if (!anyLoading()) decided = true;
            return;
        }
        decided = true;
        LOGGER.info("Update prompt: installed {} is behind {} (newest on {}) — showing the card",
                installed.get(), target.get().version(), target.get().platform());
        mc.setScreen(new UpdatePromptScreen(parent, target.get().version(), installed.get(),
                target.get().releasesBehind()));
    }

    /**
     * Could the required card go over {@code titleScreen}? Not where Free Play was just chosen, and not in
     * a bot launch, whose {@link BotLaunch} cancels every update card (re-asking would loop every second).
     */
    private static boolean mayRequire(Screen titleScreen) {
        return !BotLaunch.active() && titleScreen != continuedOver;
    }

    /**
     * The required card. The newest release and the count behind come from the launcher listings when
     * they have landed; until then it names the floor itself and leaves the count out, rather than wait.
     */
    private static void openRequired(Minecraft mc, TitleScreen parent, FullSemver installed, Platform launcher) {
        Optional<NewestRelease.Target> target = NewestRelease.across(installed, launcher,
                VersionCompareState.versions(launcher), VersionCompareState.versions(launcher.other()));
        FullSemver floor = MinimumVersion.current().forPlatform(launcher);
        FullSemver newest = target.map(NewestRelease.Target::version).orElse(floor);
        int behind = target.map(NewestRelease.Target::releasesBehind).orElse(-1);
        LOGGER.info("Update prompt: installed {} is below the minimum {} on {} — showing the required card",
                installed, floor, launcher);
        decided = true; // the required card stands in for this session's ordinary one
        mc.setScreen(new UpdatePromptScreen(parent, newest, installed, behind, true));
    }

    private static boolean anyLoading() {
        for (Platform p : Platform.values()) {
            if (VersionCompareState.status(p) == VersionCompareState.Status.LOADING) return true;
        }
        return false;
    }
}
