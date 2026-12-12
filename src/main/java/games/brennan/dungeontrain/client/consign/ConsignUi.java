package games.brennan.dungeontrain.client.consign;

import games.brennan.dungeontrain.market.MarketWire;
import games.brennan.dungeontrain.trader.consign.ConsignmentView;
import games.brennan.dungeontrain.trader.consign.ItemNames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Drawing helpers for the broker's window, in vanilla's flat GUI palette (as
 * {@code FreePlayEnderChestScreen} draws its wings), plus immediate-mode hot regions: each frame the
 * panes register what is clickable and what it says on hover, and the screen routes clicks and
 * tooltips through the regions of the frame just drawn.
 */
final class ConsignUi {

    static final int FACE = 0xFFC6C6C6;
    static final int OUTLINE = 0xFF000000;
    static final int LIGHT = 0xFFFFFFFF;
    static final int SHADE = 0xFF555555;
    static final int SLOT_BG = 0xFF8B8B8B;
    static final int SLOT_DARK = 0xFF373737;
    static final int ROW_FACE = 0xFFA8A8A8;
    static final int ROW_SELECTED = 0xFF8FA7C8;
    static final int ROW_LATE = 0xFFBEB8A4;
    static final int STRIP_FACE = 0xFFB8C9A8;
    static final int BOOK_FACE = 0xFFF4ECD8;
    static final int BOOK_EDGE = 0xFF7A5C3A;
    static final int TEXT = 0xFF404040;
    static final int TEXT_DIM = 0xFF6A6A6A;
    static final int TEXT_RED = 0xFF8A1F1F;
    static final int TEXT_GREEN = 0xFF2F6B12;
    static final int TEXT_BOOK = 0xFF3A2A1A;
    static final int ICON_FACE = 0xFF6F6F6F;
    static final int ICON_INACTIVE = 0xFF9A9A9A;

    private static final ResourceLocation BUTTON = ResourceLocation.withDefaultNamespace("widget/button");
    private static final ResourceLocation BUTTON_DISABLED = ResourceLocation.withDefaultNamespace("widget/button_disabled");
    private static final ResourceLocation BUTTON_HOVER = ResourceLocation.withDefaultNamespace("widget/button_highlighted");
    private static final ResourceLocation TRADE_ARROW = ResourceLocation.withDefaultNamespace("container/villager/trade_arrow");
    private static final ResourceLocation TRADE_ARROW_OUT = ResourceLocation.withDefaultNamespace("container/villager/trade_arrow_out_of_stock");
    private static final ResourceLocation SCROLLER = ResourceLocation.withDefaultNamespace("container/villager/scroller");
    /** Staircase depth of the window's corners, as vanilla's GUI textures round them. */
    private static final int CORNER_CUT = 2;
    /** Where vanilla's trade button puts its two costs, its arrow and its result. */
    static final int ROW_COST_A = 5;
    static final int ROW_COST_B = 23;
    static final int ROW_ARROW = 50;
    static final int ROW_RESULT = 68;

    /** One clickable or hoverable area of the frame just drawn, in screen coordinates. */
    record Hot(int x, int y, int w, int h, @Nullable Runnable onClick, List<Component> tooltip,
               @Nullable ItemStack item) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<Hot> hots = new ArrayList<>();
    private final Map<String, ItemStack> decoded = new HashMap<>();

    void beginFrame() {
        hots.clear();
    }

    List<Hot> hots() {
        return hots;
    }

    void hot(int x, int y, int w, int h, @Nullable Runnable onClick, List<Component> tooltip) {
        hots.add(new Hot(x, y, w, h, onClick, tooltip, null));
    }

    void hotItem(int x, int y, ItemStack item, @Nullable Runnable onClick) {
        hots.add(new Hot(x, y, 16, 16, onClick, List.of(), item));
    }

    /** An item's full tooltip with {@code extra} lines under it (the screen draws them together). */
    void hotItem(int x, int y, ItemStack item, @Nullable Runnable onClick, List<Component> extra) {
        hots.add(new Hot(x, y, 16, 16, onClick, List.copyOf(extra), item));
    }

    // ---- shapes ------------------------------------------------------------------------------

    /** The window: black outline, light/shade bevel and face, with vanilla's stepped round corners. */
    static void window(GuiGraphics g, int x0, int y0, int x1, int y1) {
        fillRounded(g, x0, y0, x1, y1, OUTLINE, CORNER_CUT);
        fillRounded(g, x0 + 1, y0 + 1, x1 - 1, y1 - 1, LIGHT, CORNER_CUT - 1);
        g.fill(x1 - 2, y0 + 2, x1 - 1, y1 - 2, SHADE);
        g.fill(x0 + 2 + CORNER_CUT - 1, y1 - 2, x1 - CORNER_CUT, y1 - 1, SHADE);
        g.fill(x0 + 2, y0 + 2, x1 - 2, y1 - 2, FACE);
    }

