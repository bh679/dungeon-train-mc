package games.brennan.dungeontrain.client;

import games.brennan.dungeonperks.perks.PerkAttributeModifiers;
import games.brennan.dungeonperks.perks.effects.archivist.ArchivistPerks;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.vista.TvItems;
import games.brennan.dungeontrain.event.LiveEyeHoldings;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.AddAttributeTooltipsEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Shows the armour the Live Armour perk is giving on the Live Eye or TV being worn, the way a helmet shows
 * its own ("When on Head: +15 Armor"). The perk puts its armour on the player, not the item, so without this
 * the worn item looks worth nothing, also in Equipment Compare's "Equipped" box, which hands the worn stack
 * itself to the normal tooltip.
 *
 * <p>The amount is read off the player's own armour attribute, which the server syncs, so it is always what
 * the perk really gives. Only the worn stack gets the lines: one in a bag or a chest gives nothing.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class LiveArmourTooltip {

    /** Vanilla's "When on Head:". */
    private static final String ON_HEAD_KEY = "item.modifiers.head";

    private LiveArmourTooltip() {}

    @SubscribeEvent
    public static void onAttributeTooltips(AddAttributeTooltipsEvent event) {
        Player player = event.getContext().player();
        if (player == null || player != Minecraft.getInstance().player || !event.shouldShow()) return;
        ItemStack stack = event.getStack();
        // The same object, not an equal one: a spare TV in the bag is equal to the worn one.
        boolean worn = stack == player.getItemBySlot(EquipmentSlot.HEAD);
        boolean liveHeadwear = LiveEyeHoldings.isRealEye(stack) || TvItems.isTv(stack);
        AttributeModifier armour = perkArmour(player);
        if (!shows(worn, liveHeadwear, armour == null ? 0.0 : armour.amount())) return;
        event.addTooltipLines(
            Component.empty(),
            Component.translatable(ON_HEAD_KEY).withStyle(ChatFormatting.GRAY),
            Attributes.ARMOR.value().toComponent(armour, event.getContext().flag()));
    }

    /** Whether the lines go on: the worn Live Eye or TV, while the perk gives armour. Pure. */
    static boolean shows(boolean worn, boolean liveHeadwear, double armour) {
        return worn && liveHeadwear && armour > 0.0;
    }

    /** The modifier Live Armour has on {@code player} now, or null without one. */
    @Nullable
    private static AttributeModifier perkArmour(Player player) {
        AttributeInstance armour = player.getAttribute(Attributes.ARMOR);
        return armour == null ? null
            : armour.getModifier(PerkAttributeModifiers.idFor(ArchivistPerks.LIVE_EYE_ARMOUR));
    }
}
