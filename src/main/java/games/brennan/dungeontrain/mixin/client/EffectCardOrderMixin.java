package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.perks.draw.EffectCardTooltip;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the inventory effect list one whole card at a time. With more than five effects vanilla
 * squeezes the cards so they overlap, but draws every background, then every icon, then every
 * label, so each card's name and time showed through the cards stacked over it. Here each card's
 * background, icon and label are drawn before the next card covers it; vanilla's own per-card
 * drawing (and every mod's effect renderer) is used unchanged, at the same positions.
 *
 * <p>The full-size cards also get our effects' hover tooltips, which vanilla leaves out there
 * ({@link EffectCardTooltip}).</p>
 */
@Mixin(EffectRenderingInventoryScreen.class)
public abstract class EffectCardOrderMixin extends AbstractContainerScreen<AbstractContainerMenu> {

    private EffectCardOrderMixin(AbstractContainerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    /** How far each card sits in front of the one before it; well under tooltip depth (400). */
    private static final float CARD_DEPTH = 1.0F;

    @Shadow
    private void renderBackgrounds(GuiGraphics graphics, int x, int step,
                                              Iterable<MobEffectInstance> effects, boolean wide) {
        throw new AssertionError();
    }

    @Shadow
    private void renderIcons(GuiGraphics graphics, int x, int step,
                                        Iterable<MobEffectInstance> effects, boolean wide) {
        throw new AssertionError();
    }

    @Shadow
    private void renderLabels(GuiGraphics graphics, int x, int step,
                                         Iterable<MobEffectInstance> effects) {
        throw new AssertionError();
    }

    @Shadow
    private Component getEffectName(MobEffectInstance effect) {
        throw new AssertionError();
    }

    @Redirect(method = "renderEffects",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/EffectRenderingInventoryScreen;renderBackgrounds(Lnet/minecraft/client/gui/GuiGraphics;IILjava/lang/Iterable;Z)V"))
    private void dungeontrain$drawCardByCard(EffectRenderingInventoryScreen<?> self, GuiGraphics graphics, int x,
                                             int step, Iterable<MobEffectInstance> effects, boolean wide) {
        int top = this.topPos;
        graphics.pose().pushPose();
        try {
            for (MobEffectInstance effect : effects) {
                List<MobEffectInstance> one = List.of(effect);
                renderBackgrounds(graphics, x, step, one, wide);
                renderIcons(graphics, x, step, one, wide);
                if (wide) renderLabels(graphics, x, step, one);
                this.topPos += step;
                // Text sits slightly in front of its card (shadow offset), so the next card must sit
                // in front of that or the depth test lets the text show through it.
                graphics.pose().translate(0.0F, 0.0F, CARD_DEPTH);
            }
        } finally {
            graphics.pose().popPose();
            this.topPos = top;
        }
    }

    @Redirect(method = "renderEffects",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/EffectRenderingInventoryScreen;renderIcons(Lnet/minecraft/client/gui/GuiGraphics;IILjava/lang/Iterable;Z)V"))
    private void dungeontrain$iconsAlreadyDrawn(EffectRenderingInventoryScreen<?> self, GuiGraphics graphics, int x,
                                                int step, Iterable<MobEffectInstance> effects, boolean wide) {
    }

    @Redirect(method = "renderEffects",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/EffectRenderingInventoryScreen;renderLabels(Lnet/minecraft/client/gui/GuiGraphics;IILjava/lang/Iterable;)V"))
    private void dungeontrain$tooltipInsteadOfLabels(EffectRenderingInventoryScreen<?> self, GuiGraphics graphics,
                                                     int x, int step, Iterable<MobEffectInstance> effects,
                                                     GuiGraphics screenGraphics, int mouseX, int mouseY) {
        // Labels are already drawn, card by card. Vanilla reaches this call only for full-size cards.
        List<MobEffectInstance> shown = new ArrayList<>();
        effects.forEach(shown::add);
        EffectCardTooltip.renderWide(self, graphics, x, this.topPos, step, shown, this::getEffectName, mouseX, mouseY);
    }
}
