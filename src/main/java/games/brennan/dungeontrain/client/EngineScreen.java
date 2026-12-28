package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.engine.EngineMenu;
import games.brennan.dungeontrain.client.engine.LogbookButton;
import games.brennan.dungeontrain.client.engine.LogbookPanel;
import games.brennan.dungeontrain.config.LogbookClientConfig;
import games.brennan.dungeontrain.narrative.PluralRules;
import games.brennan.dungeontrain.train.engine.DriftEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;

import java.util.List;

/**
 * The Drifting Engine Block screen: under the title, the drifting carriage the engine is in, by its name
 * id, and under that the world it is from, by whoever placed the engine (blank when nobody is known), so
 * an engine that drifted in from another world reads as theirs; then the coal slot and this engine's gauge side by side, and under them how many more worlds this
 * engine's coal lasts, plus, when other engines in the carriage hold coal too, how far all of them carry
 * it. With no carriage the fuel lines give way to a line saying so: fuel only matters to a carriage.
 *
 * <p>In a carriage, the book in the corner opens its Logbook ({@link LogbookPanel}) beside the window.</p>
 */
public class EngineScreen extends AbstractContainerScreen<EngineMenu> {

    private static final ResourceLocation TEXTURE =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "textures/gui/container/drifting_engine_block.png");

    /**
     * Gauge fill inside the trough beside the coal slot, centred on the slot's row. Banked coal fills it
     * in ember; coal put in this world carries on from there in a lighter ember, so both read as fuel
     * while showing which part can still be taken back. Both sprites span the full width, so the light
     * part picks up the gradient where the banked part leaves off.
     */
    private static final int GAUGE_X = 37, GAUGE_Y = 25 + EngineMenu.CARRIAGE_LINE_H, GAUGE_W = 130, GAUGE_H = 5;
    private static final int GAUGE_FILL_U = 0, GAUGE_FILL_V = 200, GAUGE_INPUT_V = 206;
    /**
     * The status line, under the slot row at the full width of the panel: lined up with the title and the
     * inventory label, and wide enough that "It recognises no carriage here" stays on one line.
     */
    private static final int TEXT_X = 8, STATUS_Y = 42 + EngineMenu.CARRIAGE_LINE_H, TEXT_WIDTH = 160;
    private static final int TEXT_COLOUR = 0x404040;
    /**
     * The carriage line, one line under the title, and the placer line under it, both in the lighter grey a
     * label's detail takes.
     */
    private static final int CARRIAGE_Y_BELOW_TITLE = 10, PLACED_BY_Y_BELOW_TITLE = 20, CARRIAGE_COLOUR = 0x808080;
    /** The Logbook button's corner of the window. */
    private static final int BOOK_X = 150, BOOK_Y = 5;

    /** Kept across a window resize, so the list stays where it was scrolled to. */
    private final LogbookPanel logbook;
    private LogbookButton bookButton;

    public EngineScreen(EngineMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        logbook = new LogbookPanel(TEXTURE, menu.logbook(), LogbookClientConfig.open());
        imageHeight = 166 + EngineMenu.CARRIAGE_LINE_H;
        inventoryLabelY = imageHeight - 94;
    }

    @Override
    protected void init() {
        super.init();
        EmptyCoalIcon.refresh();
        if (!menu.inCarriage()) return;
        bookButton = addRenderableWidget(new LogbookButton(leftPos + BOOK_X, topPos + BOOK_Y, menu.logbook().size(), logbook::isOpen, () -> {
            logbook.toggle();
            LogbookClientConfig.setOpen(logbook.isOpen());
            arrange();
        }));
        arrange();
    }

    /** Put the window, its book button and the Logbook where they go with the Logbook open or closed. */
    private void arrange() {
        leftPos = logbook.windowLeft(imageWidth, width);
        bookButton.setX(leftPos + BOOK_X);
        logbook.layout(font, leftPos, topPos, imageWidth, imageHeight, width);
    }

    /** Whether the Logbook is drawn over ({@code x}, {@code y}), so nothing under it may answer the mouse. */
    private boolean onLogbook(double x, double y) {
        return menu.inCarriage() && logbook.contains(x, y);
    }

    /** What the Logbook covers outside the window, for JEI. */
    public List<Rect2i> extraAreas() {
        return menu.inCarriage() ? logbook.area() : List.of();
    }

    @Override
    protected boolean isHovering(int x, int y, int width, int height, double mouseX, double mouseY) {
        return !onLogbook(mouseX, mouseY) && super.isHovering(x, y, width, height, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!onLogbook(mouseX, mouseY)) return super.mouseClicked(mouseX, mouseY, button);
        logbook.press(mouseX, mouseY, button);
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return logbook.drag(mouseY) || super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return logbook.release() || super.mouseReleased(mouseX, mouseY, button);
    }

    /** The Logbook is part of the screen: letting go of a stack over it keeps it in hand rather than throwing it. */
    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int left, int top, int button) {
        return !onLogbook(mouseX, mouseY) && super.hasClickedOutside(mouseX, mouseY, left, top, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!onLogbook(mouseX, mouseY)) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        logbook.scroll(scrollY);
        return true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        if (menu.inCarriage()) logbook.render(graphics, font);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        graphics.blit(TEXTURE, x, y, 0, 0, imageWidth, imageHeight);
        if (menu.getSlot(0).getItem().isEmpty()) EmptyCoalIcon.draw(graphics, x + EngineMenu.COAL_X, y + EngineMenu.COAL_Y);
        int banked = gaugeWidth(menu.banked());
        int total = gaugeWidth(menu.coal());
        if (banked > 0) {
            graphics.blit(TEXTURE, x + GAUGE_X, y + GAUGE_Y, GAUGE_FILL_U, GAUGE_FILL_V, banked, GAUGE_H);
        }
        if (total > banked) {
            graphics.blit(TEXTURE, x + GAUGE_X + banked, y + GAUGE_Y, GAUGE_FILL_U + banked, GAUGE_INPUT_V,
                    total - banked, GAUGE_H);
        }
    }

    /**
     * Pixels of gauge for {@code coal}, out of {@link DriftEngine#MAX_COAL}: at least one for any coal at
     * all, so a single lump still shows, and full for an engine fed above the cap before it came down.
     */
    private static int gaugeWidth(int coal) {
        if (coal <= 0) return 0;
        return Math.min(GAUGE_W, Math.max(1, Math.round(GAUGE_W * (coal / (float) DriftEngine.MAX_COAL))));
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, shownTitle(), titleLabelX, titleLabelY, TEXT_COLOUR, false);
        graphics.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, TEXT_COLOUR, false);
        graphics.drawString(font, carriageLine(menu.carriageId()), titleLabelX, titleLabelY + CARRIAGE_Y_BELOW_TITLE,
                CARRIAGE_COLOUR, false);
        Component placedBy = placedByLine(menu.placedBy(), menu.placedByYou());
        if (placedBy != null) {
            graphics.drawString(font, placedBy, titleLabelX, titleLabelY + PLACED_BY_Y_BELOW_TITLE, CARRIAGE_COLOUR, false);
        }
        List<FormattedCharSequence> lines = new java.util.ArrayList<>();
        if (!menu.inCarriage()) {
            // No carriage: nothing for the fuel to carry anywhere.
            lines.addAll(font.split(Component.translatable("gui.dungeontrain.engine_block.no_carriage"), TEXT_WIDTH));
        } else {
            int own = menu.coal();
            int carriage = menu.carriageCoal();
            lines.addAll(font.split(status(own, carriage), TEXT_WIDTH));
            // Other engines in the carriage hold coal too: say how far all of them carry it.
            if (carriage > own) {
                lines.addAll(font.split(Component.translatable("gui.dungeontrain.engine_block.carriage", carriage), TEXT_WIDTH));
            }
        }
        for (int i = 0; i < lines.size(); i++) {
            graphics.drawString(font, lines.get(i), TEXT_X, STATUS_Y + i * (font.lineHeight + 1), TEXT_COLOUR, false);
        }
    }

    /** The title, cut short in the languages where it would run under the Logbook button. */
    private Component shownTitle() {
        int room = BOOK_X - titleLabelX - 2;
        if (!menu.inCarriage() || font.width(title) <= room) return title;
        return Component.literal(font.plainSubstrByWidth(title.getString(), room - font.width("...")) + "...");
    }

    /** The line under the title: the carriage's name id (never translated), or that there is none. */
    private static Component carriageLine(String carriageId) {
        return carriageId.isEmpty()
                ? Component.translatable("gui.dungeontrain.engine_block.carriage_not_found")
                : Component.translatable("gui.dungeontrain.engine_block.carriage_id", carriageId);
    }

    /** The line under the carriage: who placed the engine (a player name, never translated), or null when unknown. */
    private static Component placedByLine(String placedBy, boolean placedByYou) {
        if (placedBy.isEmpty()) return null;
        return placedByYou
                ? Component.translatable("gui.dungeontrain.engine_block.placed_by_you")
                : Component.translatable("gui.dungeontrain.engine_block.placed_by", placedBy);
    }

    /** This engine's line: the worlds its own coal lasts, or spent while others still burn, or the end of the line. */
    private static Component status(int own, int carriage) {
        if (own <= 0) {
            return Component.translatable(carriage > 0 ? "gui.dungeontrain.engine_block.spent" : "gui.dungeontrain.engine_block.empty");
        }
        String locale = Minecraft.getInstance().getLanguageManager().getSelected();
        return PluralRules.clause(locale, "gui.dungeontrain.engine_block.worlds", own);
    }
}
