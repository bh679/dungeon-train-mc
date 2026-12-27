package games.brennan.dungeontrain.client.version;

import games.brennan.dungeontrain.net.handshake.VersionVerdict;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * Shown in place of the disconnect screen when a join was refused because the two games run
 * different Dungeon Train builds: both versions, the one thing to do about it, and a button to the
 * host's exact version. The same flat card as {@link UpdatePromptScreen}.
 *
 * <p>Client-only — never class-loaded on a dedicated server.</p>
 */
public final class VersionMismatchScreen extends Screen {

    private static final String KEY = "gui.dungeontrain.version_mismatch.";

    private static final int CARD_W = 300;
    private static final int PAD = 14;
    private static final int LINE_STEP = 12;
    private static final int BUTTON_H = 20;
    private static final int BUTTON_GAP = 8;
    private static final int HELP_W = 20;
    private static final int GAP_TITLE = 9;
    private static final int GAP_BODY = 12;

    private static final int BACKDROP_DIM = 0x99000000;
    private static final int CARD_BG = 0xF01A1A1E;
    private static final int CARD_BORDER = 0xFF3A3A42;
    private static final int COLOR_TITLE = 0xFFFFFFFF;
    private static final int COLOR_BODY = 0xFFE0E0E0;
    /** The host's version: the one to get, in the green the rest of DT's UI uses for "ready". */
    private static final int COLOR_HOST = 0x55FF55;
    /** The instruction, in the yellow DT uses for "do this". */
    private static final int COLOR_ACTION = 0xFFDD55;

    private final VersionVerdict verdict;

    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int centerX;
    private int titleY;
    private int bodyY;
    private List<FormattedCharSequence> bodyLines = List.of();

    public VersionMismatchScreen(VersionVerdict verdict) {
        super(Component.translatable(KEY + "title"));
        this.verdict = verdict;
    }

    private String hostName() {
        return "v" + verdict.hostVersion();
    }

    @Override
    protected void init() {
        int innerWidth = CARD_W - 2 * PAD;
        String mine = "v" + verdict.joinerVersion();
        List<FormattedCharSequence> lines = new ArrayList<>(font.split(Component.translatable(KEY + "versions",
            Component.literal(mine).withColor(COLOR_TITLE & 0xFFFFFF),
            Component.literal(hostName()).withColor(COLOR_HOST)), innerWidth));
        for (Component action : actions(mine)) {
            lines.addAll(font.split(action, innerWidth));
        }
        bodyLines = List.copyOf(lines);

        panelW = CARD_W;
        panelH = PAD + font.lineHeight + GAP_TITLE + bodyLines.size() * LINE_STEP + GAP_BODY + BUTTON_H + PAD;
        panelX = (width - panelW) / 2;
        panelY = Math.max(16, (height - panelH) / 2);
        centerX = panelX + panelW / 2;
        titleY = panelY + PAD;
        bodyY = titleY + font.lineHeight + GAP_TITLE;
        int buttonY = bodyY + bodyLines.size() * LINE_STEP + GAP_BODY;

        // One row, as on the update card: the download, "how do I update?", and the way out.
        int innerLeft = panelX + PAD;
        int buttonW = (innerWidth - HELP_W - 2 * BUTTON_GAP) / 2;
        addRenderableWidget(Button.builder(Component.translatable(KEY + "get", hostName()), b -> openPage())
            .bounds(innerLeft, buttonY, buttonW, BUTTON_H)
            .build());
        int helpX = innerLeft + buttonW + BUTTON_GAP;
        addRenderableWidget(Button.builder(Component.literal("?"),
                b -> this.minecraft.setScreen(new UpdateHelpScreen(this, pageUrl())))
            .bounds(helpX, buttonY, HELP_W, BUTTON_H)
            .tooltip(Tooltip.create(Component.translatable("gui.dungeontrain.update_prompt.help")))
            .build());
        int backX = helpX + HELP_W + BUTTON_GAP;
        addRenderableWidget(Button.builder(Component.translatable(KEY + "back"), b -> onClose())
            .bounds(backX, buttonY, innerLeft + innerWidth - backX, BUTTON_H)
            .build());
    }

    /** The one or two instruction lines for this outcome. */
    private List<Component> actions(String mine) {
        return switch (verdict.outcome()) {
            case JOINER_BEHIND -> List.of(
                Component.translatable(KEY + "behind", hostName()).withColor(COLOR_ACTION));
            case JOINER_AHEAD -> List.of(
                Component.translatable(KEY + "ahead", mine).withColor(COLOR_ACTION),
                Component.translatable(KEY + "ahead.or", hostName()));
            default -> List.of(
                Component.translatable(KEY + "same").withColor(COLOR_ACTION));
        };
    }

    private String pageUrl() {
        return VersionDownload.url(LauncherDetector.source(), verdict.hostVersion());
    }

    /** The host's version page, behind vanilla's "open this link?" confirmation; back here either way. */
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

        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, CARD_BG);
        graphics.fill(panelX, panelY, panelX + panelW, panelY + 1, CARD_BORDER);
        graphics.fill(panelX, panelY + panelH - 1, panelX + panelW, panelY + panelH, CARD_BORDER);
        graphics.fill(panelX, panelY, panelX + 1, panelY + panelH, CARD_BORDER);
        graphics.fill(panelX + panelW - 1, panelY, panelX + panelW, panelY + panelH, CARD_BORDER);

        super.render(graphics, mouseX, mouseY, partialTick);

        graphics.drawCenteredString(font, this.title, centerX, titleY, COLOR_TITLE);
        int y = bodyY;
        for (FormattedCharSequence line : bodyLines) {
            graphics.drawCenteredString(font, line, centerX, y, COLOR_BODY);
            y += LINE_STEP;
        }
    }

    /** "Back to server list" and Esc. */
    @Override
    public void onClose() {
        this.minecraft.setScreen(new JoinMultiplayerScreen(new TitleScreen()));
    }
}
