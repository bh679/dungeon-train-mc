package games.brennan.dungeontrain.client.crash;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.nap.NapRestore;
import games.brennan.dungeontrain.nap.NapStore;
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
import java.util.Locale;
import java.util.UUID;

/**
 * Puts back a nap an admin chose to restore (relay {@code nap-restores.js}): at the first title screen of
 * a launch, with internet features on, asks the relay ({@link NapRestoreClient}), checks the nap against
 * this install ({@link NapRestore#prepare}), claims it once, writes it as the slot's waiting nap and shows
 * {@link NapRestoredScreen}. Every outcome is acked, so the admin sees "Restored" or why it was refused.
 *
 * <p>Asked once per launch: a restore queued while the game is open arrives at the next launch. The card
 * waits for a title screen with nothing else on top (the crash and data prompts open first).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class NapRestorePromptHandler {

    private static final Logger LOGGER = LogUtils.getLogger();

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
            offer.file(), offer.sha256(), NapRestorePromptHandler::worldOnDisk);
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
            cardWaiting = new long[] {out.prepared().nap().savedAtEpochMs(), out.prepared().nap().carriage()};
        }));
    }

    private static boolean worldOnDisk(String levelId) {
        try {
            return Minecraft.getInstance().getLevelSource().levelExists(levelId);
        } catch (RuntimeException e) {
            return true; // can't tell: refuse rather than risk a second copy of the life
        }
    }

    /** "3 Dec" in the game's language. */
    static String napDate(long epochMs) {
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
