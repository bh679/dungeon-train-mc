package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.PerksEffectLines;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import games.brennan.dungeontrain.registry.ModItems;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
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

import java.util.List;

/**
 * The Perks effect's look: the Cosmic Apple as its icon in the HUD's effect box and the inventory's
 * effect list, the name alone in its inventory row (it lasts as long as the perks do), and a tooltip
 * listing each perk held with its rank ({@link PerksEffectLines}).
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
        }, ModMobEffects.PERKS.get());
    }

    @SubscribeEvent
    public static void onGatherEffectTooltips(GatherEffectScreenTooltipsEvent event) {
        if (!event.getEffectInstance().getEffect().is(ModMobEffects.PERKS.getId())) return;
        List<Component> tooltip = event.getTooltip();
        // The name alone: drop vanilla's "Infinite" line
        if (tooltip.size() > 1) tooltip.subList(1, tooltip.size()).clear();
        PerksEffectLines.Listing listing = PerksEffectLines.of(PerkTreeLoader.get(),
            Perks.state(Minecraft.getInstance().player), PerksEffectLines.MAX_LINES);
        for (PerksEffectLines.Line line : listing.lines()) {
            tooltip.add(Component.literal(PerkNames.perk(line.perk()) + " " + line.rank())
                .withStyle(ChatFormatting.GRAY));
        }
        if (listing.more() > 0) {
            tooltip.add(Component.translatable("effect.dungeontrain.perks.more", listing.more())
                .withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
