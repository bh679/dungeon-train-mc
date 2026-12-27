package games.brennan.dungeontrain.client.trainperks;

import com.mojang.blaze3d.systems.RenderSystem;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.version.compare.UpdatePage;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

import java.net.URI;
import java.util.List;

/**
 * "Perks are here!": shown once over the title screen, the first time the game starts with perks launched
 * ({@link PerksLaunchCardHandler}). The perks star map growing on a loop, two lines, and a way to the update
 * page's perks release.
 *
 * <p>Minecraft can't play a GIF, so the clip is one picture holding every frame in a grid
 * ({@code textures/gui/perks_launch_card.png}); it is dropped from memory when the card goes.</p>
 */
public final class PerksLaunchCardScreen extends Screen {

    private static final String KEY = "gui.dungeontrain.perks_launch.";
    private static final ResourceLocation CLIP =
            ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "textures/gui/perks_launch_card.png");

    // The clip's grid, as the picture was made.
    static final int FRAME_W = 512;
    static final int FRAME_H = 240;
    static final int COLUMNS = 8;
    static final int ROWS = 12;
    static final int FRAMES = COLUMNS * ROWS;
    static final int FRAMES_PER_SECOND = 12;

    // Flat card geometry, mirroring UpdatePromptScreen so the cards read as one family.
    private static final int CARD_W = 260;
    private static final int PAD = 14;
    private static final int LINE_STEP = 12;
    private static final int BUTTON_H = 20;
    private static final int BUTTON_GAP = 8;
    private static final int GAP_CLIP = 10;
    private static final int GAP_TITLE = 7;
    private static final int GAP_BODY = 8;
    private static final int SCREEN_MARGIN = 8;
    /** Below this the clip says nothing; leave it out. */
    private static final int MIN_CLIP_H = 24;

    private static final int BACKDROP_DIM = 0x99000000;
    private static final int CARD_BG = 0xF01A1A1E;
    private static final int CARD_BORDER = 0xFF3A3A42;
    private static final int COLOR_TITLE = 0xFFFFD36B;
    private static final int COLOR_BODY = 0xFFE0E0E0;

    private final Screen previousScreen;
    private final Runnable onSeen;
    private final long openedAt = Util.getMillis();

    private int panelX;
    private int panelY;
    private int panelH;
    private int clipH;
    private int titleY;
    private int bodyY;
    private List<FormattedCharSequence> bodyLines = List.of();

    /** {@code onSeen} runs when the player closes the card. */
    public PerksLaunchCardScreen(Screen previousScreen, Runnable onSeen) {
        super(Component.translatable(KEY + "title"));
        this.previousScreen = previousScreen;
        this.onSeen = onSeen;
    }

    @Override
    protected void init() {
        int innerWidth = CARD_W - 2 * PAD;
        bodyLines = font.split(Component.translatable(KEY + "body"), innerWidth);

        int wordsH = font.lineHeight + GAP_TITLE + bodyLines.size() * LINE_STEP + GAP_BODY + BUTTON_H + PAD;
        clipH = clipHeight(height - 2 * SCREEN_MARGIN - wordsH - GAP_CLIP - 1);
        panelH = 1 + clipH + GAP_CLIP + wordsH;
        panelX = (width - CARD_W) / 2;
        panelY = Math.max(0, (height - panelH) / 2);

        titleY = panelY + 1 + clipH + GAP_CLIP;
        bodyY = titleY + font.lineHeight + GAP_TITLE;
        int buttonY = bodyY + bodyLines.size() * LINE_STEP + GAP_BODY;
        int buttonW = (innerWidth - BUTTON_GAP) / 2;
        int left = panelX + PAD;
        addRenderableWidget(Button.builder(Component.translatable(KEY + "read_more"), b -> openPage())
                .bounds(left, buttonY, buttonW, BUTTON_H)
                .build());
        addRenderableWidget(Button.builder(Component.translatable(KEY + "ok"), b -> onClose())
                .bounds(left + innerWidth - buttonW, buttonY, buttonW, BUTTON_H)
                .build());
    }

    /** The clip's height when {@code room} is left for it: the card's full width if that fits, 0 for no clip. */
    static int clipHeight(int room) {
        int full = (CARD_W - 2) * FRAME_H / FRAME_W;
        int h = Math.min(full, room);
        return h < MIN_CLIP_H ? 0 : h;
    }

    /** Which frame to show {@code elapsedMs} after the card opened; loops. */
    static int frameAt(long elapsedMs) {
        return (int) (Math.max(0L, elapsedMs) * FRAMES_PER_SECOND / 1000L % FRAMES);
    }

    /** The perks release on DT's update page, behind vanilla's "open this link?"; back to this card either way. */
    private void openPage() {
        String url = UpdatePage.PERKS_URL;
        this.minecraft.setScreen(new ConfirmLinkScreen(yes -> {
            if (yes) Util.getPlatform().openUri(URI.create(url));
            this.minecraft.setScreen(this);
        }, url, true));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        int centerX = panelX + CARD_W / 2;
        graphics.drawCenteredString(font, this.title, centerX, titleY, COLOR_TITLE);
        int y = bodyY;
        for (FormattedCharSequence line : bodyLines) {
            graphics.drawCenteredString(font, line, centerX, y, COLOR_BODY);
            y += LINE_STEP;
        }
    }

    /** The card itself, under the buttons: vanilla draws this once, before the widgets. */
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(0, 0, this.width, this.height, BACKDROP_DIM);
        graphics.fill(panelX, panelY, panelX + CARD_W, panelY + panelH, CARD_BG);
        if (clipH > 0) renderClip(graphics);
        graphics.renderOutline(panelX, panelY, CARD_W, panelH, CARD_BORDER);
    }

    /** A shorter clip keeps its shape: the frame's top and bottom are trimmed evenly. */
    private void renderClip(GuiGraphics graphics) {
        int frame = frameAt(Util.getMillis() - openedAt);
        int clipW = CARD_W - 2;
        int shownH = Math.min(FRAME_H, Math.round(clipH * (float) FRAME_W / clipW));
        int u = frame % COLUMNS * FRAME_W;
        int v = frame / COLUMNS * FRAME_H + (FRAME_H - shownH) / 2;
        RenderSystem.enableBlend();
        graphics.blit(CLIP, panelX + 1, panelY + 1, clipW, clipH, u, v, FRAME_W, shownH,
                COLUMNS * FRAME_W, ROWS * FRAME_H);
    }

    @Override
    public Component getNarrationMessage() {
        return CommonComponents.joinForNarration(this.title, Component.translatable(KEY + "body"));
    }

    /** "Got it" and Esc both go back to the title screen, and the card doesn't come back. */
    @Override
    public void onClose() {
        onSeen.run();
        this.minecraft.setScreen(previousScreen);
    }

    /** Also runs on the way to the link question; the picture loads again if the card comes back. */
    @Override
    public void removed() {
        this.minecraft.getTextureManager().release(CLIP);
    }
}
