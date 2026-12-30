package games.brennan.dungeontrain.client.live;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.AfkAutoPause;
import games.brennan.dungeontrain.client.ClientActivityReporter;
import games.brennan.dungeontrain.net.relay.LiveFeedClient;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * A Live Eye holder who has walked away offers the eye to everyone watching, as if they had typed
 * {@code /liveeye gift all} ({@link LiveGiftClient#offerAll}): the first viewer to accept gets it, and the
 * relay hands the channel over once their own stream claims it.
 *
 * <p><b>Away</b> is either of two things. The pause menu has been open until the Live Eye's
 * {@link LiveEyeAwayTime} ran out, whether or not the mouse moves on it ({@link LiveEyePauseBar} shows that
 * countdown). Or nothing has been touched for {@link AfkAutoPause#IDLE_PAUSE_MS} (2 min), 5 min with a screen
 * open, since reading a book or sorting a chest is not being away; that uses the time up too, so the offer
 * goes out the moment the 2-minute auto-pause opens the menu. Dead or spectating is never away: the relay
 * already offers on a death.</p>
 *
 * <p><b>Asked again every {@link #REOFFER_MS} while still away</b>, so when nobody was watching the next
 * viewer to join gets the offer. The relay skips anyone offered in the last few minutes. Only the first
 * successful offer of an absence tells the holder; the repeats and the "nobody watching" / "already offered"
 * replies stay quiet. Leaving the menu (or any input when away without it) ends the absence and takes the away
 * offers back (relay {@code /live/gift/withdraw}): unclaimed ones only, so a viewer who already accepted keeps
 * it, and never one the holder made by hand. Going off air needs no withdraw: an offer from a stream no longer
 * on air cannot be redeemed. An auto-offer is not a gift the holder chose, so it does not send
 * {@code gifted_live_eye}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class LiveEyeAfkOffer {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** While still away, ask again this often (10 s) for viewers who arrived since. The relay allows 60 a minute. */
    static final long REOFFER_MS = 10_000L;

    static final String KEY = "chat.dungeontrain.live_gift.afk_offered";

    /** What {@link LiveEyePauseBar} shows. */
    record PauseView(double leftMs, boolean onOffer) {}

    // Client thread only.
    private static LiveEyeAwayTime time = LiveEyeAwayTime.fresh("");
    /** {@link System#nanoTime} of the last tick on air; {@code 0} = not on air, so that gap is never counted. */
    private static long lastTickNs = 0L;
    /** On air and able to be away (alive) as of the last tick. */
    private static boolean live = false;
    private static boolean away = false;
    /** {@link System#nanoTime} of this absence's last offer; meaningful once {@link #offered}. */
    private static long lastOfferNs = 0L;
    private static boolean offered = false;
    /** Has this absence told the holder yet? */
    private static boolean announced = false;
    /** Might a viewer hold an away offer that a return must take back? */
    private static boolean offersOut = false;
    /** One request at a time, so a take-back never overtakes the offer it is for. */
    private static boolean requestOpen = false;

    private LiveEyeAfkOffer() {}

    // ------------------------------------------------------------ pure rules

    /** How long without input counts as away: the auto-pause's wait, the pause menu counting as the world. Pure. */
    static long thresholdMs(boolean screenOpen, boolean onGameMenu) {
        return AfkAutoPause.thresholdMs(screenOpen && !onGameMenu);
    }

    /**
     * Is the holder away? Starts when the pause menu has used the time up or by {@link #thresholdMs}; lasts
     * until they are off the menu and have touched something. Pure.
     */
    static boolean isAway(boolean wasAway, boolean timeSpent, long idleMs, boolean screenOpen, boolean onGameMenu) {
        if (wasAway) return onGameMenu || idleMs >= AfkAutoPause.IDLE_PAUSE_MS;
        return (onGameMenu && timeSpent) || idleMs >= thresholdMs(screenOpen, onGameMenu);
    }

    /** Offer now? Once per absence, then every {@link #REOFFER_MS}. Pure. */
    static boolean offerDue(boolean offered, long sinceOfferMs) {
        return !offered || sinceOfferMs >= REOFFER_MS;
    }

    // ------------------------------------------------------------------- tick

    /** The pause menu's countdown, or null when this player is not live (or is dead or spectating). */
    @Nullable
    static PauseView pauseView() {
        return live ? new PauseView(time.leftMs(), away) : null;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LiveStreamController stream = LiveStreamController.get();
        String token = stream.streamToken();
        if (mc.player == null || mc.level == null || token == null) {
            live = false;
            lastTickNs = 0L;
            offersOut = false;
            endAbsence();
            return;
        }
        long now = System.nanoTime();
        double elapsedMs = lastTickNs == 0L ? 0.0 : (now - lastTickNs) / 1.0e6;
        lastTickNs = now;
        live = mc.player.isAlive() && !mc.player.isSpectator();
        time = time.forEye(stream.eyeId());
        if (live) {
            boolean onGameMenu = ClientActivityReporter.onGameMenu();
            time = time.after(elapsedMs, onGameMenu);
            away = isAway(away, time.isSpent(), AfkAutoPause.idleMs(), mc.screen != null, onGameMenu);
            if (away) time = time.spent();
        } else {
            away = false;
        }

        if (!away) endAbsence();
        if (requestOpen) return;
        if (!away) {
            if (offersOut) withdraw(mc, token);
        } else if (offerDue(offered, (now - lastOfferNs) / 1_000_000L)) {
            offer(mc, token, now);
        }
    }

    private static void offer(Minecraft mc, String token, long now) {
        if (!offered) {
            LOGGER.info("[DungeonTrain] Live Eye holder away (idle {} s): offering the eye to all viewers",
                AfkAutoPause.idleMs() / 1000L);
        }
        offered = true;
        lastOfferNs = now;
        requestOpen = true;
        LiveFeedClient.giftOfferAway(DungeonTrain.relayBaseUrl(), token).whenCompleteAsync((r, failure) -> {
            requestOpen = false;
            if (failure != null) {
                offersOut = true; // it may have arrived
                LOGGER.warn("[DungeonTrain] Live Eye away-offer failed", failure);
                return;
            }
            String error = r.str("error");
            boolean nobody = r.status() == 404 && "not_watching".equals(error);
            if (!nobody) offersOut = true;
            if (r.ok()) {
                if (!announced && away) {
                    announced = true;
                    LiveGiftClient.say(mc, Component.translatable(KEY).withStyle(ChatFormatting.GRAY));
                }
                return;
            }
            boolean quiet = nobody
                || (r.status() == 409 && ("already_offered".equals(error) || "already_given".equals(error)));
            if (!quiet) {
                LOGGER.warn("[DungeonTrain] Live Eye away-offer refused: HTTP {} {}", r.status(), error,
                    r.error());
            }
        }, mc);
    }

    /** The holder is back: take back the away offers. Quiet; an older relay (404) just lets them expire. */
    private static void withdraw(Minecraft mc, String token) {
        offersOut = false;
        requestOpen = true;
        LiveFeedClient.giftWithdraw(DungeonTrain.relayBaseUrl(), token).whenCompleteAsync((r, failure) -> {
            requestOpen = false;
            if (failure != null) {
                LOGGER.warn("[DungeonTrain] Live Eye away-offer withdraw failed", failure);
            } else if (r.ok()) {
                LOGGER.info("[DungeonTrain] Live Eye holder back: withdrew {} away offer(s)", r.str("count"));
            } else if (r.status() != 404) {
                LOGGER.warn("[DungeonTrain] Live Eye away-offer withdraw refused: HTTP {} {}", r.status(), r.str("error"), r.error());
            }
        }, mc);
    }

    private static void endAbsence() {
        away = false;
        offered = false;
        announced = false;
    }
}