    /** A rect whose four corners are stepped back like vanilla's rounded GUI corners. */
    static void fillRounded(GuiGraphics g, int x0, int y0, int x1, int y1, int color, int cut) {
        for (int d = 0; d < cut; d++) {
            int inset = cut - d;
            g.fill(x0 + inset, y0 + d, x1 - inset, y0 + d + 1, color);
            g.fill(x0 + inset, y1 - d - 1, x1 - inset, y1 - d, color);
        }
        g.fill(x0, y0 + Math.max(cut, 0), x1, y1 - Math.max(cut, 0), color);
    }

    static void bevel(GuiGraphics g, int x, int y, int w, int h, int face) {
        g.fill(x, y, x + w, y + h, face);
        g.fill(x, y, x + w - 1, y + 1, LIGHT);
        g.fill(x, y, x + 1, y + h - 1, LIGHT);
        g.fill(x + 1, y + h - 1, x + w, y + h, SHADE);
        g.fill(x + w - 1, y + 1, x + w, y + h, SHADE);
    }

    static void inset(GuiGraphics g, int x, int y, int w, int h, int face) {
        g.fill(x, y, x + w, y + h, face);
        g.fill(x, y, x + w - 1, y + 1, SLOT_DARK);
        g.fill(x, y, x + 1, y + h - 1, SLOT_DARK);
        g.fill(x + 1, y + h - 1, x + w, y + h, LIGHT);
        g.fill(x + w - 1, y + 1, x + w, y + h, LIGHT);
    }

    /** An 18px slot frame whose item sits at ({@code itemX}, {@code itemY}). */
    static void slot(GuiGraphics g, int itemX, int itemY) {
        inset(g, itemX - 1, itemY - 1, 18, 18, SLOT_BG);
    }

    /** A vanilla button; registers its hot region. Returns its width. */
    int button(GuiGraphics g, Font font, int x, int y, Component label, boolean active, int mouseX, int mouseY,
               Runnable onClick, List<Component> tooltip) {
        int w = Math.max(28, font.width(label) + 10);
        boolean hover = active && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 13;
        g.blitSprite(!active ? BUTTON_DISABLED : hover ? BUTTON_HOVER : BUTTON, x, y, w, 13);
        g.drawCenteredString(font, label, x + w / 2, y + 3, active ? 0xFFFFFFFF : 0xFFA0A0A0);
        hot(x, y, w, 13, active ? onClick : null, tooltip);
        return w;
    }

    /**
     * A vanilla button 20 tall with its price inside: the label, then the item it costs at full size
     * with its count, as a trade row shows a cost. {@code price} empty draws the label alone.
     */
    int priceButton(GuiGraphics g, Font font, int x, int y, Component label, ItemStack price, boolean active,
                    int mouseX, int mouseY, Runnable onClick, List<Component> tooltip) {
        int lw = font.width(label);
        int w = Math.max(28, lw + 10 + (price.isEmpty() ? 0 : 19));
        boolean hover = active && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 20;
        g.blitSprite(!active ? BUTTON_DISABLED : hover ? BUTTON_HOVER : BUTTON, x, y, w, 20);
        int tx = price.isEmpty() ? x + (w - lw) / 2 : x + 5;
        g.drawString(font, label, tx, y + 6, active ? 0xFFFFFFFF : 0xFFA0A0A0, true);
        if (!price.isEmpty()) {
            int ix = tx + lw + 3;
            g.renderItem(price, ix, y + 2);
            g.renderItemDecorations(font, price, ix, y + 2,
                price.getCount() > price.getMaxStackSize() ? String.valueOf(price.getCount()) : null);
        }
        hot(x, y, w, 20, active ? onClick : null, tooltip);
        return w;
    }

    /** A small square icon button (accept / reject). */
    void iconButton(GuiGraphics g, Font font, int x, int y, String glyph, int face, Runnable onClick,
                    Component tooltip) {
        g.fill(x, y, x + 13, y + 13, OUTLINE);
        g.fill(x + 1, y + 1, x + 12, y + 12, face);
        g.drawCenteredString(font, glyph, x + 7, y + 3, 0xFFFFFFFF);
        hot(x, y, 13, 13, onClick, List.of(tooltip));
    }

