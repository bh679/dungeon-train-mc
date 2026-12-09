package games.brennan.dungeontrain.client.version;

import games.brennan.dungeontrain.client.ClientLanguage;
import games.brennan.dungeontrain.client.version.compare.FullSemver;
import games.brennan.dungeontrain.client.version.compare.Platform;
import games.brennan.dungeontrain.client.version.compare.UpdatePage;
import games.brennan.dungeontrain.narrative.PluralRules;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * "A new version is out" — shown once at boot over the title screen when a newer real release is on
 * any launcher ({@link UpdatePromptHandler}). Deliberately minimal and launcher-agnostic: the newest
 * version, then the player's own and how many releases behind it is. "See what's new" opens DT's update page, which lists each launcher
 * and what changed ({@link UpdatePage}); the full Versions page stays on the title-screen version line.
 * The {@code ?} between the buttons opens {@link UpdateHelpScreen}, the steps for this launcher.
 *
 * <p>Same flat card as {@link games.brennan.dungeontrain.client.LowMemoryPromptScreen}, so every
 * one-time title-screen message looks like it came from the same place.</p>
 *
 * <p><b>Required mode</b> ({@link #required}): the build is below the
 * {@link games.brennan.dungeontrain.version.MinimumVersion minimum version}. Red title and border, a line
 * saying it can no longer play on record, and only {@code [Update] [?]}: no Later, and Esc does nothing.
 * The one way past it is "Continue in Free Play", kept out of the way on the help screen behind {@code ?}.</p>
 *
 * <p>Client-only — never class-loaded on a dedicated server.</p>
 */
public final class UpdatePromptScreen extends Screen {

    private static final String KEY = "gui.dungeontrain.update_prompt.";
    private static final String RELEASES_CLAUSE = "gui.dungeontrain.version.compare.count.releases";

    // Flat card geometry — mirrors LowMemoryPromptScreen so the cards read as one family.
    private static final int CARD_W = 260;
    private static final int PAD = 14;
    private static final int LINE_STEP = 12;
    private static final int BUTTON_H = 20;
    private static final int BUTTON_GAP = 8;
    /** The square "?" between the two buttons. */
    private static final int HELP_W = 20;
    private static final int GAP_TITLE = 9;
    private static final int GAP_BODY = 12;

    private static final int BACKDROP_DIM = 0x99000000;
    private static final int CARD_BG = 0xF01A1A1E;
    private static final int CARD_BORDER = 0xFF3A3A42;
    private static final int COLOR_TITLE = 0xFFFFFFFF;
    private static final int COLOR_BODY = 0xFFE0E0E0;
    /** The newest version's name — the good news, in the green the rest of DT's UI uses for "ready". */
    private static final int COLOR_NEWEST = 0x55FF55;
    /** "(N releases behind)" — context, a step dimmer than the body. */
    private static final int COLOR_BEHIND = 0x9A9A9A;
    /** Required mode: the title and the card's border. */
    private static final int COLOR_REQUIRED = 0xFFFF7777;
    private static final int BORDER_REQUIRED = 0xFFAA3A3A;
    /** Required mode: the gap between the version lines and the "can no longer play" line. */
    private static final int GAP_REQUIRED = 4;

    private final Screen previousScreen;
    private final FullSemver newest;
    private final FullSemver installed;
    /** How many real releases behind, or a negative number when not known yet (the line then leaves it out). */
    private final int releasesBehind;
    private final boolean required;

    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int centerX;
    private List<FormattedCharSequence> bodyLines = List.of();
    private int titleY;
    private int bodyY;

    public UpdatePromptScreen(Screen previousScreen, FullSemver newest, FullSemver installed, int releasesBehind) {
        this(previousScreen, newest, installed, releasesBehind, false);
    }

    public UpdatePromptScreen(Screen previousScreen, FullSemver newest, FullSemver installed, int releasesBehind,
                              boolean required) {
        super(Component.translatable(KEY + (required ? "required.title" : "title"))); // narration title
        this.previousScreen = previousScreen;
        this.newest = newest;
        this.installed = installed;
        this.releasesBehind = releasesBehind;
        this.required = required;
    }

    @Override
    protected void init() {
        int innerWidth = CARD_W - 2 * PAD;
        // "Dungeon Train vX is out." (the name and version in green) then, on its own line,
        // "You're on vY (N releases behind)" with the parenthetical dimmed.
        Component newestName = Component.translatable(KEY + "newest", newest.toString()).withColor(COLOR_NEWEST);
        List<FormattedCharSequence> lines = new ArrayList<>(font.split(
                Component.translatable(KEY + "body", newestName), innerWidth));
        // "N releases" is the Versions page's already-translated plural clause, so this line needs no family of its own.
        Component behind = Component.empty();
        if (releasesBehind > 0) {
            Component releases = PluralRules.clause(ClientLanguage.selected(), RELEASES_CLAUSE, releasesBehind);
            behind = Component.translatable(KEY + "behind", releases).withColor(COLOR_BEHIND);
        }
        lines.addAll(font.split(Component.translatable(KEY + "yours", installed.toString(), behind), innerWidth));
        if (required) {
            lines.add(null); // a small gap before the consequence
            lines.addAll(font.split(Component.translatable(KEY + "required.body"), innerWidth));
        }
        bodyLines = lines;

        int contentH = font.lineHeight + GAP_TITLE
                + bodyHeight() + GAP_BODY
                + BUTTON_H;
        panelW = CARD_W;
        panelH = PAD + contentH + PAD;
        panelX = (width - panelW) / 2;
        panelY = Math.max(16, (height - panelH) / 2);
        centerX = panelX + panelW / 2;

        int cursor = panelY + PAD;
        titleY = cursor;
        cursor += font.lineHeight + GAP_TITLE;
        bodyY = cursor;
        cursor += bodyHeight() + GAP_BODY;

        if (required) {
            addRequiredButtons(panelX + PAD, cursor, innerWidth);
            return;
        }
        // One row: the page on the left, the way out on the right, and the "how do I update?" between.
        int innerLeft = panelX + PAD;
        int buttonW = (innerWidth - HELP_W - 2 * BUTTON_GAP) / 2;
        addRenderableWidget(Button.builder(Component.translatable(KEY + "see"), b -> openPage())
                .bounds(innerLeft, cursor, buttonW, BUTTON_H)
                .build());
        int helpX = innerLeft + buttonW + BUTTON_GAP;
        addRenderableWidget(Button.builder(Component.literal("?"),
                        b -> this.minecraft.setScreen(new UpdateHelpScreen(this, pageUrl())))
                .bounds(helpX, cursor, HELP_W, BUTTON_H)
                .tooltip(Tooltip.create(Component.translatable(KEY + "help")))
                .build());
        int laterX = helpX + HELP_W + BUTTON_GAP;
        addRenderableWidget(Button.builder(Component.translatable(KEY + "later"), b -> onClose())
                .bounds(laterX, cursor, innerLeft + innerWidth - laterX, BUTTON_H)
                .build());
    }

    /** Required mode: Update fills the row, with the "?" beside it. No way out but those two. */
    private void addRequiredButtons(int innerLeft, int y, int innerWidth) {
        int updateW = innerWidth - HELP_W - BUTTON_GAP;
        addRenderableWidget(Button.builder(Component.translatable(KEY + "required.update"), b -> openPage())
                .bounds(innerLeft, y, updateW, BUTTON_H)
                .build());
        addRenderableWidget(Button.builder(Component.literal("?"),
                        b -> this.minecraft.setScreen(new UpdateHelpScreen(this, pageUrl(), this::continueInFreePlay)))
                .bounds(innerLeft + updateW + BUTTON_GAP, y, HELP_W, BUTTON_H)
                .tooltip(Tooltip.create(Component.translatable(KEY + "help")))
                .build());
    }

    /** The help screen's "Continue in Free Play": back to the title screen, which stops asking until it is left. */
    private void continueInFreePlay() {
        UpdatePromptHandler.continuedInFreePlay(previousScreen);
        this.minecraft.setScreen(previousScreen);
    }

    private int bodyHeight() {
        int h = 0;
        for (FormattedCharSequence line : bodyLines) h += line == null ? GAP_REQUIRED : LINE_STEP;
        return h;
    }

    private String pageUrl() {
        return UpdatePage.url(Optional.of(installed), Platform.current());
    }

    /** DT's update page, behind vanilla's "open this link?" confirmation; back to this card either way. */
    private void openPage() {
        String url = pageUrl();
        this.minecraft.setScreen(new ConfirmLinkScreen(yes -> {
            if (yes) Util.getPlatform().openUri(URI.create(url));
            this.minecraft.setScreen(this);
        }, url, true));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(0, 0, this.width, this.height, BACKDROP_DIM);

        int border = required ? BORDER_REQUIRED : CARD_BORDER;
        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, CARD_BG);
        graphics.fill(panelX, panelY, panelX + panelW, panelY + 1, border);
        graphics.fill(panelX, panelY + panelH - 1, panelX + panelW, panelY + panelH, border);
        graphics.fill(panelX, panelY, panelX + 1, panelY + panelH, border);
        graphics.fill(panelX + panelW - 1, panelY, panelX + panelW, panelY + panelH, border);

        super.render(graphics, mouseX, mouseY, partialTick);

        graphics.drawCenteredString(font, this.title, centerX, titleY, required ? COLOR_REQUIRED : COLOR_TITLE);
        int y = bodyY;
        for (FormattedCharSequence line : bodyLines) {
            if (line == null) {
                y += GAP_REQUIRED;
                continue;
            }
            graphics.drawCenteredString(font, line, centerX, y, COLOR_BODY);
            y += LINE_STEP;
        }
    }

    /** Required mode keeps the card up: the only ways on are Update and the help screen's Free Play. */
    @Override
    public boolean shouldCloseOnEsc() {
        return !required;
    }

    /** "Later" and Esc both go back to the title screen. */
    @Override
    public void onClose() {
        if (required) return;
        this.minecraft.setScreen(previousScreen);
    }
}
