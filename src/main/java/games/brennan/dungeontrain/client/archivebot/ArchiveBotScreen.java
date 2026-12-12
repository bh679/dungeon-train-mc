package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveLadder;
import games.brennan.dungeontrain.archivebot.archive.ArchiveProgram;
import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import games.brennan.dungeontrain.net.ArchiveClosedPacket;
import games.brennan.dungeontrain.net.ArchiveSortPacket;
import games.brennan.dungeontrain.net.ArchiveStateRequestPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The Archive Bot's face: an amber terminal with a menu bar of eight programs. Programs unlock one
 * step at a time (see {@link ArchiveLadder}); a locked one says how to unlock it, or which program
 * to unlock first. Data comes from the server in {@link ArchiveState}.
 */
public final class ArchiveBotScreen extends Screen {

    private static final String K = "gui.dungeontrain.archive.";

    /** What fills the glass under the menu bar. */
    private enum Page { HOME, PROGRAM, DENIED, UNLOCKED, SORT }

    private final int entityId;
    private ArchiveState state;
    private Page page = Page.HOME;
    private ArchiveProgram program;
    private ArchiveProgram celebrating;
    private String answeredSortKey = "";
    private int boardPage;
    private List<ArchiveCanvas.Hit> hits = List.of();
    private ArchiveFrame.Glass glass;

    ArchiveBotScreen(int entityId) {
        super(Component.translatable(K + "title"));
        this.entityId = entityId;
    }

    int entityId() {
        return entityId;
    }

    @Override
    protected void init() {
        if (state == null) PacketDistributor.sendToServer(new ArchiveStateRequestPacket(entityId));
    }

    /** New data from the server. Shows an unlock or a sort prompt it carries. */
    void accept(ArchiveState next) {
        state = next;
        ArchiveProgram.byId(next.justUnlocked()).ifPresent(p -> {
            celebrating = p;
            page = Page.UNLOCKED;
        });
        if (page != Page.UNLOCKED && hasSortPrompt()) page = Page.SORT;
    }

    private boolean hasSortPrompt() {
        return state != null && !state.sortKey().isEmpty() && !state.sortKey().equals(answeredSortKey);
    }

    private Set<ArchiveProgram> unlocked() {
        return state == null ? EnumSet.noneOf(ArchiveProgram.class) : state.programs();
    }

    private void pick(ArchiveProgram p) {
        program = p;
        boardPage = 0;
        page = ArchiveLadder.state(p, unlocked()) == ArchiveLadder.State.OPEN ? Page.PROGRAM : Page.DENIED;
    }

    private void home() {
        page = Page.HOME;
        program = null;
    }

    private void afterUnlock() {
        celebrating = null;
        if (hasSortPrompt()) page = Page.SORT;
        else home();
    }