    /** A small square icon button with no tooltip; greyed out and inert while not {@code active}. */
    void iconButton(GuiGraphics g, Font font, int x, int y, String glyph, int face, boolean active, Runnable onClick) {
        g.fill(x, y, x + 13, y + 13, OUTLINE);
        g.fill(x + 1, y + 1, x + 12, y + 12, active ? face : ICON_INACTIVE);
        g.drawCenteredString(font, glyph, x + 7, y + 3, active ? 0xFFFFFFFF : 0xFFC6C6C6);
        hot(x, y, 13, 13, active ? onClick : null, List.of());
    }

    // ---- the trade list (vanilla's villager screen) --------------------------------------------

    /** One trade button, 88 x 20: highlighted when selected or hovered, as vanilla draws them. */
    static void tradeButton(GuiGraphics g, int x, int y, boolean selected, boolean hover) {
        g.blitSprite(selected || hover ? BUTTON_HOVER : BUTTON, x, y, 88, 20);
    }

    /**
     * Your own rows are coloured so they read apart from the trader's vanilla trade rows: green for
     * anything waiting to collect, light blue for a listing with offers to decide this visit, grey for one without, light grey
     * for "New", light purple for an offer you've made that hasn't been accepted.
     */
    enum OwnRow {
        COLLECT(0x3E7A34), WITH_OFFERS(0x4F74A8), NO_OFFERS(0x626262), MY_OFFER(0x8A5A8E), NEW(0xA8A8A8);

        final int face;
        final int light;
        final int shade;

        OwnRow(int rgb) {
            this.face = 0xFF000000 | rgb;
            this.light = 0xFF000000 | scale(rgb, 1.4);
            this.shade = 0xFF000000 | scale(rgb, 0.62);
        }
    }

    private static int scale(int rgb, double f) {
        int r = Math.min(255, (int) (((rgb >> 16) & 255) * f));
        int g = Math.min(255, (int) (((rgb >> 8) & 255) * f));
        int b = Math.min(255, (int) ((rgb & 255) * f));
        return (r << 16) | (g << 8) | b;
    }

    /** One of your own rows, 88 x 20: a coloured button, outlined white when selected or hovered. */
    static void ownButton(GuiGraphics g, int x, int y, OwnRow kind, boolean selected, boolean hover) {
        g.fill(x, y, x + 88, y + 20, selected || hover ? LIGHT : OUTLINE);
        g.fill(x + 1, y + 1, x + 87, y + 19, kind.shade);
        g.fill(x + 1, y + 1, x + 86, y + 18, kind.light);
        g.fill(x + 2, y + 2, x + 86, y + 18, kind.face);
    }

    /** Vanilla's trade arrow between the costs and the result; the red one when it can't be had. */
    static void tradeArrow(GuiGraphics g, int rowX, int rowY, boolean outOfStock) {
        g.blitSprite(outOfStock ? TRADE_ARROW_OUT : TRADE_ARROW, rowX + ROW_ARROW, rowY + 6, 10, 9);
    }

    /**
     * The recessed slot-grey panel vanilla's villager screen sets its trade list in: dark edge top and
     * left, white bottom and right, and a dark line between the buttons and the scroll track.
     */
    static void tradeListPanel(GuiGraphics g, int x, int y, int w, int h, int dividerX) {
        inset(g, x, y, w, h, SLOT_BG);
        // villager.png: the divider runs from the top edge down to the row above the bottom edge.
        g.fill(dividerX, y + 1, dividerX + 1, y + h - 1, SLOT_DARK);
        g.fill(dividerX, y + h - 1, dividerX + 1, y + h, SLOT_BG);
    }

    // ---- vanilla's trade row (the right of the villager screen) --------------------------------

    private static final ResourceLocation VILLAGER_TEXTURE =
        ResourceLocation.withDefaultNamespace("textures/gui/container/villager.png");
    /** Measured from villager.png, relative to the first cost slot's frame (x 135, y 36). */
    static final int VANILLA_COST_GAP = 26;
    /** The market takes the ask plus extra stacks (dp-relay 6128350a); the seller keeps the extra. */
    static final boolean OVERPAY_LIVE = true;
    static final int VANILLA_ARROW_X = 50;
    static final int VANILLA_RESULT_X = 80;

    /** Vanilla's big trade arrow (28 x 24 from villager.png), red-crossed when the trade can't be had. */
    static void bigTradeArrow(GuiGraphics g, int x, int y, boolean outOfStock) {
        g.blit(VILLAGER_TEXTURE, x, y, 185, 33, 29, 24, 512, 256);
        if (outOfStock) g.blitSprite(TRADE_ARROW_OUT, x + 9, y + 8, 10, 9);
    }

