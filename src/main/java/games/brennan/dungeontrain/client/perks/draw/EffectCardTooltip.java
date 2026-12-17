package games.brennan.dungeontrain.client.perks.draw;

import games.brennan.dungeontrain.perks.PerksMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectUtil;
import net.neoforged.neoforge.client.ClientHooks;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Hover tooltips for this mod's effects on the inventory's full-size effect cards. Vanilla only shows
 * effect tooltips when there is no room for the full cards, so our description lines were hidden
 * whenever there was. Same lines as the compact layout: both go through {@code GatherEffectScreenTooltipsEvent}.
 * Other effects' cards already show all their tooltip would, and are left alone.
 */
public final class EffectCardTooltip {

    /** Vanilla's full-size and icon-only card widths, and the height of both. */
    public static final int WIDE_WIDTH = 120;
    public static final int COMPACT_WIDTH = 32;
    static final int CARD_HEIGHT = 32;
    /** Vanilla's card spacing, and how it squeezes the list once there are more than five effects. */
    private static final int STEP = 33;
    private static final int UNSQUEEZED_MAX = 5;
    private static final int SQUEEZED_SPAN = 132;

    private EffectCardTooltip() {}

    /** Draws the hovered full-size card's tooltip, if it is one of ours; {@code x}, {@code top} and {@code step} as vanilla drew the list. */
    public static void renderWide(EffectRenderingInventoryScreen<?> screen, GuiGraphics graphics, int x, int top,
                                  int step, List<MobEffectInstance> shown,
                                  Function<MobEffectInstance, Component> effectName, int mouseX, int mouseY) {
        int row = rowAt(shown.size(), step, WIDE_WIDTH, mouseX - x, mouseY - top);
        if (row < 0) return;
        MobEffectInstance hovered = shown.get(row);
        if (!isOurs(hovered)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        List<Component> lines = ClientHooks.getEffectTooltip(screen, hovered, List.of(
            effectName.apply(hovered),
            MobEffectUtil.formatDuration(hovered, 1.0F, mc.level.tickRateManager().tickrate())));
        if (lines.isEmpty()) return; // the perks effects draw their own panel
        graphics.renderTooltip(mc.font, lines, Optional.empty(), mouseX, mouseY);
    }

    private static boolean isOurs(MobEffectInstance instance) {
        return instance.getEffect().unwrapKey()
            .filter(key -> PerksMod.NAMESPACE.equals(key.location().getNamespace()))
            .isPresent();
    }

    /** Vanilla's card spacing. It counts every active effect, including ones hidden from the list. */
    public static int step(int activeEffects) {
        return activeEffects > UNSQUEEZED_MAX ? SQUEEZED_SPAN / (activeEffects - 1) : STEP;
    }

    /**
     * The card under a point relative to the list's top left, or -1 for none. Where squeezed cards
     * overlap it is the one drawn on top, which is the later one.
     */
    public static int rowAt(int shown, int step, int cardWidth, int x, int y) {
        if (x < 0 || x >= cardWidth || y < 0) return -1;
        for (int i = shown - 1; i >= 0; i--) {
            if (y >= i * step && y < i * step + CARD_HEIGHT) return i;
        }
        return -1;
    }
}
