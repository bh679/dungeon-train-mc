package games.brennan.dungeontrain.client.crash;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.backup.PlayerBackupSpool;
import games.brennan.dungeontrain.client.DevQuickWorldHandler;
import games.brennan.dungeontrain.data.InstallTag;
import games.brennan.dungeontrain.nap.NapRestore;
import games.brennan.dungeontrain.nap.NapStore;
import games.brennan.dungeontrain.net.relay.NapFollowClient;
import games.brennan.dungeontrain.net.relay.NapRestoreClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Puts back a nap an admin chose to restore (relay {@code nap-restores.js}): at the first title screen of
 * a launch, with internet features on, asks the relay ({@link NapRestoreClient}), checks the nap against
 * this install ({@link NapRestore#prepare}), claims it once, writes it as the slot's waiting nap and shows
 * {@link NapRestoredScreen}. Every outcome is acked, so the admin sees "Restored" or why it was refused.
 *
 * <p>Asked once per launch: a restore queued while the game is open arrives at the next launch. The card
 * waits for a title screen with nothing else on top (the crash and data prompts open first).</p>
 *
 * <p>The same visit asks which saved run belongs on this computer ({@link NapFollowClient}): a run saved
 * elsewhere is put here the same way, with no card (the Reboard button says where it came from), and a run
 * that another computer has taken stops waiting here.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class NapRestorePromptHandler {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How long the waiting naps' uploads get before the relay is asked: it leaves alone a slot whose nap it has no copy of. */
    static final long FOLLOW_DELAY_MS = 3000;

    private static boolean askedThisLaunch = false;
    /** A nap written and waiting for its card: {savedAtMs, carriage}, or null. Client thread only. */
    private static long[] cardWaiting = null;

    private NapRestorePromptHandler() {}

    @SubscribeEvent
    public static void onScreenInitPost(ScreenEvent.Init.Post event) {
        if (askedThisLaunch || !(event.getScreen() instanceof TitleScreen)) return;
        askedThisLaunch = true;
        if (!internetGranted()) return;
        UUID player = Minecraft.getInstance().getUser().getProfileId();
        if (player == null) return;
        NapRestoreClient.fetch(player, offer -> Minecraft.getInstance().execute(() -> handle(player, offer)));
        follow(player);
    }

    /** Send the waiting naps' copies first, then ask the relay which saved run belongs here. */
    private static void follow(UUID player) {
        Optional<String> tag = InstallTag.get();
        if (tag.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            PlayerBackupSpool.naps().drain();
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] Nap follow: uploads not started: {}", e.toString());
        }
        CompletableFuture.delayedExecutor(FOLLOW_DELAY_MS, TimeUnit.MILLISECONDS).execute(() -> mc.execute(() -> {
            List<NapFollowClient.Waiting> waiting = waitingHere(NapStore.local(), player);
            NapFollowClient.sync(player, tag.get(), waiting, result -> mc.execute(() -> followed(player, result)));
        }));
    }

    /** The naps that can wake here as saved. One changed outside the game is left out: the relay's copy replaces it. */
    static List<NapFollowClient.Waiting> waitingHere(NapStore store, UUID player) {
        return store.pending(player).stream().filter(p -> !p.tampered())
            .map(p -> new NapFollowClient.Waiting(p.slot(), p.nap().napId())).toList();
    }

    /** Client thread: naps another computer took stop waiting here, then the relay's nap is put here. */
    private static void followed(UUID player, NapFollowClient.Result result) {
        NapStore store = NapStore.local();
        if (voidMoved(store, player, result.moved()) > 0) DevQuickWorldHandler.napsChanged();
        if (result.offer() != null) handle(player, result.offer());
    }

    /** Voids each waiting nap in {@code moved}; one already waking in a world is a life in progress and stays. */
    static int voidMoved(NapStore store, UUID player, java.util.Set<UUID> moved) {
        int count = 0;
        for (NapStore.Pending p : store.pending(player)) {
            if (!moved.contains(p.nap().napId()) || p.nap().bound()) continue;
            try {
                store.voidMoved(player, p.slot(), p.nap().napId());
                count++;
                LOGGER.info("[DungeonTrain] Nap {} in {} was continued on another computer; it no longer waits here.",
                    p.nap().napId(), p.slot());
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("[DungeonTrain] Nap {} moved to another computer but could not be removed here", p.nap().napId(), e);
            }
        }
        return count;
    }

    @SubscribeEvent
    public static void onClientTickPost(ClientTickEvent.Post event) {
        if (cardWaiting == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof TitleScreen title)) return;
        long[] c = cardWaiting;
        cardWaiting = null;
        mc.setScreen(new NapRestoredScreen(title, c[0], (int) c[1]));
    }

    /** Client thread: check, then claim, then write. Refusals before the claim never spend it. */
    private static void handle(UUID player, NapRestoreClient.Offer offer) {
        Minecraft mc = Minecraft.getInstance();
        NapStore store = NapStore.local();
        NapRestore.Outcome out = NapRestore.prepare(store, player, offer.slot(), offer.napId(), offer.freePlay(),
            offer.file(), offer.sha256(), NapRestorePromptHandler::worldOnDisk, offer.auto());
        if (out.refusal() != null) {
            LOGGER.warn("[DungeonTrain] Nap restore {} refused: {}", offer.id(), out.refusal().code());
            NapRestoreClient.ack(player, offer.id(), false, out.refusal().code());
            return;
        }
        NapRestoreClient.claim(player, offer.id(), NapRestoreClient.newNonce(), yes -> mc.execute(() -> {
            if (!yes) {
                LOGGER.info("[DungeonTrain] Nap restore {} not claimed; nothing written.", offer.id());
                return;
            }
            try {
                NapRestore.apply(store, out.prepared());
            } catch (IOException | RuntimeException e) {
                LOGGER.error("[DungeonTrain] Nap restore {} claimed but could not be written", offer.id(), e);
                NapRestoreClient.ack(player, offer.id(), false, "store_failed");
                return;
            }
            LOGGER.info("[DungeonTrain] Nap {} restored into {} (restore {}).", out.prepared().nap().napId(),
                out.prepared().slot(), offer.id());
            NapRestoreClient.ack(player, offer.id(), true, null);
            if (!offer.auto()) {
                cardWaiting = new long[] {out.prepared().nap().savedAtEpochMs(), out.prepared().nap().carriage()};
                return;
            }
            // No card for a run that followed the player here: the Reboard button says it.
            if (offer.fromOther()) noteArrived(store, out.prepared());
            DevQuickWorldHandler.napsChanged();
        }));
    }

    private static void noteArrived(NapStore store, NapRestore.Prepared p) {
        try {
            store.noteArrived(p.player(), p.slot(), p.nap().napId());
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Nap {}: could not note that it came from another computer", p.nap().napId(), e);
        }
    }

    private static boolean worldOnDisk(String levelId) {
        try {
            return Minecraft.getInstance().getLevelSource().levelExists(levelId);
        } catch (RuntimeException e) {
            return true; // can't tell: refuse rather than risk a second copy of the life
        }
    }

    /** "3 Dec" in the game's language. */
    public static String napDate(long epochMs) {
        Locale locale = Locale.ROOT;
        try {
            locale = Locale.forLanguageTag(Minecraft.getInstance().getLanguageManager().getSelected().replace('_', '-'));
        } catch (RuntimeException ignored) {
            // keep ROOT
        }
        return DateTimeFormatter.ofPattern("d MMM", locale).format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()));
    }

    private static boolean internetGranted() {
        try {
            return DiscordPresenceClientConfig.isGranted();
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] Nap restore: consent unreadable, not asking: {}", t.toString());
            return false;
        }
    }
}
