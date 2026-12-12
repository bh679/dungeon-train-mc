package games.brennan.dungeontrain.client;

import com.mojang.blaze3d.systems.RenderSystem;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.report.ReportReasonPicker;
import games.brennan.dungeontrain.client.report.ReportReasonTrees;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.PhotoReportPacket;
import io.github.mortuusars.exposure.client.gui.screen.PhotographScreen;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;


/**
 * The report flag on a found photo, and the reason picker it opens. The flag sits after the {@code X}
 * in {@link PhotoTributeButtons}' row, faded until hovered so it doesn't compete with Tribute and Close.
 *
 * <p>The picker is drawn inside Exposure's {@link PhotographScreen}, not as a screen of its own:
 * opening another screen would close the photo, which counts the view and burns it before the
 * player has picked a reason. While it is open this class takes every click, scroll and key the photo
 * screen would get.</p>
 *
 * <p>The picker itself is the shared {@link ReportReasonPicker}, fed {@link ReportReasonTrees#photo()}:
 * "Text with an inappropriate message" ›, "Hate symbol" and "Something else" ›, each › page listing the
 * moderation topics. Report sends the picked reason and closes the photo; the normal close path counts
 * the view and burns it. Book reports are a separate control and are unaffected.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PhotoReportOverlay {

    /** Width the flag takes in the button row. */
    public static final int FLAG_SIZE = 20;
    private static final int SPRITE_SIZE = 18;
    private static final float FLAG_REST_ALPHA = 0.3F;

    private static final int RESPONSE_COUNT = 3;

    private static final ResourceLocation REPORT_SPRITE =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "widget/report");
    private static final ResourceLocation REPORT_HIGHLIGHTED_SPRITE =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "widget/report_highlighted");

    // --- render thread only ---
    private static Screen shownOn;
    private static FlagButton flag;
    private static final ReportReasonPicker PICKER = new ReportReasonPicker();

    private PhotoReportOverlay() {}

    /** Add the flag at {@code (x, y)} on a found photo's viewer. Called from {@link PhotoTributeButtons}. */
    static void attach(ScreenEvent.Init.Post event, Screen screen, int x, int y) {
        shownOn = screen;
        flag = new FlagButton(x, y, button -> PICKER.open(ReportReasonTrees.photoTitle(), ReportReasonTrees.photo(),
            PhotoReportOverlay::send));
        PICKER.close();
        event.addListener(flag);
    }

    private static boolean isOpen() {
        return shownOn != null && PICKER.isOpen();
    }

    private static void send(String reason) {
        Screen screen = shownOn;
        DungeonTrainNet.sendToServer(new PhotoReportPacket(reason));
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            int pick = player.getRandom().nextInt(RESPONSE_COUNT) + 1;
            player.displayClientMessage(Component.translatable("chat.dungeontrain.photo_report.response." + pick)
                .withStyle(ChatFormatting.GRAY), false);
        }
        // The report packet goes first, so the server reads the photo before the close burns it.
        if (screen != null) screen.onClose();
    }

    /** Drawn after {@link PhotoTributeButtons}' row, so the picker covers it. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRender(ScreenEvent.Render.Post event) {
        if (event.getScreen() != shownOn || flag == null) return;
        GuiGraphics g = event.getGuiGraphics();
        int mx = event.getMouseX();
        int my = event.getMouseY();
        if (!isOpen()) {
            flag.render(g, mx, my, event.getPartialTick());
            return;
        }
        PICKER.render(g, shownOn.width, shownOn.height, mx, my, event.getPartialTick());
    }

    /** While the picker is open it takes every click; a click off every button clears the selection. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMouseClicked(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getScreen() != shownOn || !isOpen()) return;
        event.setCanceled(true);
        PICKER.mouseClicked(event.getMouseX(), event.getMouseY(), event.getButton());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (event.getScreen() == shownOn && isOpen()) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (event.getScreen() == shownOn && isOpen()) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (event.getScreen() == shownOn && isOpen()) event.setCanceled(true);
    }

    /** Esc clears the selection, then steps back, then closes the picker; the photo stays open. Other keys do nothing. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (event.getScreen() != shownOn || !isOpen()) return;
        event.setCanceled(true);
        PICKER.keyPressed(event.getKeyCode());
    }

    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (event.getScreen() != shownOn) return;
        shownOn = null;
        flag = null;
        PICKER.close();
    }

    /** The book's report glyph, frameless: faint at rest, full on hover, with a tooltip. */
    private static final class FlagButton extends Button {

        private static final Component LABEL = Component.translatable("gui.dungeontrain.photo_report.tooltip");

        FlagButton(int x, int y, OnPress onPress) {
            super(x, y, FLAG_SIZE, FLAG_SIZE, LABEL, onPress, DEFAULT_NARRATION);
            setTooltip(Tooltip.create(LABEL));
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            boolean lit = isHoveredOrFocused();
            int inset = (FLAG_SIZE - SPRITE_SIZE) / 2;
            RenderSystem.enableBlend();
            g.setColor(1F, 1F, 1F, lit ? 1F : FLAG_REST_ALPHA);
            g.blitSprite(lit ? REPORT_HIGHLIGHTED_SPRITE : REPORT_SPRITE,
                getX() + inset, getY() + inset, SPRITE_SIZE, SPRITE_SIZE);
            g.setColor(1F, 1F, 1F, 1F);
        }
    }
}
