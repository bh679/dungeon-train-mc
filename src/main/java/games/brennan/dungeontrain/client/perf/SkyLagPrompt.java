package games.brennan.dungeontrain.client.perf;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.client.constellation.ConstellationClient;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.chat.ChatClick;
import games.brennan.dungeontrain.client.ChatClickActions;
import games.brennan.dungeontrain.client.ChatClickTokens;
import games.brennan.dungeontrain.client.perf.help.PerfHelpClient;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.perfhelp.PerfSource;
import games.brennan.dungeontrain.perfhelp.PerfTip;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.slf4j.Logger;

import java.util.List;

/**
 * "The perk sky is slowing your game. Turn on Faster sky? [Turn on] [No thanks]": the chat line shown
 * when the game lags as the perk sky opens ({@link SkyLagWatch}) and the Faster sky option is off.
 *
 * <p>[Turn on] switches the option at once; [No thanks] ends the offer for good. It is made at most
 * once each time the game runs. The buttons carry a {@link ChatClickTokens} token, as
 * {@link LagReportPrompt}'s do, so a copy of the line from anyone else does nothing.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class SkyLagPrompt {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** The buttons' action ({@link ChatClick}) and {@link ChatClickTokens} scope: {@code faster-sky/on|no/<token>}. */
    static final String CLICK_ACTION = "faster-sky";
    static final String STEP_ON = "on";
    static final String STEP_NO = "no";
    /** How long the buttons work. */
    static final long TOKEN_TTL_MS = 10L * 60L * 1000L;
    /** One offer a run, so its token's id never changes. */
    private static final long OFFER_ID = 1;
    private static final String KEY = "chat.dungeontrain.faster_sky.";

    private static final SkyLagWatch WATCH = new SkyLagWatch();
    private static long lastFrameNs;
    private static boolean offered;

    private SkyLagPrompt() {}

    /** Before the sky steps itself for the new frame, so it still says how the frame just timed was drawn. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onFrame(RenderFrameEvent.Pre event) {
        if (offered) return;
        Minecraft mc = Minecraft.getInstance();
        // An unfocused window is slowed on purpose (FramerateThrottle), and a paused game says nothing.
        if (mc.level == null || mc.player == null || mc.isPaused() || !mc.isWindowActive()) {
            lastFrameNs = 0;
            return;
        }
        long now = System.nanoTime();
        long took = lastFrameNs == 0 ? 0 : now - lastFrameNs;
        lastFrameNs = now;
        if (WATCH.frame(took, ConstellationClient.patchOpen()) && ClientDisplayConfig.mayOfferFasterSky()) offer(mc);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        WATCH.reset();
        lastFrameNs = 0;
        ChatClickTokens.clear(CLICK_ACTION);
    }

    private static void offer(Minecraft mc) {
        offered = true;
        LOGGER.info("[DungeonTrain] The perk sky slowed the game: offering Faster sky");
        mc.gui.getChat().addMessage(offerLine());
        PerfHelpClient.advised(PerfSource.FASTER_SKY, List.of(PerfTip.FASTER_SKY));
    }

    static Component offerLine() {
        String token = ChatClickTokens.mint(CLICK_ACTION, OFFER_ID, TOKEN_TTL_MS);
        return Component.translatable(KEY + "offer").withStyle(ChatFormatting.YELLOW)
            .append(" ").append(button(STEP_ON, token, ChatFormatting.GREEN))
            .append(" ").append(button(STEP_NO, token, ChatFormatting.GRAY));
    }

    private static Component button(String step, String token, ChatFormatting colour) {
        return Component.literal("[").append(Component.translatable(KEY + step)).append("]")
            .withStyle(s -> s.withColor(colour).withBold(true)
                .withClickEvent(ChatClick.event(CLICK_ACTION, step, token))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable(KEY + step + ".tip"))));
    }

    /** Wire the buttons ({@code DungeonTrainClient.clientSetup}). */
    public static void registerClicks() {
        ChatClickActions.register(CLICK_ACTION, args -> {
            if (!isAnswer(args)) return;
            boolean allowed = ChatClickTokens.consume(CLICK_ACTION, OFFER_ID, args.get(1));
            say(allowed ? answer(args.get(0)) : "expired");
        });
    }

    /** {@code [step, token]} with a step this line prints. Pure. */
    static boolean isAnswer(List<String> args) {
        return args.size() == 2 && !args.get(1).isEmpty()
            && (STEP_ON.equals(args.get(0)) || STEP_NO.equals(args.get(0)));
    }

    /** Does what the button says, and returns the reply's key. */
    private static String answer(String step) {
        if (STEP_ON.equals(step)) {
            PerfHelpClient.clicked(PerfTip.FASTER_SKY.id());
            ClientDisplayConfig.setFasterSky(true);
            return "turned_on";
        }
        PerfHelpClient.declined(PerfSource.FASTER_SKY);
        ClientDisplayConfig.stopOfferingFasterSky();
        return "declined";
    }

    private static void say(String reply) {
        Minecraft.getInstance().gui.getChat().addMessage(Component.translatable(KEY + reply).withStyle(ChatFormatting.GRAY));
    }
}
