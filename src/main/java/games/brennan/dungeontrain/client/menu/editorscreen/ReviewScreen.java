package games.brennan.dungeontrain.client.menu.editorscreen;

import games.brennan.dungeontrain.client.EditorUndoHotkeyClient;
import games.brennan.dungeontrain.client.menu.CommandMenuKeyBindings;
import games.brennan.dungeontrain.client.menu.HotbarPassthrough;
import games.brennan.dungeontrain.client.review.ReviewAction;
import games.brennan.dungeontrain.client.review.ReviewActions;
import games.brennan.dungeontrain.client.review.ReviewClientState;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * What X opens during a review, whatever the menu is set to otherwise: the {@link ReviewPane} and nothing else.
 *
 * <p>A screen of its own rather than one more tab of {@link EditorGuiScreen}: none of that screen's tabs,
 * filters or selection mean anything here, and its habit of jumping to the plot being stood in would take
 * the player off this page. It shuts itself when the review ends.</p>
 */
public final class ReviewScreen extends Screen {

    private static final float NANOS_PER_SECOND = 1.0E9F;

    private final ReviewPane pane = new ReviewPane();
    private final OrbitState orbit = new OrbitState();
    private long lastFrameNanos;
    private int shownId;

    private ReviewScreen() {
        super(Component.translatable(EditorScreenLang.REVIEW_TITLE));
    }

    public static void open() {
        Minecraft.getInstance().setScreen(new ReviewScreen());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (!ReviewClientState.active()) onClose();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, EditorGuiScreen.SCREEN_DIM);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int currentId = ReviewClientState.snapshot().currentId();
        if (currentId != shownId) {
            shownId = currentId;
            orbit.reset();
        }
        orbit.advance(frameSeconds());
        pane.render(g, this.font, ClientDisplayConfig.getEditorScreenTheme(), this.width, this.height, orbit.yaw(),
            mouseX, mouseY);
        EditorPane.Tooltip tip = pane.tooltipAt(mouseX, mouseY);
        if (!tip.isEmpty()) g.renderTooltip(this.font, Component.literal(tip.lines().get(0)), mouseX, mouseY);
    }

    private float frameSeconds() {
        long now = System.nanoTime();
        long previous = lastFrameNanos;
        lastFrameNanos = now;
        return previous == 0L ? 0.0F : Math.min((now - previous) / NANOS_PER_SECOND, EditorGuiScreen.MAX_FRAME_SECONDS);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return super.mouseClicked(mouseX, mouseY, button);
        if (pane.overModel(mouseX, mouseY)) {
            orbit.beginDrag();
            return true;
        }
        ReviewPane.Hit hit = pane.hitAt(mouseX, mouseY);
        if (hit.jumpTo() > 0) ReviewActions.jump(hit.jumpTo());
        hit.action().ifPresent(this::press);
        return true;
    }

    private void press(ReviewAction action) {
        if (ReviewActions.press(action) && action.closesMenu()) onClose();
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!orbit.isDragging()) return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        orbit.drag((float) dragX);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!orbit.isDragging()) return super.mouseReleased(mouseX, mouseY, button);
        orbit.endDrag();
        return true;
    }

    /** The wheel scrolls the list; anywhere else it reaches the hotbar, as on the editor's own screen. */
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0 && pane.active() && pane.scrollBy(mouseX, mouseY, scrollY > 0 ? -1 : 1)) return true;
        return HotbarPassthrough.scroll(this.minecraft, scrollY)
            || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (CommandMenuKeyBindings.TOGGLE.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        if (EditorUndoHotkeyClient.isTestKey(keyCode, scanCode)) {
            ReviewActions.press(ReviewAction.REROLL);
            return true;
        }
        return HotbarPassthrough.key(this.minecraft, keyCode, scanCode) || super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void removed() {
        super.removed();
        pane.clear();
    }
}
