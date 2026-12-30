package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveLadder;
import games.brennan.dungeontrain.archivebot.archive.ArchiveNote;
import games.brennan.dungeontrain.archivebot.archive.ArchiveProgram;
import games.brennan.dungeontrain.archivebot.archive.ArchivePurpose;
import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import games.brennan.dungeontrain.net.ArchiveBoardRequestPacket;
import games.brennan.dungeontrain.net.ArchiveClosedPacket;
import games.brennan.dungeontrain.net.ArchivePrintPacket;
import games.brennan.dungeontrain.net.ArchiveResetPacket;
import games.brennan.dungeontrain.net.ArchiveReversePacket;
import games.brennan.dungeontrain.net.ArchiveSortPacket;
import games.brennan.dungeontrain.net.ArchiveStateRequestPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The Archive Bot's face: an amber terminal with a menu of programs. Programs unlock one
 * step at a time (see {@link ArchiveLadder}); a locked one says how to unlock it, or which program
 * to unlock first. Data comes from the server in {@link ArchiveState}.
 */
public final class ArchiveBotScreen extends Screen {

    private static final String K = "gui.dungeontrain.archive.";

    /** What fills the glass under the menu bar. */
    private enum Page { HOME, PROGRAM, DENIED, UNLOCKED, SORT }

    private final int entityId;
    /** A board to come back to, at the page it was left on. */
    private record Behind(ArchiveState.Board board, int page) {}

    private ArchiveState state;
    private Page page = Page.HOME;
    private ArchiveProgram program;
    private ArchiveProgram celebrating;
    private String answeredSortKey = "";
    /** Typing an "Other" answer on the sort page: null when not, else the words so far. */
    private String otherText;
    private int boardPage;
    /** The leaderboard opened from the grid (its first rows until the rest arrive); null on the grid. */
    private ArchiveState.Board openBoard;
    /** The boards behind the opened one, nearest first: Back goes to the first of them. */
    private final java.util.ArrayDeque<Behind> behind = new java.util.ArrayDeque<>();
    private int rowPage;
    private int readsPage;
    /** Where the player is in the Reset perks program: its two cards, all perks, or one level at a time. */
    private enum ResetPart { CARDS, ALL, ONE }

    private ResetPart resetPart = ResetPart.CARDS;
    private final ArchiveReversePane reverse;
    private int resetPage;
    /** The Reset perks page is asking "are you sure?". */
    private boolean confirmReset;
    /** Points used when the player confirmed a reset, until the server answers; 0 when none is under way. */
    private int resetAsked;
    /** Points a reset just gave back, for its result page; 0 when not showing one. */
    private int resetDone;
    private int bodyHeight = 1;
    private int bodyWidth = 1;
    private List<ArchiveCanvas.Hit> hits = List.of();
    private ArchiveFrame.Glass glass;
    /** Whether to open with the face ({@link ArchiveIntro}); false once it is done or skipped. */
    private boolean intro;
    /** The player just gave this bot something: the opening shows a heart, not the loading lines. */
    private final boolean gift;
    /** When the opening started, set on the first frame drawn; -1 before. */
    private long introStart = -1;

    ArchiveBotScreen(int entityId, boolean intro, boolean gift) {
        super(Component.translatable(K + "title"));
        this.entityId = entityId;
        this.intro = intro;
        this.gift = gift;
        this.reverse = new ArchiveReversePane(perk -> PacketDistributor.sendToServer(new ArchiveReversePacket(entityId, perk)));
    }

    /** Milliseconds into the opening, starting the clock on the first call. */
    private long introMs() {
        long now = net.minecraft.Util.getMillis();
        if (introStart < 0) introStart = now;
        return now - introStart;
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
        if (resetAsked > 0) {
            if (next.reset().booked()) resetDone = resetAsked;
            resetAsked = 0;
        }
        reverse.accept(next.reset());
        ArchiveProgram.byId(next.justUnlocked()).ifPresent(p -> {
            celebrating = p;
            page = Page.UNLOCKED;
        });
        if (page != Page.UNLOCKED && hasSortPrompt()) page = Page.SORT;
    }

    /** Every row of the opened board; ignored if the player has left it. */
    void acceptBoard(ArchiveState.Board board) {
        if (openBoard != null && openBoard.id().equals(board.id())) openBoard = board;
        List<Behind> all = behind.stream().map(b -> b.board().id().equals(board.id()) ? new Behind(board, b.page()) : b).toList();
        behind.clear();
        behind.addAll(all);
    }

    private void openBoard(ArchiveState.Board board) {
        // An item's history opens from the items board, and its list of finds from there.
        if (openBoard != null) behind.push(new Behind(openBoard, rowPage));
        openBoard = board;
        rowPage = 0;
        PacketDistributor.sendToServer(new ArchiveBoardRequestPacket(entityId, board.id()));
    }

