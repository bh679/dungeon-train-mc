package games.brennan.dungeontrain.client.trainperks;

import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.player.EnderChestFile;
import games.brennan.dungeontrain.player.EnderChestLabel;
import games.brennan.dungeontrain.trainperks.PendingLiveCopy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Asked every time the title screen's perks test world button is pressed: copy live progress into Test
 * first, or rehearse launch day with it ({@code trainperks.LaunchRehearsal})? Shows the live and Test Ender
 * Chests side by side (one above the other in a narrow window) and the advancement counts. Pointing at a button
 * shows Test as it would leave it. Esc goes back without making a world.
 */
@OnlyIn(Dist.CLIENT)
public final class LiveCopyScreen extends Screen {

    private static final int GAP = 8;
    private static final int MARGIN = 6;
    private static final int BUTTON_H = 20;
    private static final int MAX_BUTTON_W = 150;
    private static final int ROW_GAP = 4;
    /** The least space to share out between the parts of the screen. */
    private static final int MIN_SPARE = 8;

    private static final int TEAL = 0xFF5BC8C2;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREY = 0xFFA8A8A8;
    private static final int GREEN = 0xFF7FD97F;
    private static final int RED = 0xFFFF8080;

    private static final Component LIVE = Component.translatable("gui.dungeontrain.live_copy.live");
    private static final Component TEST_NOW = Component.translatable("gui.dungeontrain.live_copy.test_now");
    private static final Component TEST_AFTER = Component.translatable("gui.dungeontrain.live_copy.test_after");
    private static final Component TEST_SAME = Component.translatable("gui.dungeontrain.live_copy.test_same");
    private static final Component UNREADABLE = Component.translatable("chat.dungeontrain.live_copy.unreadable");

    private final Screen parent;
    private final PendingLiveCopy.Request request;
    private final LiveCopyPreview preview;
    private final Component liveTitle;
    private final Component testTitle;
    private final Consumer<PendingLiveCopy.Request> start;

    private LiveCopyChest live;
    private LiveCopyChest test;
    private Button rehearse;
    private Button copy;
    private Button skip;
    private int titleY;
    private int countsY;
    /** Room for every line about a rehearsal; without it they are the button's tooltip. */
    private boolean roomForLines;

    private LiveCopyScreen(Screen parent, PendingLiveCopy.Request request, LiveCopyPreview preview,
                           Component liveTitle, Component testTitle, Consumer<PendingLiveCopy.Request> start) {
        super(Component.translatable("gui.dungeontrain.live_copy.title"));
        this.parent = parent;
        this.request = request;
        this.preview = preview;
        this.liveTitle = liveTitle;
        this.testTitle = testTitle;
        this.start = start;
    }

    /**
     * Ask over {@code parent}.
     *
     * @param difficulty the new world's, whose live Ender Chest is the one offered
     * @param start      makes the world; given what to copy, or null for nothing
     */
    public static void ask(Screen parent, Difficulty difficulty, Consumer<PendingLiveCopy.Request> start) {
        Minecraft mc = Minecraft.getInstance();
        UUID player = mc.getGameProfile().getId();
        boolean isolated = DungeonTrainConfig.getDifficultyIsolatedStash();
        String slot = EnderChestFile.liveSlot(difficulty, isolated);
        Component chest = Component.translatable("container.enderchest");
        mc.setScreen(new LiveCopyScreen(parent, new PendingLiveCopy.Request(player, slot), LiveCopyPreview.read(player, slot),
            EnderChestLabel.titleFor(chest, false, GameType.SURVIVAL, difficulty, isolated).orElse(chest),
            EnderChestLabel.testModeTitle(chest).orElse(chest), start));
    }