    /** Vanilla's 26 x 26 result slot frame. */
    static void resultSlot(GuiGraphics g, int x, int y) {
        g.blit(VILLAGER_TEXTURE, x, y, 215, 33, 26, 26, 512, 256);
    }

    /** Vanilla's 6 x 27 scroller in a track {@code h} tall, disabled when everything fits. */
    static void scroller(GuiGraphics g, int x, int y, int h, int rows, int visible, int scroll) {
        // Always vanilla's light scroller, even when every row fits (vanilla greys it out then).
        if (rows <= visible) {
            g.blitSprite(SCROLLER, x, y, 6, 27);
            return;
        }
        // MerchantScreen#renderScroller's own steps (139 and 113 there, for its 7 rows of 20).
        int steps = rows + 1 - visible;
        int track = h - 1;
        int travel = h - 27;
        int j = track - (27 + (steps - 1) * track / steps);
        int step = 1 + j / steps + track / steps;
        int m = scroll >= steps - 1 ? travel : Math.min(travel, scroll * step);
        g.blitSprite(SCROLLER, x, y + m, 6, 27);
    }

    // ---- items -------------------------------------------------------------------------------

    /** The stack a market display row stands for (its item and count, no components). */
    static ItemStack stackOf(@Nullable ConsignmentView.Item item) {
        if (item == null) return ItemStack.EMPTY;
        ResourceLocation id = ResourceLocation.tryParse(item.id());
        if (id == null) return new ItemStack(Items.BARRIER);
        return BuiltInRegistries.ITEM.getOptional(id).map(i -> new ItemStack(i, item.count()))
            .orElseGet(() -> new ItemStack(Items.BARRIER));
    }

    /** A row's name in this player's language where the row allows it ({@link ItemNames}). */
    static Component nameOf(@Nullable ConsignmentView.Item item) {
        if (item == null) return Component.empty();
        ItemStack standIn = stackOf(item);
        return ItemNames.resolve(item, standIn, pristineHash(item.id(), standIn), Language.getInstance()::has);
    }

    /** Hash of a fresh stack of {@code id}, worked out once per id (names are drawn every frame). */
    private static final Map<String, String> PRISTINE = new HashMap<>();

    @Nullable
    private static String pristineHash(String id, ItemStack standIn) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || standIn.isEmpty()) return null;
        return PRISTINE.computeIfAbsent(id, k -> MarketWire.componentHash(standIn, mc.level.registryAccess()));
    }

    /** The full stack from a listing's blob, decoded once per blob. */
    ItemStack decode(@Nullable String blob) {
        Minecraft mc = Minecraft.getInstance();
        if (blob == null || blob.isEmpty() || mc.level == null) return ItemStack.EMPTY;
        return decoded.computeIfAbsent(blob,
            b -> MarketWire.decode(b, mc.level.registryAccess()).orElse(ItemStack.EMPTY));
    }

    /**
     * Draws a display row's item with its count, and registers its tooltip. A full stack that can be
     * looked inside (a shulker box, a bundle) opens {@code preview} when clicked, and says so.
     */
    void item(GuiGraphics g, Font font, int x, int y, @Nullable ConsignmentView.Item item, @Nullable ItemStack full,
              @Nullable Runnable onClick, ContainerPreview preview) {
        if (full != null && games.brennan.dungeontrain.trader.consign.PeekContents.canOpen(full)) {
            g.renderItem(full, x, y);
            g.renderItemDecorations(font, full, x, y);
            hotItem(x, y, full, () -> preview.open(full), List.of(ContainerPreview.lookInside()));
            return;
        }
        item(g, font, x, y, item, full, onClick);
    }

    /** Draws a display row's item with its count, and registers its tooltip. */
    void item(GuiGraphics g, Font font, int x, int y, @Nullable ConsignmentView.Item item, @Nullable ItemStack full,
              @Nullable Runnable onClick) {
        ItemStack stack = full != null && !full.isEmpty() ? full : stackOf(item);
        if (stack.isEmpty()) return;
        g.renderItem(stack, x, y);
        g.renderItemDecorations(font, stack, x, y);
        if (full != null && !full.isEmpty()) {
            hotItem(x, y, stack, onClick);
        } else {
            hot(x, y, 16, 16, onClick, item == null ? List.of() : List.of(nameOf(item)));
        }
    }

    /** {@code text} cut to fit {@code width}, with "..." when cut. */
    static String fit(Font font, String text, int width) {
        if (font.width(text) <= width) return text;
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width("..."))) + "...";
    }
}