    private void leaveBoard() {
        Behind to = behind.poll();
        openBoard = to == null ? null : to.board();
        rowPage = to == null ? 0 : to.page();
    }

    /** Turn {@code by} pages on the grid or the opened board, wrapping round. */
    private void turnBoards(int by) {
        if (openBoard == null) {
            boardPage = Math.floorMod(boardPage + by,
                ArchiveBoardViews.pages(state.boards().size(), ArchiveBoardViews.boardsPerPage(bodyWidth)));
        } else {
            rowPage = Math.floorMod(rowPage + by,
                ArchiveBoardViews.pages(openBoard.top().size(), ArchiveBoardViews.rowsPerPage(bodyHeight, openBoard)));
        }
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
        openBoard = null;
        behind.clear();
        readsPage = 0;
        leaveReset();
        page = ArchiveLadder.state(p, unlocked()) == ArchiveLadder.State.OPEN ? Page.PROGRAM : Page.DENIED;
        // Opening the bot set the server fetching any boards it lacked; by now they have usually landed.
        if (page == Page.PROGRAM && p == ArchiveProgram.LEADERBOARDS) {
            PacketDistributor.sendToServer(new ArchiveStateRequestPacket(entityId));
        }
    }

    private void home() {
        page = Page.HOME;
        program = null;
        leaveReset();
    }

    private void leaveReset() {
        openReset(ResetPart.CARDS);
        resetDone = 0;
    }

    private void openReset(ResetPart part) {
        resetPart = part;
        resetPage = 0;
        confirmReset = false;
        reverse.leave();
    }

    private void resetPerks() {
        confirmReset = false;
        resetAsked = state.reset().used();
        PacketDistributor.sendToServer(new ArchiveResetPacket(entityId));
    }

    private void turnReset(int by) {
        resetPage = Math.floorMod(resetPage + by, ArchiveResetView.pages(state.reset(), bodyHeight));
    }

    private void afterUnlock() {
        celebrating = null;
        if (hasSortPrompt()) page = Page.SORT;
        else home();
    }

    private void answerSort(String purposeId) {
        if (ArchivePurpose.OTHER.id().equals(purposeId)) {
            otherText = "";
            return;
        }
        send(purposeId, "");
    }

    private void submitOther() {
        String words = ArchiveNote.clean(otherText);
        if (words.isEmpty()) return;
        send(ArchivePurpose.OTHER.id(), words);
    }

    /** Print {@code key} and close the screen, so the player sees the copy land in their hands. */
    private void print(String key) {
        PacketDistributor.sendToServer(new ArchivePrintPacket(entityId, key));
        onClose();
    }

    private void send(String purposeId, String note) {
        answeredSortKey = state.sortKey();
        otherText = null;
        PacketDistributor.sendToServer(new ArchiveSortPacket(entityId, state.sortKey(), purposeId, note));
        home();
    }

