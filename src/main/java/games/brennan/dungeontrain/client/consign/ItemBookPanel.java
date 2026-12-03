package games.brennan.dungeontrain.client.consign;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The item book that opens beside the window when a seller clicks an empty ask slot: vanilla's recipe
 * book panel with a search line and a 5x4 paged grid of every item they can craft or have held in any
 * life (from the server). Clicking one hands it to the ask slot; Esc or picking closes it.
 */
final class ItemBookPanel {

    static final int W = 147;
    static final int H = 166;
    private static final ResourceLocation TEXTURE = ResourceLocation.withDefaultNamespace("textures/gui/recipe_book.png");
    private static final ResourceLocation SLOT = ResourceLocation.withDefaultNamespace("recipe_book/slot_craftable");
    private static final ResourceLocation NEXT = ResourceLocation.withDefaultNamespace("recipe_book/page_forward");
    private static final ResourceLocation NEXT_HL = ResourceLocation.withDefaultNamespace("recipe_book/page_forward_highlighted");
    private static final ResourceLocation PREV = ResourceLocation.withDefaultNamespace("recipe_book/page_backward");
    private static final ResourceLocation PREV_HL = ResourceLocation.withDefaultNamespace("recipe_book/page_backward_highlighted");
    private static final int COLS = 5;
    private static final int ROWS = 4;
    private static final String KEY = ConsignmentScreen.KEY;

    private boolean open;
    private int target = -1;
    private String search = "";
    private int page;
    private int x;
    private int y;
    @Nullable private List<String> lastIds;
    private List<ItemStack> sorted = List.of();

    boolean isOpen() {
        return open;
    }

    int target() {
        return target;
    }

    void open(int askSlot) {
        open = true;
        target = askSlot;
        page = 0;
    }

    void close() {
        open = false;
        target = -1;
        search = "";
    }

    boolean contains(double mx, double my) {
        return open && mx >= x && mx < x + W && my >= y && my < y + H;
    }

    /** The items, sorted by their name in the player's language, rebuilt only when the list changes. */
    private List<ItemStack> items(@Nullable List<String> ids) {
        // Each push brings a new list object: compare by content once, then remember the new object.
        if (ids == lastIds) return filtered();
        boolean same = java.util.Objects.equals(ids, lastIds);
        lastIds = ids;
        if (!same) {
            List<ItemStack> out = new ArrayList<>();
            if (ids != null) {
                for (String id : ids) {
                    ResourceLocation rl = ResourceLocation.tryParse(id);
                    if (rl == null) continue;
                    BuiltInRegistries.ITEM.getOptional(rl).ifPresent(item -> out.add(new ItemStack(item)));
                }
            }
            out.sort((a, b) -> a.getHoverName().getString().compareToIgnoreCase(b.getHoverName().getString()));
            sorted = List.copyOf(out);
        }
        return filtered();
    }

    private List<ItemStack> filtered() {
        if (search.isBlank()) return sorted;
        String q = search.toLowerCase(Locale.ROOT).strip();
        return sorted.stream().filter(st -> st.getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)
            || BuiltInRegistries.ITEM.getKey(st.getItem()).getPath().contains(q)).toList();
    }

    void draw(GuiGraphics g, Font font, ConsignUi ui, int x, int y, @Nullable List<String> ids, int mx, int my,
              Consumer<Item> pick) {
        if (!open) return;
        this.x = x;
        this.y = y;
        g.blit(TEXTURE, x, y, 1, 1, W, H);
        // Search line, as vanilla places it.
        g.fill(x + 25, y + 14, x + 106, y + 26, 0xFF000000);
        g.fill(x + 24, y + 13, x + 107, y + 14, 0xFFA0A0A0);
        String shown = search.isEmpty() ? Component.translatable(KEY + "book.search").getString() : search + "_";
        g.drawString(font, ConsignUi.fit(font, shown, 78), x + 28, y + 16, search.isEmpty() ? 0xFF808080 : 0xFFFFFFFF, false);
        if (ids == null) return;
        List<ItemStack> list = items(ids);
        if (list.isEmpty()) {
            int line = 0;
            for (var seq : font.split(Component.translatable(KEY + "book.empty"), W - 24)) {
                g.drawString(font, seq, x + 12, y + 40 + line++ * 10, 0xFF404040, false);
            }
            return;
        }
        int per = COLS * ROWS;
        int pages = Math.max(1, (list.size() + per - 1) / per);
        page = Math.max(0, Math.min(page, pages - 1));
        for (int i = 0; i < per && page * per + i < list.size(); i++) {
            ItemStack st = list.get(page * per + i);
            int bx = x + 11 + (i % COLS) * 25;
            int by = y + 31 + (i / COLS) * 25;
            g.blitSprite(SLOT, bx, by, 25, 25);
            g.renderItem(st, bx + 4, by + 4);
            ui.hotItem(bx + 4, by + 4, st, () -> pick.accept(st.getItem()));
            ui.hot(bx, by, 25, 25, () -> pick.accept(st.getItem()), List.of());
        }
        if (pages > 1) {
            String label = (page + 1) + "/" + pages;
            g.drawString(font, label, x + 73 - font.width(label) / 2, y + 141, 0xFFFFFFFF, false);
            boolean hp = mx >= x + 38 && mx < x + 50 && my >= y + 137 && my < y + 154;
            boolean hn = mx >= x + 93 && mx < x + 105 && my >= y + 137 && my < y + 154;
            if (page > 0) {
                g.blitSprite(hp ? PREV_HL : PREV, x + 38, y + 137, 12, 17);
                ui.hot(x + 38, y + 137, 12, 17, () -> page--, List.of());
            }
            if (page < pages - 1) {
                g.blitSprite(hn ? NEXT_HL : NEXT, x + 93, y + 137, 12, 17);
                ui.hot(x + 93, y + 137, 12, 17, () -> page++, List.of());
            }
        }
    }

    boolean charTyped(char c) {
        if (!open) return false;
        if (net.minecraft.util.StringUtil.isAllowedChatCharacter(c) && search.length() < 40) {
            search = search + c;
            page = 0;
        }
        return true;
    }

    boolean keyPressed(int key) {
        if (!open) return false;
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            close();
        } else if (key == GLFW.GLFW_KEY_BACKSPACE && !search.isEmpty()) {
            search = search.substring(0, search.length() - 1);
            page = 0;
        }
        return true;
    }
}
