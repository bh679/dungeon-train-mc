package games.brennan.dungeontrain.client;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The pop-up shown when a tracked advancement is ruled out for the rest of this life ({@link Kind#LOST}
 * — red heading and border) or when a tracked streak advancement's count restarts
 * ({@link Kind#STREAK_RESET} — amber). The vanilla advancement toast's frame, icon and layout,
 * recoloured so it can't be mistaken for an earn.
 *
 * <p>Deliberately its own {@link Toast} rather than a re-styled {@code AdvancementToast}: Advancement
 * Plaques (shipped ON in the modpack) intercepts vanilla {@code AdvancementToast} instances and
 * would swallow a subclass into an earn plaque. A distinct class renders as-is beside it.</p>
 */
public final class DisqualifiedAdvancementToast implements Toast {

    /** What the toast announces; picks the heading and the colour. */
    public enum Kind {
        LOST("toast.dungeontrain.disqualified.title", 0xFFFF5555, 0xFFD62828),
        STREAK_RESET("toast.dungeontrain.streak_reset.title", 0xFFFFAA00, 0xFFD98A1C);

        final String headingKey;
        final int headingColor;
        final int borderColor;

        Kind(String headingKey, int headingColor, int borderColor) {
            this.headingKey = headingKey;
            this.headingColor = headingColor;
            this.borderColor = borderColor;
        }
    }

    private static final ResourceLocation BACKGROUND_SPRITE = ResourceLocation.withDefaultNamespace("toast/advancement");
    private static final int TITLE_COLOR = 0xFFFFFFFF;
    private static final int TEXT_X = 30;
    private static final int TITLE_WRAP_WIDTH = 125;
    private static final long DISPLAY_MILLIS = 5000L;
    private static final int REASON_COLOR = 0xFFD1D1D1;
    private static final int REASON_Y = 30;
    private static final int REASON_LINE_HEIGHT = 10;
    private static final int REASON_MAX_LINES = 8;
    private static final int BASE_HEIGHT = 32;
    /** Rows of the 32-tall background kept whole at each end when the toast is taller; the rest repeats. */
    private static final int BACKGROUND_CAP = 12;

    private final AdvancementHolder advancement;
    private final Kind kind;
    /** Why it was lost, wrapped; empty for none, which leaves the toast at its usual height. */
    private final List<FormattedCharSequence> reason;
    private boolean playedSound;

    public DisqualifiedAdvancementToast(AdvancementHolder advancement, Kind kind, @Nullable Component reason) {
        this.advancement = advancement;
        this.kind = kind;
        this.reason = reason == null ? List.of()
            : Minecraft.getInstance().font.split(reason, TITLE_WRAP_WIDTH).stream().limit(REASON_MAX_LINES).toList();
    }

    @Override
    public int height() {
        return reason.isEmpty() ? BASE_HEIGHT : REASON_Y + reason.size() * REASON_LINE_HEIGHT + 5;
    }

    @Override
    public Visibility render(GuiGraphics guiGraphics, ToastComponent toasts, long timeSinceLastVisible) {
        DisplayInfo display = advancement.value().display().orElse(null);
        if (display == null) return Visibility.HIDE;

        drawBackground(guiGraphics);
        drawBorder(guiGraphics);

        var font = toasts.getMinecraft().font;
        List<FormattedCharSequence> title = font.split(display.getTitle(), TITLE_WRAP_WIDTH);
        guiGraphics.drawString(font, Component.translatable(kind.headingKey), TEXT_X, 7, kind.headingColor, false);
        // One title line fits below the heading; a wrapped title keeps its first line only — the
        // heading is the news here, the tile in the advancements screen carries the full text.
        if (!title.isEmpty()) {
            guiGraphics.drawString(font, title.get(0), TEXT_X, 18, TITLE_COLOR, false);
        }
        for (int i = 0; i < reason.size(); i++) {
            guiGraphics.drawString(font, reason.get(i), TEXT_X, REASON_Y + i * REASON_LINE_HEIGHT, REASON_COLOR, false);
        }
        guiGraphics.renderFakeItem(display.getIcon(), 8, 8);

        if (!playedSound && timeSinceLastVisible > 0L) {
            playedSound = true;
            toasts.getMinecraft().getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS.value(), 1.0F, 0.6F));
        }
        return timeSinceLastVisible >= DISPLAY_MILLIS * toasts.getNotificationDisplayTimeMultiplier()
            ? Visibility.HIDE : Visibility.SHOW;
    }

    /** The vanilla background, its middle rows repeated to fill a taller toast (it has no stretchable form). */
    private void drawBackground(GuiGraphics g) {
        int w = width();
        int h = height();
        int middle = BASE_HEIGHT - 2 * BACKGROUND_CAP;
        g.blitSprite(BACKGROUND_SPRITE, w, BASE_HEIGHT, 0, 0, 0, 0, w, BACKGROUND_CAP);
        for (int y = BACKGROUND_CAP; y < h - BACKGROUND_CAP; y += middle) {
            g.blitSprite(BACKGROUND_SPRITE, w, BASE_HEIGHT, 0, BACKGROUND_CAP, 0, y, w,
                Math.min(middle, h - BACKGROUND_CAP - y));
        }
        g.blitSprite(BACKGROUND_SPRITE, w, BASE_HEIGHT, 0, BASE_HEIGHT - BACKGROUND_CAP, 0, h - BACKGROUND_CAP, w, BACKGROUND_CAP);
    }

    /** A 1px frame in the kind's colour just inside the sprite's own rounded border. */
    private void drawBorder(GuiGraphics g) {
        int w = width();
        int h = height();
        int color = kind.borderColor;
        g.fill(1, 1, w - 1, 2, color);
        g.fill(1, h - 2, w - 1, h - 1, color);
        g.fill(1, 1, 2, h - 1, color);
        g.fill(w - 2, 1, w - 1, h - 1, color);
    }
}
