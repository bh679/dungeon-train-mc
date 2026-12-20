package games.brennan.dungeontrain.client.trainperks;

import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.backup.PerksStartBackup;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.player.EnderChestFile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.UUID;

/**
 * Between Shift + New World and the world: waits until the relay has a copy of the player's Ender Chest and
 * advancements ({@link PerksStartBackup}), then opens it. When the relay doesn't have one, the player chooses.
 * Esc and Back return without making a world.
 */
@OnlyIn(Dist.CLIENT)
public final class PerksStartBackupScreen extends Screen {

    /** How long to wait before offering a choice. The upload goes on, and the world opens if it still lands. */
    private static final long PATIENCE_MS = 30_000L;

    private static final int BUTTON_W = 100;
    private static final int BUTTON_H = 20;
    private static final int GAP = 6;
    private static final int MARGIN = 20;
    private static final int MAX_TEXT_W = 320;
    private static final int TEAL = 0xFF5BC8C2;
    private static final int WHITE = 0xFFFFFFFF;

    private static final String KEY = "gui.dungeontrain.perks_backup.";
    private static final Component TITLE = Component.translatable(KEY + "title");
    private static final Component SAVING = Component.translatable(KEY + "saving");
    private static final Component TITLE_FAILED = Component.translatable(KEY + "title_failed");
    private static final Component UNREACHABLE = Component.translatable(KEY + "unreachable");
    private static final Component WAITING = Component.translatable(KEY + "waiting");
    private static final Component UNREADABLE = Component.translatable(KEY + "unreadable");
    private static final Component OFFLINE = Component.translatable(KEY + "offline");
    private static final Component RETRY = Component.translatable(KEY + "retry");
    private static final Component START_ANYWAY = Component.translatable(KEY + "start_anyway");

    private final Screen parent;
    private final Difficulty difficulty;
    private final Runnable openWorld;
    /** This start of a run; trying again keeps it. */
    private final UUID start = UUID.randomUUID();

    private boolean begun;
    /** Back, or the world is opening: whatever the relay says now changes nothing. */
    private boolean left;
    private int attempt;
    private long askedAt;
    /** Why there is a choice to make; null while waiting for the relay. */
    private Component problem;
    private MultiLineLabel message = MultiLineLabel.EMPTY;
    private int titleY;
    private int messageY;

    public PerksStartBackupScreen(Screen parent, Difficulty difficulty, Runnable openWorld) {
        super(TITLE);
        this.parent = parent;
        this.difficulty = difficulty;
        this.openWorld = openWorld;
    }

    @Override
    protected void init() {
        if (!begun) {
            begun = true;
            send();
        }
        Component text = problem != null ? problem : SAVING;
        message = MultiLineLabel.create(this.font, text, Math.min(MAX_TEXT_W, this.width - 2 * MARGIN));
        int textH = message.getLineCount() * this.font.lineHeight;
        titleY = Math.max(MARGIN, (this.height - textH - BUTTON_H) / 2 - 2 * this.font.lineHeight);
        messageY = titleY + 2 * this.font.lineHeight;
        int buttonsY = messageY + textH + 2 * this.font.lineHeight;
        int count = problem == null ? 1 : 3;
        int w = Math.min(BUTTON_W, (this.width - 2 * GAP - (count - 1) * GAP) / count);
        int x = (this.width - count * w - (count - 1) * GAP) / 2;
        if (problem != null) {
            addRenderableWidget(Button.builder(RETRY, b -> retry()).bounds(x, buttonsY, w, BUTTON_H).build());
            x += w + GAP;
            addRenderableWidget(Button.builder(START_ANYWAY, b -> open()).bounds(x, buttonsY, w, BUTTON_H).build());
            x += w + GAP;
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, b -> onClose()).bounds(x, buttonsY, w, BUTTON_H).build());
    }

    private void retry() {
        problem = null;
        send();
        rebuildWidgets();
    }

    private void send() {
        int mine = ++attempt;
        askedAt = System.currentTimeMillis();
        if (!DiscordPresenceClientConfig.isGranted()) {
            problem = OFFLINE;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        PerksStartBackup.get().send(start, mc.getGameProfile().getId(), mc.getGameProfile().getName(), difficulty.getKey(),
            EnderChestFile.liveSlot(difficulty, DungeonTrainConfig.getDifficultyIsolatedStash()),
            result -> mc.execute(() -> answered(mine, result)));
    }

    private void answered(int which, PerksStartBackup.Result result) {
        if (left) return;
        if (result == PerksStartBackup.Result.SAVED) {
            open();
            return;
        }
        if (which != attempt) return; // a newer try is under way
        fail(switch (result) {
            case WAITING -> CommonComponents.joinLines(UNREACHABLE, WAITING);
            case UNREADABLE -> UNREADABLE;
            default -> UNREACHABLE;
        });
    }

    private void fail(Component why) {
        problem = why;
        rebuildWidgets();
    }

    @Override
    public void tick() {
        if (problem == null && System.currentTimeMillis() - askedAt > PATIENCE_MS) {
            fail(CommonComponents.joinLines(UNREACHABLE, WAITING));
        }
    }

    private void open() {
        if (left) return;
        left = true;
        openWorld.run();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(this.font, problem == null ? TITLE : TITLE_FAILED, this.width / 2, titleY, TEAL);
        message.renderCentered(g, this.width / 2, messageY, this.font.lineHeight, WHITE);
    }

    @Override
    public Component getNarrationMessage() {
        return CommonComponents.joinForNarration(problem == null ? TITLE : TITLE_FAILED, problem == null ? SAVING : problem);
    }

    @Override
    public void onClose() {
        left = true;
        this.minecraft.setScreen(parent);
    }
}