    @Override
    protected void init() {
        boolean stacked = this.width < 2 * LiveCopyChest.WIDTH + GAP + 2 * MARGIN;
        int chestH = LiveCopyChest.height(this.font, LIVE, TEST_NOW, TEST_AFTER, TEST_SAME);
        int chestsH = stacked ? 2 * chestH + MARGIN : chestH;
        int lh = this.font.lineHeight;
        List<Component> about = rehearsalLines();
        // The smallest windows only have the height for one row of buttons.
        boolean oneRow = this.height < 2 * lh + chestsH + 2 * BUTTON_H + ROW_GAP + MIN_SPARE;
        int fixed = lh + chestsH + (oneRow ? BUTTON_H : 2 * BUTTON_H + ROW_GAP);
        roomForLines = this.height - fixed - about.size() * lh >= MIN_SPARE
            && about.stream().allMatch(line -> this.font.width(line) <= this.width - 2 * MARGIN);
        int linesH = (roomForLines ? about.size() : 1) * lh;
        int spare = this.height - fixed - linesH;
        int gap = Math.clamp(spare / 5, 2, 12);
        titleY = Math.max(2, (spare - 3 * gap) / 2);
        int y = titleY + lh + gap;
        int x = (this.width - (stacked ? LiveCopyChest.WIDTH : 2 * LiveCopyChest.WIDTH + GAP)) / 2;
        live = new LiveCopyChest(this.font, liveTitle, x, y);
        test = stacked ? new LiveCopyChest(this.font, testTitle, x, y + chestH + MARGIN)
            : new LiveCopyChest(this.font, testTitle, x + LiveCopyChest.WIDTH + GAP, y);
        countsY = y + chestsH + gap;
        int rehearseY = countsY + linesH + gap;
        int buttonsY = oneRow ? rehearseY : rehearseY + BUTTON_H + ROW_GAP;
        int between = oneRow ? ROW_GAP : GAP;
        int perRow = oneRow ? 3 : 2;
        int buttonW = Math.min(MAX_BUTTON_W, (this.width - 2 * MARGIN - (perRow - 1) * between) / perRow);
        int left = (this.width - perRow * buttonW - (perRow - 1) * between) / 2;
        int copyX = oneRow ? left + buttonW + between : left;
        rehearse = addRenderableWidget(Button.builder(Component.translatable("gui.dungeontrain.live_copy.rehearse"),
                b -> start.accept(request.asRehearsal()))
            .bounds(left, rehearseY, oneRow ? buttonW : 2 * buttonW + between, BUTTON_H).build());
        if (!roomForLines) rehearse.setTooltip(Tooltip.create(CommonComponents.joinLines(about)));
        copy = addRenderableWidget(Button.builder(Component.translatable("gui.dungeontrain.live_copy.copy"), b -> start.accept(request))
            .bounds(copyX, buttonsY, buttonW, BUTTON_H).build());
        skip = addRenderableWidget(Button.builder(Component.translatable("gui.dungeontrain.live_copy.skip"), b -> start.accept(null))
            .bounds(copyX + buttonW + between, buttonsY, buttonW, BUTTON_H).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        boolean rehearsing = pointedAt(rehearse, copy, skip);
        boolean copying = pointedAt(copy, rehearse, skip);
        boolean after = rehearsing || copying;
        // With an unreadable file the chest is left alone, so there is nothing to preview.
        boolean chestAfter = after && preview.readable();
        g.drawCenteredString(this.font, this.title, this.width / 2, titleY, TEAL);
        live.render(g, preview.live(), false, preview.readable() ? LIVE : UNREADABLE, preview.readable() ? GREEN : RED);
        test.render(g, chestAfter ? preview.live() : preview.test(), chestAfter,
            !chestAfter ? TEST_NOW : rehearsing ? TEST_SAME : TEST_AFTER, chestAfter ? GREEN : GREY);
        var counts = preview.advancements();
        if (rehearsing) {
            List<Component> lines = roomForLines ? rehearsalLines() : rehearsalLines().subList(0, 1);
            for (int i = 0; i < lines.size(); i++) {
                g.drawCenteredString(this.font, lines.get(i), this.width / 2, countsY + i * this.font.lineHeight, GREEN);
            }
            return;
        }
        g.drawCenteredString(this.font, after
            ? Component.translatable("gui.dungeontrain.live_copy.advancements_after", counts.test(), counts.after())
            : Component.translatable("gui.dungeontrain.live_copy.advancements", counts.live(), counts.test()),
            this.width / 2, countsY, after ? GREEN : WHITE);
    }

    /** Hovered, or focused with the mouse on neither of the others. */
    private static boolean pointedAt(Button button, Button... others) {
        if (button.isHovered()) return true;
        for (Button other : others) if (other.isHovered()) return false;
        return button.isFocused();
    }

    /** What a rehearsal does to Test, most important first. */
    private List<Component> rehearsalLines() {
        return List.of(
            Component.translatable("gui.dungeontrain.live_copy.rehearse.advancements", preview.advancements().live()),
            Component.translatable("gui.dungeontrain.live_copy.rehearse.blank"),
            Component.translatable("gui.dungeontrain.live_copy.rehearse.nap"),
            Component.translatable("gui.dungeontrain.live_copy.rehearse.live_safe"));
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(parent);
    }
}
