package games.brennan.dungeontrain.client;

import games.brennan.dungeonperks.perks.registry.PerkMobEffects;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.GatherEffectScreenTooltipsEvent;
import net.neoforged.neoforge.client.extensions.common.IClientMobEffectExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/**
 * The Chest Sense effect's look: its icon is the vanilla chest item (no texture of its own), in the HUD's
 * effect box and in the inventory's effect list, and its inventory tooltip adds a description line under
 * the name and time left.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ChestSenseEffectClient {

    /** Centres a 16-pixel item in vanilla's 24-pixel HUD effect box. */
    private static final int GUI_INSET = 4;
    /** Centres a 16-pixel item where vanilla puts its 18-pixel inventory sprite (one in, seven down). */
    private static final int INVENTORY_X = 1;
    private static final int INVENTORY_Y = 8;

    private static final ItemStack CHEST = new ItemStack(Items.CHEST);

    private ChestSenseEffectClient() {}

    @SubscribeEvent
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerMobEffect(new IClientMobEffectExtensions() {
            @Override
            public boolean renderInventoryIcon(MobEffectInstance instance, EffectRenderingInventoryScreen<?> screen,
                                               GuiGraphics guiGraphics, int x, int y, int blitOffset) {
                guiGraphics.renderItem(CHEST, x + INVENTORY_X, y + INVENTORY_Y);
                return true;
            }

            @Override
            public boolean renderGuiIcon(MobEffectInstance instance, Gui gui, GuiGraphics guiGraphics,
                                         int x, int y, float z, float alpha) {
                guiGraphics.renderItem(CHEST, x + GUI_INSET, y + GUI_INSET);
                return true;
            }
        }, PerkMobEffects.CHEST_SENSE.get());
    }

    @SubscribeEvent
    public static void onGatherEffectTooltips(GatherEffectScreenTooltipsEvent event) {
        if (!event.getEffectInstance().getEffect().is(PerkMobEffects.CHEST_SENSE.getId())) return;
        event.getTooltip().add(
            Component.translatable(event.getEffectInstance().getDescriptionId() + ".description")
                .withStyle(ChatFormatting.GRAY));
    }
}