    private void answerSort(String purposeId) {
        answeredSortKey = state.sortKey();
        PacketDistributor.sendToServer(new ArchiveSortPacket(entityId, state.sortKey(), purposeId));
        home();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xFF15161A);
        ArchiveCanvas c = new ArchiveCanvas(g, font, mouseX, mouseY);
        glass = ArchiveFrame.paint(c, width, height,
            ArchiveCanvas.upper(botType()), botName(), ArchiveCanvas.tr(K + "online"));
        int pad = 6;
        int x = glass.x() + pad;
        int w = glass.w() - pad * 2;
        int barH = navBar(c, x, glass.y() + pad, w);
        int top = glass.y() + pad + barH + 6;
        int h = glass.y() + glass.h() - pad - top;
        body(c, x, top, w, h);
        ArchiveFrame.scanlines(c, glass);
        hits = List.copyOf(c.hits);
    }

    private int navBar(ArchiveCanvas c, int x, int y, int w) {
        List<String> labels = new ArrayList<>();
        labels.add(ArchiveCanvas.tr(K + "home"));
        for (ArchiveProgram p : ArchiveProgram.values()) labels.add(ArchiveViews.name(p));
        List<Integer> widths = labels.stream().map(font::width).toList();
        float s = ArchiveNavBar.scale(widths, w);
        int h = Math.round(font.lineHeight * s) + 4;
        int tx = x;
        Set<ArchiveProgram> open = unlocked();
        for (int i = 0; i < labels.size(); i++) {
            ArchiveProgram p = i == 0 ? null : ArchiveProgram.values()[i - 1];
            int tw = Math.round(widths.get(i) * s) + ArchiveNavBar.PAD * 2;
            boolean here = p == null ? page == Page.HOME : p == program && (page == Page.PROGRAM || page == Page.DENIED);
            boolean isOpen = p == null || open.contains(p);
            if (here && isOpen) {
                c.fill(tx, y, tw, h, ArchiveCanvas.AMBER);
            } else if (here || (isOpen && c.hovered(tx, y, tw, h))) {
                c.box(tx, y, tw, h, isOpen ? ArchiveCanvas.AMBER : ArchiveCanvas.DIM);
            } else if (isOpen) {
                c.box(tx, y, tw, h, ArchiveCanvas.AMBER);
            }
            int colour = here && isOpen ? ArchiveCanvas.CRT : isOpen || here ? ArchiveCanvas.AMBER : ArchiveCanvas.DIM;
            c.text(labels.get(i), tx + ArchiveNavBar.PAD, y + 2, s, colour);
            c.click(tx, y, tw, h, p == null ? this::home : () -> pick(p));
            tx += tw + ArchiveNavBar.GAP;
        }
        return h;
    }

    private void body(ArchiveCanvas c, int x, int y, int w, int h) {
        if (state == null) {
            c.centred(ArchiveCanvas.tr(K + "loading"), x + w / 2, y + h / 2 - 4, 1f, ArchiveCanvas.MID);
            return;
        }
        switch (page) {
            case HOME -> ArchiveViews.home(c, x, y, w, h, unlocked(), this::pick);
            case DENIED -> ArchiveViews.denied(c, x, y, w, h, program, unlocked(), this::pick, this::home);
            case UNLOCKED -> ArchiveViews.unlocked(c, x, y, w, h, celebrating,
                () -> { ArchiveProgram p = celebrating; celebrating = null; pick(p); }, this::afterUnlock);
            case SORT -> ArchiveViews.sort(c, x, y, w, h, state.sortTitle(), this::answerSort);
            case PROGRAM -> programPage(c, x, y, w, h);
        }
    }

    private void programPage(ArchiveCanvas c, int x, int y, int w, int h) {
        switch (program) {
            case LIFE_STATS -> ArchiveViews.stats(c, x, y, w, h, state.life());
            case MY_STATS -> ArchiveViews.stats(c, x, y, w, h, state.lifetime());
            case LEADERBOARDS -> ArchiveViews.boards(c, x, y, w, h, state.boards(), boardPage);
            default -> ArchiveViews.comingSoon(c, x, y, w, h, program);
        }
    }

    private String botName() {
        Entity bot = bot();
        return bot == null ? ArchiveCanvas.upper(botType()) : bot.getDisplayName().getString();
    }

    private String botType() {
        Entity bot = bot();
        return bot == null ? Component.translatable(K + "title").getString() : bot.getType().getDescription().getString();
    }

    private Entity bot() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? null : mc.level.getEntity(entityId);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (glass != null && !glass.inBezel(mouseX, mouseY)) {
            onClose();
            return true;
        }
        if (button == 0) {
            for (int i = hits.size() - 1; i >= 0; i--) {
                if (hits.get(i).contains(mouseX, mouseY)) {
                    hits.get(i).action().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (page == Page.PROGRAM && program == ArchiveProgram.LEADERBOARDS && state != null) {
            int pages = Math.max(1, (state.boards().size() + 5) / 6);
            boardPage = Math.floorMod(boardPage + (scrollY < 0 ? 1 : -1), pages);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // The frame paints the whole window; no blur or dirt behind it.
    }

    @Override
    public void removed() {
        PacketDistributor.sendToServer(new ArchiveClosedPacket(entityId));
        super.removed();
    }
}
