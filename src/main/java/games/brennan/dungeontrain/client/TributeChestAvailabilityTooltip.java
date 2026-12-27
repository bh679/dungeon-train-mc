package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.List;
import java.util.Locale;

/**
 * In the Tribute Chest screen, an item's hover text says, just under its name, the first carriage whose
 * Tribute Vault pays it out without a key ({@code tribute.TributeVaultPayout#keylessCarriage}). The server
 * works it out and sends it ({@code net.TributeChestAvailabilityPacket}): trade values live in its data.
 * Items every vault pays get no line.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class TributeChestAvailabilityTooltip {

    static final String KEY = "gui.dungeontrain.tribute_chest.available_from";

    /** The last packet's menu and its per-slot carriages. */
    private static int containerId = -1;
    private static int[] carriages = new int[0];

    private TributeChestAvailabilityTooltip() {}

    /** From the packet, on the client thread. */
    public static void receive(int id, int[] perSlot) {
        containerId = id;
        carriages = perSlot.clone();
    }

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        if (!(Minecraft.getInstance().screen instanceof ContainerScreen screen)) return;
        if (screen.getMenu().containerId != containerId) return;
        if (!TributeChestHelpEvents.isTributeChestTitle(screen.getTitle())) return;
        Slot slot = screen.getSlotUnderMouse();
        if (slot == null || slot.container instanceof Inventory || slot.getItem() != event.getItemStack()) return;
        int index = slot.getContainerSlot();
        if (index < 0 || index >= carriages.length || carriages[index] <= 0) return;
        List<Component> lines = event.getToolTip();
        lines.add(Math.min(1, lines.size()),
            Component.translatable(KEY, String.format(Locale.ROOT, "%,d", carriages[index])).withStyle(ChatFormatting.GRAY));
    }
}
