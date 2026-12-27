package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.advancement.EnchiridionAdvancements;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * A collection's album — a slot for everything it asks for: each photo logged so far, one per animal, mob or
 * biome, and an empty frame marked ??? for each still missing. Each photo sits on the paper it was
 * printed on, labelled with the game's own name for what it shows. Opened by clicking the
 * advancement ({@link EarnedPhotos#tryOpen}), earned or still filling, drawn over the advancements
 * screen. Click a print to see it large and click again to go back; a click outside the prints, or
 * Esc, puts the album away. After a reset the photos from before it are on further pages
 * ({@link EarnedPhotoPages}), turned with the arrows by the page's name or the arrow keys.
 */
public final class EarnedPhotoAlbumScreen extends Screen {

    private static final float OVERLAY_Z = 1000F;
    private static final int CELL = 72;
    private static final int LABEL = 12;
    private static final int GAP = 10;
    private static final int TOP = 44;
    private static final int PAGER_Y = 18;
    private static final int GRID_SAMPLE = 128;
    private static final int LARGE_SAMPLE = 512;
    private static final int SCROLL_STEP = 24;

    private final Screen parent;
    /** What an album's entries are: biomes, entities (both named by the game), or numbered counted photos. */
    public enum Kind { BIOME, ENTITY, COUNT }

    /**
     * One page: its name, its slots and what they are, plus a label for each photo that isn't named by
     * {@code kind} (the album of every old photo mixes them).
     */
    public record Page(Component name, List<EarnedPhotos.Entry> entries, Kind kind, Map<Path, Component> labels) {
        long taken() {
            return entries.stream().filter(e -> e.file() != null).count();
        }
    }

    private final List<Page> pages;
    private int page;
    private List<EarnedPhotos.Entry> entries;
    private int scroll;
    private int enlarged = -1;

    /** @param pages at least one; opens on the first that holds a photo, else the first */
    public EarnedPhotoAlbumScreen(Screen parent, Component title, List<Page> pages) {
        super(title);
        this.parent = parent;
        this.pages = pages;
        this.page = firstWithPhotos(pages);
        this.entries = pages.get(page).entries();
    }

    static int firstWithPhotos(List<Page> pages) {
        for (int i = 0; i < pages.size(); i++) if (pages.get(i).taken() > 0) return i;
        return 0;
    }

    private void turn(int step) {
        int next = EarnedPhotoPager.moved(page, step, pages.size());
        if (next == page) return;
        page = next;
        entries = pages.get(page).entries();
        scroll = 0;
        enlarged = -1;
    }

    @Override
    protected void init() {
        if (parent != null && (parent.width != width || parent.height != height)) {
            parent.resize(minecraft, width, height);
        }
        scroll = Math.min(scroll, maxScroll());
    }

    private int columns() {
        return Math.max(1, Math.min(entries.size(), (width - 2 * GAP) / (CELL + GAP)));
    }

    private int gridLeft() {
        int cols = columns();
        return (width - (cols * CELL + (cols - 1) * GAP)) / 2;
    }

    private int maxScroll() {
        int rows = (entries.size() + columns() - 1) / columns();
        int content = rows * (CELL + LABEL + GAP);
        return Math.max(0, content - (height - TOP - GAP));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (parent != null) {
            parent.render(g, -1, -1, partialTick);
        } else {
            super.renderBackground(g, mouseX, mouseY, partialTick);
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z);
        g.fill(0, 0, width, height, 0xC0000000);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z);
        if (enlarged >= 0) {
            renderLarge(g, entries.get(enlarged));
        } else {
            renderGrid(g, mouseX, mouseY);
        }
        g.pose().popPose();
    }

    private void renderGrid(GuiGraphics g, int mouseX, int mouseY) {
        boolean paged = pages.size() > 1;
        g.drawCenteredString(font, title, width / 2, paged ? 5 : 12, 0xFFFFFFFF);
        if (paged) EarnedPhotoPager.draw(g, font, pages.get(page).name(), page, pages.size(), width, PAGER_Y, mouseX, mouseY);
        long taken = pages.get(page).taken();
        // A count album, or a page of old photos, holds only what was kept: its size alone, so it never shows
        // how many a tier asks for.
        String count = taken == entries.size() && (kind() == Kind.COUNT || page > 0)
                ? String.valueOf(taken) : taken + "/" + entries.size();
        g.drawCenteredString(font, Component.translatable("gui.dungeontrain.earned_photos.count", count),
                width / 2, paged ? 31 : 24, 0xFFAAAAAA);
        g.enableScissor(0, TOP - 2, width, height);
        int cols = columns();
        int left = gridLeft();
        for (int i = 0; i < entries.size(); i++) {
            int x = left + (i % cols) * (CELL + GAP);
            int y = TOP + (i / cols) * (CELL + LABEL + GAP) - scroll;
            if (y + CELL + LABEL < TOP || y > height) continue;
            EarnedPhotos.Entry entry = entries.get(i);
            boolean hover = entry.file() != null
                    && mouseX >= x && mouseX < x + CELL && mouseY >= y && mouseY < y + CELL && mouseY >= TOP;
            if (hover) g.fill(x - 2, y - 2, x + CELL + 2, y + CELL + 2, 0x60FFFFFF);
            if (entry.file() != null) {
                EarnedPhotoThumbnails.draw(g, entry.file(), x, y, CELL, GRID_SAMPLE);
            } else {
                drawMissing(g, x, y);
            }
            String label = font.plainSubstrByWidth(name(entries.get(i), i).getString(), CELL + GAP);
            g.drawString(font, label, x + (CELL - font.width(label)) / 2, y + CELL + 2, 0xFFFFFFFF, true);
        }
        g.disableScissor();
    }

    /** A slot still waiting for its photo: an empty frame with a big question mark. */
    private void drawMissing(GuiGraphics g, int x, int y) {
        g.fill(x, y, x + CELL, y + CELL, 0xFF6E6A62);
        g.fill(x + 3, y + 3, x + CELL - 3, y + CELL - 3, 0xFF2A2825);
        float scale = 4F;
        g.pose().pushPose();
        g.pose().translate(x + CELL / 2F - font.width("?") * scale / 2F, y + CELL / 2F - 4 * scale, 0);
        g.pose().scale(scale, scale, 1F);
        g.drawString(font, "?", 0, 0, 0xFF8C877D, false);
        g.pose().popPose();
    }

    private void renderLarge(GuiGraphics g, EarnedPhotos.Entry entry) {
        int side = Math.min(width, height) - 60;
        int x = (width - side) / 2;
        int y = (height - side - 14) / 2;
        EarnedPhotoThumbnails.draw(g, entry.file(), x, y, side, LARGE_SAMPLE);
        Component label = name(entry, enlarged);
        g.drawString(font, label, (width - font.width(label)) / 2, y + side + 6, 0xFFFFFFFF, true);
    }

    private Kind kind() {
        return pages.get(page).kind();
    }

    private Component name(EarnedPhotos.Entry entry, int slot) {
        Component label = entry.file() == null ? null : pages.get(page).labels().get(entry.file());
        return label != null ? label : nameOf(kind(), entry.id(), slot);
    }

    /**
     * The game's own name for what the photo was logged for — the biome, or the entity; ??? while missing.
     * A counted photo is just its number, {@code #n} ({@code slot}, its 0-based position, if the id has none).
     */
    static Component nameOf(Kind kind, ResourceLocation id, int slot) {
        if (kind == Kind.COUNT) {
            int n = id == null ? -1 : EnchiridionAdvancements.countEntryNumber(id.getPath());
            return Component.literal("#" + (n > 0 ? n : slot + 1));
        }
        if (id == null) return Component.translatable("advancements.dungeontrain.hidden_description");
        if (kind == Kind.BIOME) return BiomeNames.nameOf(id);
        return Component.translatable("entity." + id.getNamespace() + "." + id.getPath().replace('/', '.'));
    }

    /** The entry under (mouseX, mouseY) in the grid, or -1. */
    private int entryAt(double mouseX, double mouseY) {
        if (mouseY < TOP) return -1;
        int cols = columns();
        int left = gridLeft();
        for (int i = 0; i < entries.size(); i++) {
            int x = left + (i % cols) * (CELL + GAP);
            int y = TOP + (i / cols) * (CELL + LABEL + GAP) - scroll;
            if (mouseX >= x && mouseX < x + CELL && mouseY >= y && mouseY < y + CELL) return i;
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (enlarged >= 0) {
            enlarged = -1;
            return true;
        }
        int step = pages.size() > 1 ? EarnedPhotoPager.hit(mouseX, mouseY, width, PAGER_Y) : 0;
        if (step != 0) {
            turn(step);   // a greyed-out arrow does nothing, rather than put the album away
            return true;
        }
        int hit = entryAt(mouseX, mouseY);
        if (hit >= 0) {
            if (entries.get(hit).file() != null) enlarged = hit;   // a missing slot has nothing to show
        } else {
            onClose();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (enlarged < 0) scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.round(scrollY * SCROLL_STEP)));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && enlarged >= 0) {
            enlarged = -1;
            return true;
        }
        if (pages.size() > 1 && EarnedPhotoPager.turn(keyCode) != 0) {
            turn(EarnedPhotoPager.turn(keyCode));
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    /** Pauses when the screen it opened over does (the advancements screen), so the train doesn't run on behind it. */
    @Override
    public boolean isPauseScreen() {
        return parent != null && parent.isPauseScreen();
    }
}
