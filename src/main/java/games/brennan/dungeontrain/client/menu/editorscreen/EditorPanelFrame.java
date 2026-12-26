package games.brennan.dungeontrain.client.menu.editorscreen;

import games.brennan.dungeontrain.config.EditorScreenTheme;
import net.minecraft.client.gui.GuiGraphics;

/** The bevelled panel the editor's screens stand on, and the darker ones their columns sit in. */
final class EditorPanelFrame {

    private static final int BEVEL = 2;

    private EditorPanelFrame() {}

    static void draw(GuiGraphics g, InventoryEditorLayout.Rect p, EditorScreenTheme theme) {
        g.fill(p.x() - 1, p.y() - 1, p.right() + 1, p.bottom() + 1, theme.outline());
        g.fill(p.x(), p.y(), p.right(), p.bottom(), theme.panel());
        g.fill(p.x(), p.y(), p.right(), p.y() + BEVEL, theme.bevelLight());
        g.fill(p.x(), p.y(), p.x() + BEVEL, p.bottom(), theme.bevelLight());
        g.fill(p.x(), p.bottom() - BEVEL, p.right(), p.bottom(), theme.bevelDark());
        g.fill(p.right() - BEVEL, p.y(), p.right(), p.bottom(), theme.bevelDark());
    }

    /** A dark sub-panel behind {@code column}, a pixel wider than it on every side. */
    static void drawColumn(GuiGraphics g, InventoryEditorLayout.Rect column, EditorScreenTheme theme) {
        g.fill(column.x() - 1, column.y() - 1, column.right() + 1, column.bottom() + 1, theme.subPanel());
    }
}
