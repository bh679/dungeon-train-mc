package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.photo.album.AlbumOwnership;
import games.brennan.dungeontrain.net.AlbumVotePacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import io.github.mortuusars.exposure.client.gui.screen.album.AlbumViewScreen;
import io.github.mortuusars.exposure.client.gui.screen.album.AlbumViewScreen.AlbumAccess;
import io.github.mortuusars.exposure.client.gui.screen.album.AlbumViewScreen.PageContent;
import io.github.mortuusars.exposure.client.gui.screen.album.ChildPhotographScreen;
import io.github.mortuusars.exposure.client.gui.screen.album.LecternAlbumScreen;
import io.github.mortuusars.exposure.client.gui.screen.album.PhotographSlotWidget;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The vote page of a found album (another player's, read-only): the page after its last photo, where
 * the train asks how it was. The album's half of {@link BookVoteClientEvents}, and built the same way —
 * Exposure is handed one extra EMPTY page and everything on it is drawn here, after the screen.
 *
 * <p>A thumb, or <b>Y</b>/<b>N</b> from any page, votes at once: the {@link AlbumVotePacket} goes out,
 * the album closes (and burns, {@link FoundAlbumClientEvents}) and the train answers in chat. Closing
 * without voting registers nothing. Your own album, and an album on a lectern, get no page.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class AlbumVoteClientEvents {

    // Exposure's album art (AlbumViewScreen#init): 298x188, centred on the screen.
    private static final int ALBUM_WIDTH = 298;
    private static final int ALBUM_HEIGHT = 188;
    // The paper of each half, album-local.
    private static final int LEFT_PAPER_X1 = 7;
    private static final int LEFT_PAPER_X2 = 146;
    private static final int RIGHT_PAPER_X1 = 152;
    private static final int RIGHT_PAPER_X2 = 291;
    private static final int PAPER_Y1 = 6;
    private static final int PAPER_Y2 = 181;
    // Centre of each half's photo column.
    private static final int LEFT_CENTER_X = 79;
    private static final int RIGHT_CENTER_X = 219;
    private static final int TEXT_WIDTH = 114;
    private static final int PREFIX_DY = 36;
    private static final int PROMPT_DY = PREFIX_DY + 12;
    private static final int BUTTON_SIZE = 18;
    private static final int BUTTONS_DY = 88;
    private static final int BUTTON_GAP = 20;
    private static final int LABELS_DY = BUTTONS_DY + BUTTON_SIZE + 6;

    // The book vote page's palette.
    private static final int DIM_COLOR = 0x5A48220A;
    private static final int COLOR_PREFIX = 0x5C2C0E;
    private static final int COLOR_TEXT = 0x0C0602;

    private static final int PROMPT_COUNT = 5;
    private static final int RESPONSE_COUNT = 5;         // per answer (yes / no)
    private static final int GENERAL_RESPONSE_COUNT = 10; // the book page's, shared
    private static final String KEY = "gui.dungeontrain.album_vote.";
    private static final String BOOK_KEY = "gui.dungeontrain.book_vote.";

    private static final ResourceLocation UP_SPRITE = sprite("thumbs_up");
    private static final ResourceLocation UP_HIGHLIGHTED_SPRITE = sprite("thumbs_up_highlighted");
    private static final ResourceLocation DOWN_SPRITE = sprite("thumbs_down");
    private static final ResourceLocation DOWN_HIGHLIGHTED_SPRITE = sprite("thumbs_down_highlighted");

    /** The found album on screen, or null. Kept while one of its photos is zoomed into. */
    private static AlbumViewScreen screen;
    private static AlbumVotePage page;
    private static int promptIndex = 1;

    private AlbumVoteClientEvents() {}

    private static ResourceLocation sprite(String name) {
        return ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "widget/" + name);
    }

    /**
     * Give a found album its extra page. Here, ahead of {@code init}, because {@code setAlbumAccess}
     * rounds an odd page count down to whole spreads while {@code init} rounds it up.
     */
    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (!(event.getScreen() instanceof AlbumViewScreen album) || album == screen) return; // back from a zoomed photo
        reset();
        if (album instanceof LecternAlbumScreen) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        ItemStack held = foundInHand(player);
        UUID owner = AlbumOwnership.foundOwner(held).orElse(null);
        if (owner == null || owner.equals(player.getUUID())) return;

        List<PageContent> pages = withoutTrailingBlanks(album.getPages());
        if (pages.isEmpty()) return;
        screen = album;
        page = AlbumVotePage.after(pages.size());
        promptIndex = Math.floorMod((owner + ":" + AlbumOwnership.foundIndex(held)).hashCode(), PROMPT_COUNT) + 1;
        List<PageContent> withVote = new ArrayList<>(pages);
        withVote.add(PageContent.EMPTY);
        album.setAlbumAccess(new AlbumAccess(List.copyOf(withVote)));
    }

    /** The found album the server will read too ({@code FoundAlbums#vote}): main hand first. */
    private static ItemStack foundInHand(LocalPlayer player) {
        ItemStack main = player.getMainHandItem();
        return AlbumOwnership.foundOwner(main).isPresent() ? main : player.getOffhandItem();
    }

    private static List<PageContent> withoutTrailingBlanks(List<PageContent> pages) {
        int end = pages.size();
        while (end > 0 && pages.get(end - 1).photograph().isEmpty() && pages.get(end - 1).note().getString().isBlank()) end--;
        return pages.subList(0, end);
    }

    /** The vote page has no photo: hide Exposure's empty photo slot under it. */
    @SubscribeEvent
    public static void onScreenRenderPre(ScreenEvent.Render.Pre event) {
        if (!isOurs(event.getScreen())) return;
        int middle = screen.width / 2;
        for (GuiEventListener child : screen.children()) {
            if (child instanceof PhotographSlotWidget slot) {
                slot.visible = !(onVoteSpread() && (slot.getX() > middle) == page.onRight());
            }
        }
    }

    @SubscribeEvent
    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        if (!isOurs(event.getScreen()) || !onVoteSpread()) return;
        GuiGraphics gfx = event.getGuiGraphics();
        Font font = Minecraft.getInstance().font;
        int left = left();
        int top = top();
        gfx.fill(left + (page.onRight() ? RIGHT_PAPER_X1 : LEFT_PAPER_X1), top + PAPER_Y1,
            left + (page.onRight() ? RIGHT_PAPER_X2 : LEFT_PAPER_X2), top + PAPER_Y2, DIM_COLOR);

        centered(gfx, font, Component.translatable(BOOK_KEY + "ask_prefix").getVisualOrderText(), centerX(), top + PREFIX_DY, COLOR_PREFIX);
        int y = top + PROMPT_DY;
        for (FormattedCharSequence line : font.split(Component.translatable(KEY + "prompt." + promptIndex), TEXT_WIDTH)) {
            centered(gfx, font, line, centerX(), y, COLOR_TEXT);
            y += font.lineHeight;
        }

        boolean upLit = inButton(upX(), event.getMouseX(), event.getMouseY());
        boolean downLit = inButton(downX(), event.getMouseX(), event.getMouseY());
        gfx.blitSprite(upLit ? UP_HIGHLIGHTED_SPRITE : UP_SPRITE, upX(), top + BUTTONS_DY, BUTTON_SIZE, BUTTON_SIZE);
        gfx.blitSprite(downLit ? DOWN_HIGHLIGHTED_SPRITE : DOWN_SPRITE, downX(), top + BUTTONS_DY, BUTTON_SIZE, BUTTON_SIZE);
        centered(gfx, font, Component.translatable(BOOK_KEY + "approve").getVisualOrderText(), upX() + BUTTON_SIZE / 2, top + LABELS_DY, COLOR_TEXT);
        centered(gfx, font, Component.translatable(BOOK_KEY + "reject").getVisualOrderText(), downX() + BUTTON_SIZE / 2, top + LABELS_DY, COLOR_TEXT);
    }

    private static void centered(GuiGraphics gfx, Font font, FormattedCharSequence text, int x, int y, int color) {
        gfx.drawString(font, text, x - font.width(text) / 2, y, color, false);
    }

    @SubscribeEvent
    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!isOurs(event.getScreen()) || !onVoteSpread() || event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return;
        boolean up = inButton(upX(), event.getMouseX(), event.getMouseY());
        if (!up && !inButton(downX(), event.getMouseX(), event.getMouseY())) return;
        event.setCanceled(true);
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        vote(up);
    }

    /** Y/N from any page. */
    @SubscribeEvent
    public static void onKeyPressed(ScreenEvent.KeyPressed.Post event) {
        if (!isOurs(event.getScreen())) return;
        int key = event.getKeyCode();
        if (key == GLFW.GLFW_KEY_Y || key == GLFW.GLFW_KEY_N) vote(key == GLFW.GLFW_KEY_Y);
    }

    /** Done with the album once neither it nor one of its photos is up (as {@link FoundAlbumClientEvents}). */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (screen == null) return;
        Screen shown = Minecraft.getInstance().screen;
        if (shown != screen && !(shown instanceof ChildPhotographScreen)) reset();
    }

    /** Send the vote ahead of the close that burns the album, close it, and have the train answer. */
    private static void vote(boolean liked) {
        DungeonTrainNet.sendToServer(new AlbumVotePacket(liked));
        reset();
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(null);
        if (mc.player == null) return;
        int pick = mc.player.getRandom().nextInt(RESPONSE_COUNT + GENERAL_RESPONSE_COUNT);
        String key = pick < RESPONSE_COUNT
            ? KEY + "response." + (liked ? "yes." : "no.") + (pick + 1)
            : BOOK_KEY + "response.general." + (pick - RESPONSE_COUNT + 1);
        mc.player.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.GRAY), false);
    }

    private static boolean isOurs(Screen shown) {
        return screen != null && shown == screen;
    }

    private static boolean onVoteSpread() {
        return screen.getCurrentSpreadIndex() == page.spread();
    }

    private static int left() {
        return (screen.width - ALBUM_WIDTH) / 2;
    }

    private static int top() {
        return (screen.height - ALBUM_HEIGHT) / 2;
    }

    private static int centerX() {
        return left() + (page.onRight() ? RIGHT_CENTER_X : LEFT_CENTER_X);
    }

    private static int upX() {
        return centerX() - BUTTON_SIZE - BUTTON_GAP / 2;
    }

    private static int downX() {
        return centerX() + BUTTON_GAP / 2;
    }

    private static boolean inButton(int buttonX, double x, double y) {
        int buttonY = top() + BUTTONS_DY;
        return x >= buttonX && x < buttonX + BUTTON_SIZE && y >= buttonY && y < buttonY + BUTTON_SIZE;
    }

    private static void reset() {
        screen = null;
        page = null;
        promptIndex = 1;
    }
}
