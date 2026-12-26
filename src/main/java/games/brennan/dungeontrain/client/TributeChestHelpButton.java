package games.brennan.dungeontrain.client;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * The small "?" in the Tribute Chest screen's title row. Hovering it says where the chest's items go:
 * the train's Tribute Vaults pay out of it. Clicking does nothing; it is a tooltip anchor, not an action.
 * The Dungeon Chest screen has one too, with its own tip ({@code client.dungeonchest.DungeonChestScreen}).
 *
 * <p>Drawn with {@link GuiGraphics#fill} as a raised button in vanilla's container greys, so it needs no
 * texture and sits in the chest frame like part of it. Dark green until this player has read the tip once
 * ({@link ReadTimer}, remembered by {@link SeenOnceMarker#tributeChestHelp()}), darker grey from then on.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class TributeChestHelpButton extends AbstractWidget {

    /** The same size as Nemo's Inventory Sorting's buttons, which share the row. */
    public static final int SIZE = 11;

    static final String HELP_KEY = "gui.dungeontrain.tribute_chest.help";

    private static final int EDGE = 0xFF000000;
    private static final Colours UNREAD = new Colours(0xFF3F6140, 0xFF7A9C7A, 0xFF263B27);
    private static final Colours READ = new Colours(0xFF4A4A4A, 0xFF7D7D7D, 0xFF2B2B2B);
    private static final int GLYPH = 0xFFFFFFFF;
    /** Vanilla's hovered-button text colour. */
    private static final int GLYPH_HOVER = 0xFFFFFFA0;

    /** Remembers whether this button's tip has ever been read. */
    private final SeenOnceMarker marker;
    private final ReadTimer timer;

    public TributeChestHelpButton(int x, int y) {
        this(x, y, HELP_KEY, SeenOnceMarker.tributeChestHelp());
    }

    /** The same "?" on another chest's screen, with its own tip ({@code helpKey}) and its own {@code marker}. */
    public TributeChestHelpButton(int x, int y, String helpKey, SeenOnceMarker marker) {
        super(x, y, SIZE, SIZE, Component.translatable(helpKey));
        this.marker = marker;
        this.timer = new ReadTimer(!marker.isFirstEver());
        setTooltip(Tooltip.create(Component.translatable(helpKey)));
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (timer.update(tipShowing(), Util.getMillis())) marker.markSeen();
        draw(g, getX(), getY(), !timer.showsRead(), isHovered());
    }

    /**
     * The button's face at {@code (x0, y0)}, {@link #SIZE} square: dark green while {@code unread}, else grey.
     * Also drawn by {@link EnderChestTributeHintClient}, so the game's two "?"s look alike.
     */
    static void draw(GuiGraphics g, int x0, int y0, boolean unread, boolean hovered) {
        Colours colours = unread ? UNREAD : READ;
        int x1 = x0 + SIZE;
        int y1 = y0 + SIZE;
        // A raised button: black outline with its corners left off, lit top-left, shaded bottom-right.
        g.fill(x0 + 1, y0, x1 - 1, y1, EDGE);
        g.fill(x0, y0 + 1, x1, y1 - 1, EDGE);
        g.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, colours.shade());
        g.fill(x0 + 1, y0 + 1, x1 - 2, y1 - 2, colours.light());
        g.fill(x0 + 2, y0 + 2, x1 - 2, y1 - 2, colours.face());
        // The game's own "?" (5x7 pixels), centred on the 7x7 face; yellow on hover, as vanilla buttons do.
        Font font = Minecraft.getInstance().font;
        g.drawString(font, "?", x0 + 3, y0 + 2, hovered ? GLYPH_HOVER : GLYPH, false);
    }

    /** When vanilla shows a widget's tooltip: under the mouse, or reached with the keyboard. */
    private boolean tipShowing() {
        return isHovered() || isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard();
    }

    /** Silent: the button has no action, so a click sound would promise one. */
    @Override
    public void playDownSound(SoundManager soundManager) {
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        defaultButtonNarrationText(out);
    }

    private record Colours(int face, int light, int shade) {
    }

    /**
     * Tells reading the tip from brushing past it: the tip has to stay up for {@link #READ_MILLIS} in one go.
     * The button keeps its unread colour until the tip goes away, so it doesn't change mid-read.
     */
    static final class ReadTimer {
        static final long READ_MILLIS = 1000L;
        private static final long NOT_SHOWING = -1L;

        private boolean read;
        private boolean showsRead;
        private long shownSince = NOT_SHOWING;

        ReadTimer(boolean alreadyRead) {
            this.read = alreadyRead;
            this.showsRead = alreadyRead;
        }

        /** Call every frame. True once only: on the frame the tip counts as read. */
        boolean update(boolean tipShowing, long nowMillis) {
            if (!tipShowing) {
                shownSince = NOT_SHOWING;
                showsRead = read;
                return false;
            }
            if (shownSince == NOT_SHOWING) shownSince = nowMillis;
            if (read || nowMillis - shownSince < READ_MILLIS) return false;
            read = true;
            return true;
        }

        boolean showsRead() {
            return showsRead;
        }
    }
}
