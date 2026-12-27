package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;

/**
 * On the pause menu, between "Game Menu" and Back to Game, while this player is live: how long until
 * their Live Eye is offered to viewers, as a time over a draining bar, then "on offer" over a full green one.
 * Never touches the button: on a short window the text, bar and title all move up instead ({@link #place}).
 * The clock is {@link LiveEyeAfkOffer}'s; a full bar is {@link LiveEyeAwayTime#MAX_MS}.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class LiveEyePauseBar {

    static final String COUNTDOWN_KEY = "gui.dungeontrain.live.pause_offer.countdown";
    static final String ON_OFFER_KEY = "gui.dungeontrain.live.pause_offer.on_offer";

    private static final Component BACK_TO_GAME = Component.translatable("menu.returnToGame");
    /** Where vanilla draws the "Game Menu" title. */
    static final int TITLE_TOP = 40;
    /** Where the text goes when there is room to spare. */
    static final int ROOMY_TEXT_TOP = 57;
    private static final int TITLE_TO_TEXT = 2;
    private static final int TEXT_TO_BAR = 1;
    static final int BAR_TO_BUTTON = 4;
    private static final int MAX_BAR_WIDTH = 160;
    static final int BAR_HEIGHT = 5;

    private static final int TEXT = 0xFFFFFFFF;
    private static final int OUTLINE = 0xFF000000;
    private static final int TROUGH = 0xFF222222;
    private static final int COUNTING = 0xFFFFFF55;
    private static final int ON_OFFER = 0xFF55FF55;

    private LiveEyePauseBar() {}

    /** The top of each piece, in GUI pixels. */
    record Place(int titleTop, int textTop, int barTop) {}

    /** Moves the title before the screen paints, so the two passes agree in the same frame. */
    @SubscribeEvent
    public static void onRenderPre(ScreenEvent.Render.Pre event) {
        if (!(event.getScreen() instanceof PauseScreen screen) || LiveEyeAfkOffer.pauseView() == null) return;
        Place place = placeOn(screen);
        if (place == null) return;
        for (GuiEventListener listener : screen.children()) {
            if (listener instanceof StringWidget title && title.getMessage().equals(screen.getTitle())) {
                title.setY(place.titleTop());
            }
        }
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof PauseScreen screen)) return;
        LiveEyeAfkOffer.PauseView view = LiveEyeAfkOffer.pauseView();
        if (view == null) return;
        Place place = placeOn(screen);
        if (place == null) return;
        draw(event.getGuiGraphics(), Minecraft.getInstance().font, view, screen.width, place);
    }

    /**
     * Measured up from the button, so the bar always ends {@link #BAR_TO_BUTTON} above it; the title only
     * leaves its usual place when the text needs the room. Pure.
     */
    static Place place(int buttonTop, int lineHeight) {
        int highestSafe = buttonTop - BAR_TO_BUTTON - BAR_HEIGHT - TEXT_TO_BAR - lineHeight;
        int textTop = Math.min(ROOMY_TEXT_TOP, highestSafe);
        int titleTop = Math.min(TITLE_TOP, textTop - TITLE_TO_TEXT - lineHeight);
        return new Place(titleTop, textTop, textTop + lineHeight + TEXT_TO_BAR);
    }

    /** Narrower on a narrow screen, where the live picture in the top right would cover its end. Pure. */
    static int barWidth(int screenWidth) {
        return Math.min(MAX_BAR_WIDTH, screenWidth * 3 / 8);
    }

    /** Null on the F3+Esc pause, or when another mod has taken Back to Game away: then nothing is drawn. */
    @Nullable
    private static Place placeOn(PauseScreen screen) {
        if (!screen.showsPauseMenu()) return null;
        for (GuiEventListener listener : screen.children()) {
            if (listener instanceof Button button && BACK_TO_GAME.equals(button.getMessage())) {
                return place(button.getY(), Minecraft.getInstance().font.lineHeight);
            }
        }
        return null;
    }

    private static void draw(GuiGraphics graphics, Font font, LiveEyeAfkOffer.PauseView view, int width, Place place) {
        Component text = view.onOffer()
            ? Component.translatable(ON_OFFER_KEY)
            : Component.translatable(COUNTDOWN_KEY,
                Component.literal(LiveEyeAwayTime.clock(view.leftMs())).withStyle(ChatFormatting.YELLOW));
        graphics.drawCenteredString(font, text, width / 2, place.textTop(), TEXT);

        int barWidth = barWidth(width);
        int left = (width - barWidth) / 2;
        int barTop = place.barTop();
        int inner = barWidth - 2;
        double fraction = view.onOffer() ? 1.0 : LiveEyeAwayTime.fraction(view.leftMs());
        graphics.fill(left, barTop, left + barWidth, barTop + BAR_HEIGHT, OUTLINE);
        graphics.fill(left + 1, barTop + 1, left + 1 + inner, barTop + BAR_HEIGHT - 1, TROUGH);
        graphics.fill(left + 1, barTop + 1, left + 1 + (int) Math.round(inner * fraction),
            barTop + BAR_HEIGHT - 1, view.onOffer() ? ON_OFFER : COUNTING);
    }
}
