package games.brennan.dungeontrain.client.respawn;

import games.brennan.dungeontrain.player.ImmediateRespawnMode;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.worldselection.EditGameRulesScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.GameRules;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.List;

/**
 * "Respawn immediately" on the Edit Game Rules screen, as one button with a choice of
 * {@link ImmediateRespawnMode} where vanilla has on and off. Choosing New world asks first
 * ({@link NewWorldRespawnScreen}), and sets nothing until the player says yes.
 */
@OnlyIn(Dist.CLIENT)
public final class ImmediateRespawnEntry extends EditGameRulesScreen.GameRuleEntry {

    private static final int BUTTON_W = 100;
    private static final int BUTTON_H = 20;
    private static final int GAP = 4;
    /** Vanilla's rows end their buttons one pixel short of the row. */
    private static final int RIGHT_INSET = 1;
    private static final int LINE_H = 10;
    private static final int MAX_LINES = 2;
    private static final int WHITE = 0xFFFFFF;

    private final EditGameRulesScreen screen;
    private final GameRules rules;
    private final Component label;
    private final CycleButton<ImmediateRespawnMode> button;

    public ImmediateRespawnEntry(EditGameRulesScreen screen, GameRules rules) {
        screen.super(null, Component.translatable(GameRules.RULE_DO_IMMEDIATE_RESPAWN.getDescriptionId()));
        this.screen = screen;
        this.rules = rules;
        this.label = Component.translatable(GameRules.RULE_DO_IMMEDIATE_RESPAWN.getDescriptionId());
        this.button = CycleButton.builder(ImmediateRespawnEntry::name)
            .withValues(NewWorldRespawnUnlock.choices(NewWorldRespawnUnlock.unlocked()))
            .withInitialValue(ImmediateRespawnMode.of(rules))
            .displayOnlyValue()
            .withTooltip(mode -> Tooltip.create(tip(mode)))
            .withCustomNarration(b -> CommonComponents.joinForNarration(label, b.createDefaultNarrationMessage()))
            .create(0, 0, BUTTON_W, BUTTON_H, label, (b, mode) -> choose(mode));
        this.children.add(button);
    }

    private void choose(ImmediateRespawnMode mode) {
        if (mode != ImmediateRespawnMode.NEW_WORLD) {
            mode.applyTo(rules, null);
            return;
        }
        Minecraft.getInstance().setScreen(new NewWorldRespawnScreen(screen, this::settle));
    }

    private void settle(ImmediateRespawnMode mode) {
        mode.applyTo(rules, null);
        button.setValue(mode);
    }

    private static Component name(ImmediateRespawnMode mode) {
        return switch (mode) {
            case OFF -> CommonComponents.OPTION_OFF;
            case TRIBUTE_ROOM -> Component.translatable("gui.dungeontrain.respawn_mode.tribute_room");
            case NEW_WORLD -> Component.translatable("gui.dungeontrain.respawn_mode.new_world");
        };
    }

    private static Component tip(ImmediateRespawnMode mode) {
        Component text = switch (mode) {
            case OFF -> Component.translatable("gui.dungeontrain.respawn_mode.off.tip");
            case TRIBUTE_ROOM -> Component.translatable("gui.dungeontrain.respawn_mode.tribute_room.tip");
            case NEW_WORLD -> Component.translatable("gui.dungeontrain.respawn_mode.new_world.tip");
        };
        return Component.empty().append(text).append("\n").append(
            Component.translatable("editGamerule.default", CommonComponents.OPTION_OFF).withStyle(ChatFormatting.GRAY));
    }

    /** The label is drawn here, not by vanilla's {@code renderLabel}: that one leaves room only for its small button. */
    @Override
    public void render(GuiGraphics g, int index, int top, int left, int width, int height,
                       int mouseX, int mouseY, boolean hovered, float partialTick) {
        Font font = Minecraft.getInstance().font;
        List<FormattedCharSequence> lines = font.split(label, width - BUTTON_W - GAP);
        int shown = Math.min(MAX_LINES, lines.size());
        int y = top + (shown == 1 ? LINE_H / 2 : 0);
        for (int i = 0; i < shown; i++) g.drawString(font, lines.get(i), left, y + i * LINE_H, WHITE, false);
        button.setX(left + width - BUTTON_W - RIGHT_INSET);
        button.setY(top);
        button.render(g, mouseX, mouseY, partialTick);
    }
}
