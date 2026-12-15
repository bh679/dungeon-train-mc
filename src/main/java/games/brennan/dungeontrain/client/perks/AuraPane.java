package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.aura.AuraClientState;
import games.brennan.dungeontrain.perks.aura.AuraDef;
import games.brennan.dungeontrain.perks.aura.AuraDraws;
import games.brennan.dungeontrain.perks.aura.AuraLadder;
import games.brennan.dungeontrain.perks.aura.Auras;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * An aura's second screen: every effect it can draw. The ones drawn this life are lit, with their range; one
 * switched off on the card is grey and struck through. On the death menu none are lit, as the next life draws its own.
 */
final class AuraPane implements PerkPane {

    private static final int COLUMNS = 5, BIG_ICON = 30;
    private static final long CYCLE_MS = 1000;
    private static final String KEY = "gui.dungeontrain.perks.pane.";

    private final String perkId;
    private final String labelKey;

    AuraPane(String perkId, String labelKey) {
        this.perkId = perkId;
        this.labelKey = labelKey;
    }

    @Override
    public Component label() {
        return Component.translatable(KEY + labelKey);
    }

    @Override
    public void icon(GuiGraphics g, int x, int y, int size, long nowMs, int a) {
        List<ResourceLocation> pool = Auras.of(perkId).pool();
        effect(pool.get((int) (nowMs / CYCLE_MS % pool.size()))).draw(g, x, y, size, true, a);
    }

    private static PaneCells.Icon effect(ResourceLocation id) {
        return (g, x, y, size, lit, a) -> BuiltInRegistries.MOB_EFFECT.getHolder(id).ifPresent(effect -> {
            float c = lit ? 1F : 0.3F;
            g.blit(x, y, 0, size, size, Minecraft.getInstance().getMobEffectTextures().get(effect), c, c, c, a / 255F);
        });
    }

    /** What the screen says of one effect: its place among the draws in use, or -1 when it is not one. */
    static int drawnAt(ResourceLocation id, AuraDraws draws, AuraLadder.Shape shape) {
        int i = draws.effects().indexOf(id);
        return i < shape.count() ? i : -1;
    }

    @Override
    public void render(GuiGraphics g, Font font, String name, int colour, Area area, int points, int a, double mx, double my) {
        g.drawString(font, name, area.x(), area.top() + 5, (a << 24) | (colour & 0xFFFFFF), true);
        AuraDef def = Auras.of(perkId);
        AuraLadder.Shape shape = def.ladder().shape(points);
        AuraDraws draws = area.thisLife() ? AuraClientState.draws().of(perkId) : AuraDraws.EMPTY;
        Set<ResourceLocation> off = AuraClientState.toggles().off(perkId);
        List<PaneCells.Cell> cells = new ArrayList<>();
        for (ResourceLocation id : def.pool()) {
            int i = drawnAt(id, draws, shape);
            boolean drawn = i >= 0, isOff = drawn && off.contains(id);
            String shown = AuraChips.name(id, drawn ? draws.level(i, shape.levelUps()) : 1, def);
            Component value = drawn
                ? Component.translatable("gui.dungeontrain.perks.stat.unit.blocks", StatChips.number(shape.range(i)))
                : Component.translatable(KEY + "undrawn");
            cells.add(new PaneCells.Cell(effect(id), Component.literal(shown), value, drawn && !isOff, isOff,
                drawn ? List.of() : List.of(Component.translatable(KEY + "undrawn_life"))));
        }
        if (cells.size() > COLUMNS) {
            PaneCells.beside(g, font, cells, COLUMNS, area, colour, a, mx, my);
        } else {
            PaneCells.over(g, font, cells, area.x() + font.width(name) + 8, area.backX() - 4, area.top() + 3, BIG_ICON,
                area.top() + 36, area, colour, a, mx, my);
        }
    }
}
