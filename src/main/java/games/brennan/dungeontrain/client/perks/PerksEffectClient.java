package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.PerkStats;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.PerksEffectLines;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import games.brennan.dungeontrain.registry.ModItems;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.GatherEffectScreenTooltipsEvent;
import net.neoforged.neoforge.client.extensions.common.IClientMobEffectExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

import com.google.common.collect.Ordering;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.ScreenEvent;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.perks.PerkEffectIcons;
import games.brennan.dungeontrain.perks.PerkEffectsView;
import games.brennan.dungeontrain.registry.effect.SinglePerkEffect;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * The Perks effect's look: the Cosmic Apple as its icon in the HUD's effect box and the inventory's
 * effect list, the name alone in its inventory row (it lasts as long as the perks do), and a hover panel
 * of what each held perk does at its rank, as the perks menu's stat chips.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PerksEffectClient {

    /** Centres a 16-pixel item in vanilla's 24-pixel HUD effect box. */
    private static final int GUI_INSET = 4;
    /** Centres a 16-pixel item where vanilla puts its 18-pixel inventory sprite (one in, seven down). */
    private static final int INVENTORY_X = 1;
    private static final int INVENTORY_Y = 8;
    /** Vanilla's label inset from the row's left edge (past the icon), and the centre line of the 32-pixel row. */
    private static final int TEXT_X = 28;
    private static final int TEXT_Y = 12;
    private static final int WHITE = 0xFFFFFF;
    /** Vanilla's effect rows: 120 wide (32 when compact), 32 tall; under 32 of room there is no list. */
    private static final int WIDE_MIN = 120;
    private static final int COMPACT_WIDTH = 32;
    private static final int ROW_HEIGHT = 32;
    /** The perks menu's details-bar chips ({@code PerkDetailsBar}). */
    private static final int CHIP_H = 11, CHIP_PAD = 4, CHIP_GAP = 4, CHIP_BG = 0x1B1F36;
    private static final int ROW_GAP = 2;
    private static final int SCREEN_MARGIN = 4;
    private static final int GREY = 0xFFAAAAAA;
    /** Tooltips' depth, above the screen's items. */
    private static final int Z = 400;

    private static ItemStack apple;

    private PerksEffectClient() {}

    private static ItemStack apple() {
        if (apple == null) apple = new ItemStack(ModItems.COSMIC_APPLE.get());
        return apple;
    }

    @SubscribeEvent
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerMobEffect(new IClientMobEffectExtensions() {
            @Override
            public boolean renderInventoryIcon(MobEffectInstance instance, EffectRenderingInventoryScreen<?> screen,
                                               GuiGraphics guiGraphics, int x, int y, int blitOffset) {
                guiGraphics.renderItem(apple(), x + INVENTORY_X, y + INVENTORY_Y);
                return true;
            }

            @Override
            public boolean renderInventoryText(MobEffectInstance instance, EffectRenderingInventoryScreen<?> screen,
                                               GuiGraphics guiGraphics, int x, int y, int blitOffset) {
                Component name = instance.getEffect().value().getDisplayName();
                guiGraphics.drawString(Minecraft.getInstance().font, name, x + TEXT_X, y + TEXT_Y, WHITE);
                return true;
            }

            @Override
            public boolean renderGuiIcon(MobEffectInstance instance, Gui gui, GuiGraphics guiGraphics,
                                         int x, int y, float z, float alpha) {
                guiGraphics.renderItem(apple(), x + GUI_INSET, y + GUI_INSET);
                return true;
            }

            @Override
            public boolean isVisibleInInventory(MobEffectInstance instance) {
                return !showEach();
            }

            @Override
            public boolean isVisibleInGui(MobEffectInstance instance) {
                return !showEach();
            }
        }, ModMobEffects.PERKS.get());
        ModMobEffects.PERK_EFFECTS.forEach((perkId, holder) -> event.registerMobEffect(single(perkId), holder.get()));
    }

    /**
     * Does each perk show as its own effect this frame? By the player's Perk effects choice: one, each,
     * or each until they hold {@link PerkEffectsView#COLLAPSE_AT} perks (counted from their per-perk effects).
     */
    private static boolean showEach() {
        String view = ClientDisplayConfig.getPerkEffects();
        if (!PerkEffectsView.FEW.equals(view)) return PerkEffectsView.showEach(view, 0);
        var player = Minecraft.getInstance().player;
        int held = 0;
        if (player != null) {
            for (MobEffectInstance e : player.getActiveEffects()) if (perkOf(e) != null) held++;
        }
        return PerkEffectsView.showEach(view, held);
    }

    /** A perk's own effect: its existing item as the icon, "Name rank" in the row, shown when the player picks one per perk. */
    private static IClientMobEffectExtensions single(String perkId) {
        return new IClientMobEffectExtensions() {
            @Override
            public boolean renderInventoryIcon(MobEffectInstance instance, EffectRenderingInventoryScreen<?> screen,
                                               GuiGraphics guiGraphics, int x, int y, int blitOffset) {
                guiGraphics.renderItem(icon(perkId), x + INVENTORY_X, y + INVENTORY_Y);
                return true;
            }

            @Override
            public boolean renderInventoryText(MobEffectInstance instance, EffectRenderingInventoryScreen<?> screen,
                                               GuiGraphics guiGraphics, int x, int y, int blitOffset) {
                guiGraphics.drawString(Minecraft.getInstance().font, singleName(instance, perkId),
                    x + TEXT_X, y + TEXT_Y, WHITE);
                return true;
            }

            @Override
            public boolean renderGuiIcon(MobEffectInstance instance, Gui gui, GuiGraphics guiGraphics,
                                         int x, int y, float z, float alpha) {
                guiGraphics.renderItem(icon(perkId), x + GUI_INSET, y + GUI_INSET);
                return true;
            }

            @Override
            public boolean isVisibleInInventory(MobEffectInstance instance) {
                return showEach();
            }

            @Override
            public boolean isVisibleInGui(MobEffectInstance instance) {
                return showEach();
            }
        };
    }

    private static final java.util.Map<String, ItemStack> ICONS = new java.util.HashMap<>();

    /** The existing item drawn for a perk's effect; the cosmic apple if its id is not a known item. */
    private static ItemStack icon(String perkId) {
        return ICONS.computeIfAbsent(perkId, id -> PerkEffectIcons.icon(id)
            .map(ResourceLocation::tryParse)
            .filter(rl -> rl != null && BuiltInRegistries.ITEM.containsKey(rl))
            .map(rl -> new ItemStack(BuiltInRegistries.ITEM.get(rl)))
            .orElseGet(PerksEffectClient::apple));
    }

    /** "Health 3": the perk's name and the rank the client knows (the effect's level if it doesn't). */
    private static Component singleName(MobEffectInstance instance, String perkId) {
        int rank = Perks.rank(Minecraft.getInstance().player, perkId);
        if (rank <= 0) rank = instance.getAmplifier() + 1;
        return Component.empty().append(instance.getEffect().value().getDisplayName()).append(" " + rank);
    }

    /** The perk a perks effect stands for, or null for the single Perks effect (and any other effect). */
    private static String perkOf(MobEffectInstance instance) {
        return instance.getEffect().value() instanceof SinglePerkEffect single ? single.perkId() : null;
    }

    private static boolean isPerksEffect(MobEffectInstance instance) {
        return instance.getEffect().is(ModMobEffects.PERKS.getId()) || perkOf(instance) != null;
    }

    /** The perks effects' tooltip is {@link #onScreenRender}'s panel: vanilla's text tooltip is emptied. */
    @SubscribeEvent
    public static void onGatherEffectTooltips(GatherEffectScreenTooltipsEvent event) {
        if (!isPerksEffect(event.getEffectInstance())) return;
        event.getTooltip().clear();
    }

    /**
     * Hovering the Perks row, in the wide list or the compact one, shows a panel of what the held perks
     * do: one row of the perks menu's stat chips ({@link StatChips}) per perk at its rank, no names.
     * Hovering a single perk's effect shows that perk's chips alone.
     */
    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof EffectRenderingInventoryScreen<?> screen)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        int left = screen.getGuiLeft() + screen.getXSize() + 2;
        int room = screen.width - left;
        if (room < COMPACT_WIDTH) return;
        int rowWidth = room >= WIDE_MIN ? WIDE_MIN : COMPACT_WIDTH;
        List<MobEffectInstance> shown = Ordering.natural().sortedCopy(
            mc.player.getActiveEffects().stream().filter(ClientHooks::shouldRenderEffect).toList());
        int row = rowAt(shown, rowWidth, event.getMouseX() - left, event.getMouseY() - screen.getGuiTop());
        if (row < 0 || !isPerksEffect(shown.get(row))) return;
        MobEffectInstance hovered = shown.get(row);
        String perkId = perkOf(hovered);
        Component title = perkId == null ? hovered.getEffect().value().getDisplayName() : singleName(hovered, perkId);
        drawPanel(event.getGuiGraphics(), mc.font, screen.width, screen.height, title, perkId,
            event.getMouseX(), event.getMouseY());
    }

    /** The effect-list row under a point relative to the list's top left, as vanilla lays it out; -1 for none. */
    static int rowAt(List<?> shown, int rowWidth, int x, int y) {
        if (shown.isEmpty() || x < 0 || x >= rowWidth || y < 0) return -1;
        int step = shown.size() > 5 ? 132 / (shown.size() - 1) : 33;
        for (int i = shown.size() - 1; i >= 0; i--) {
            if (y >= i * step && y < i * step + ROW_HEIGHT) return i;
        }
        return -1;
    }

    private record Effects(List<List<PerkStats.Stat>> stats, List<Integer> ranks, int more) {}

    /**
     * Each held perk with something to show, in {@link PerksEffectLines}' order, cut at its line cap;
     * only {@code onlyPerk} when it is given.
     */
    private static Effects effects(String onlyPerk) {
        PerksEffectLines.Listing all = PerksEffectLines.of(PerkTreeLoader.get(),
            Perks.state(Minecraft.getInstance().player), Integer.MAX_VALUE);
        List<List<PerkStats.Stat>> stats = new ArrayList<>();
        List<Integer> ranks = new ArrayList<>();
        for (PerksEffectLines.Line line : all.lines()) {
            if (onlyPerk != null && !onlyPerk.equals(line.perk().id())) continue;
            List<PerkStats.Stat> s = PerkStats.of(line.perk().id());
            if (StatChips.width(Minecraft.getInstance().font, s, line.rank(), CHIP_PAD, CHIP_GAP) == 0) continue;
            stats.add(s);
            ranks.add(line.rank());
        }
        int cap = PerksEffectLines.MAX_LINES;
        if (stats.size() <= cap) return new Effects(stats, ranks, 0);
        return new Effects(stats.subList(0, cap - 1), ranks.subList(0, cap - 1), stats.size() - (cap - 1));
    }

    private static void drawPanel(GuiGraphics g, Font font, int screenW, int screenH, Component title,
                                  String onlyPerk, int mouseX, int mouseY) {
        Effects fx = effects(onlyPerk);
        if (fx.stats().isEmpty()) return;
        Component more = fx.more() > 0
            ? Component.translatable("effect.dungeontrain.perks.more", fx.more()) : null;
        int w = font.width(title);
        for (int i = 0; i < fx.stats().size(); i++) {
            w = Math.max(w, StatChips.width(font, fx.stats().get(i), fx.ranks().get(i), CHIP_PAD, CHIP_GAP));
        }
        if (more != null) w = Math.max(w, font.width(more));
        w = Math.min(w, screenW - 2 * SCREEN_MARGIN - 8);
        int h = font.lineHeight + fx.stats().size() * (CHIP_H + ROW_GAP) + (more != null ? font.lineHeight + ROW_GAP : 0);

        int x = mouseX + 12;
        if (x + w + 4 > screenW - SCREEN_MARGIN) x = Math.max(SCREEN_MARGIN + 4, mouseX - 16 - w);
        int y = Math.max(SCREEN_MARGIN + 4, Math.min(mouseY - 12, screenH - SCREEN_MARGIN - 4 - h));

        TooltipRenderUtil.renderTooltipBackground(g, x, y, w, h, Z);
        g.pose().pushPose();
        g.pose().translate(0, 0, Z);
        g.drawString(font, title, x, y, WHITE);
        int ry = y + font.lineHeight + ROW_GAP;
        for (int i = 0; i < fx.stats().size(); i++) {
            StatChips.render(g, font, fx.stats().get(i), fx.ranks().get(i), -1, x, ry, x + w,
                CHIP_H, CHIP_PAD, CHIP_GAP, CHIP_BG, SkyPalette.FG, SkyPalette.GOLD, 255);
            ry += CHIP_H + ROW_GAP;
        }
        if (more != null) g.drawString(font, more, x, ry + 1, GREY);
        g.pose().popPose();
    }
}