    /** Whether the side menu is open; kept while the game runs, so it reopens the way it was left. */
    private static boolean menuOpen = true;

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        ArchiveCanvas c = new ArchiveCanvas(g, font, mouseX, mouseY);
        glass = ArchiveFrame.paint(c, width, height, botName());
        int pad = Math.max(4, glass.w() / 60);
        int x = glass.x() + pad;
        int y = glass.y() + pad;
        int w = glass.w() - pad * 2;
        int h = glass.h() - pad * 2;
        ArchiveProgram current = page == Page.PROGRAM || page == Page.DENIED ? program : null;
        // The sort and unlock pages are one-off steps: they get the whole screen.
        boolean step = page == Page.SORT || page == Page.UNLOCKED;
        int menuW = step ? 0 : ArchiveSideMenu.paint(c, x, y, h, glass.w(), menuOpen, page == Page.HOME, current, unlocked(),
            () -> menuOpen = !menuOpen, this::home, this::pick) + ArchiveSideMenu.GAP;
        if (page != Page.SORT) otherText = null;
        bodyWidth = w - menuW;
        bodyHeight = h;
        body(c, x + menuW, y, bodyWidth, h);
        if (intro) {
            long ms = introMs();
            if (ArchiveIntro.phase(ms) == ArchiveIntro.Phase.DONE) intro = false;
            else {
                ArchiveIntro.paint(c, glass, entityId, ms, gift);
                c.hits.clear();
            }
        }
        ArchiveFrame.scanlines(c, glass);
        hits = List.copyOf(c.hits);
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
            case SORT -> {
                if (otherText == null) ArchiveViews.sort(c, x, y, w, h, state.sortTitle(), this::answerSort);
                else ArchiveViews.other(c, x, y, w, h, state.sortTitle(), otherText, caretOn(),
                    this::submitOther, () -> otherText = null);
            }
            case PROGRAM -> programPage(c, x, y, w, h);
        }
    }

    private void programPage(ArchiveCanvas c, int x, int y, int w, int h) {
        switch (program) {
            case LIFE_STATS -> ArchiveViews.stats(c, x, y, w, h, state.life());
            case MY_STATS -> ArchiveViews.stats(c, x, y, w, h, state.lifetime());
            case LEADERBOARDS -> {
                if (openBoard == null) ArchiveBoardViews.grid(c, x, y, w, h, state.boards(), boardPage, this::turnBoards, this::openBoard);
                else ArchiveBoardViews.list(c, x, y, w, h, openBoard, rowPage, this::turnBoards, this::leaveBoard, this::openBoard);
            }
            case MY_READS -> ArchiveViews.reads(c, x, y, w, h, state, readsPage, this::print);
            case RESET_PERKS -> resetPage(c, x, y, w, h);
            default -> ArchiveViews.comingSoon(c, x, y, w, h, program);
        }
    }

    private void resetPage(ArchiveCanvas c, int x, int y, int w, int h) {
        ArchiveState.Reset r = state.reset();
        if (resetDone > 0) ArchiveResetView.done(c, x, y, w, h, resetDone, this::home);
        else if (!ArchiveResetView.open(r)) ArchiveResetView.closed(c, x, y, w, h, r);
        else if (confirmReset && r.paid()) {
            ArchiveResetView.confirm(c, x, y, w, h, r.used(), () -> confirmReset = false, this::resetPerks);
        } else {
            switch (resetPart) {
                case CARDS -> ArchiveResetCards.paint(c, x, y, w, h, r, () -> openReset(ResetPart.ONE), () -> openReset(ResetPart.ALL));
                case ALL -> ArchiveResetView.price(c, x, y, w, h, r, resetPage, this::turnReset, () -> confirmReset = true,
                    () -> openReset(ResetPart.CARDS));
                case ONE -> reverse.paint(c, x, y, w, h, r, () -> openReset(ResetPart.CARDS));
            }
        }
    }

    /** The Reverse One Point menu is what the player sees now. */
    private boolean reversing() {
        return page == Page.PROGRAM && program == ArchiveProgram.RESET_PERKS && resetPart == ResetPart.ONE
            && state != null && resetDone <= 0 && ArchiveResetView.open(state.reset());
    }

    private String botName() {
        Entity bot = bot();
        return bot == null ? Component.translatable(K + "title").getString() : bot.getDisplayName().getString();
    }

    private Entity bot() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? null : mc.level.getEntity(entityId);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (glass != null && !glass.inHead(mouseX, mouseY)) {
            onClose();
            return true;
        }
        if (intro) {
            intro = false;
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

    /**
     * The player is typing an "Other" answer. It is this screen's own text, not an {@code EditBox}, so
     * the Live Eye stream asks here before showing the menu ({@code client.live.StreamableScreens}).
     */
    public boolean typing() {
        return otherText != null;
    }

    private static boolean caretOn() {
        return (System.currentTimeMillis() / 500) % 2 == 0;
    }

    @Override
    public boolean charTyped(char ch, int modifiers) {
        if (otherText != null && page == Page.SORT) {
            String next = otherText + ch;
            if (next.length() <= ArchiveNote.MAX && !ArchiveNote.clean(next + "x").isEmpty()) otherText = next;
            return true;
        }
        return super.charTyped(ch, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (intro && key != GLFW.GLFW_KEY_ESCAPE) {
            intro = false;
            return true;
        }
        if (otherText != null && page == Page.SORT) {
            switch (key) {
                case GLFW.GLFW_KEY_ESCAPE -> otherText = null;
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> submitOther();
                case GLFW.GLFW_KEY_BACKSPACE -> {
                    if (!otherText.isEmpty()) otherText = otherText.substring(0, otherText.offsetByCodePoints(otherText.length(), -1));
                }
                default -> { }
            }
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (page == Page.PROGRAM && program == ArchiveProgram.LEADERBOARDS && state != null) {
            turnBoards(scrollY < 0 ? 1 : -1);
            return true;
        }
        if (page == Page.PROGRAM && program == ArchiveProgram.RESET_PERKS && state != null) {
            if (reversing()) reverse.scroll(mouseX, mouseY, scrollY);
            else if (resetPart == ResetPart.ALL) turnReset(scrollY < 0 ? 1 : -1);
            return true;
        }
        if (page == Page.PROGRAM && program == ArchiveProgram.MY_READS && state != null && !state.reads().isEmpty()) {
            int per = ArchiveViews.readsPerPage(bodyHeight);
            int pages = Math.max(1, (state.reads().size() + per - 1) / per);
            readsPage = Math.floorMod(readsPage + (scrollY < 0 ? 1 : -1), pages);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && reversing() && reverse.drag(mouseX, mouseY, dragX, dragY)) return true;
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** The world dimmed behind the head, as behind the inventory (no blur). */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(g);
    }

    @Override
    public void removed() {
        PacketDistributor.sendToServer(new ArchiveClosedPacket(entityId));
        super.removed();
    }
}
