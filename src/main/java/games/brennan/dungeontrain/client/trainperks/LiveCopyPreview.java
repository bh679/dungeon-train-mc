package games.brennan.dungeontrain.client.trainperks;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.advancement.LiveAdvancementCopy;
import games.brennan.dungeontrain.player.EnderChestFile;
import games.brennan.dungeontrain.player.EnderChestLayout;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * What {@link LiveCopyScreen} shows: the live and Test Ender Chests and how many advancements each has. Read
 * at the title screen, where no world's registries exist, so an item is only ever as complete as its icon
 * needs; the copy itself is made from the file once the world is up.
 *
 * @param readable false when the Ender Chest file would not read, so nothing is known of either chest
 */
@OnlyIn(Dist.CLIENT)
record LiveCopyPreview(List<ItemStack> live, List<ItemStack> test, LiveAdvancementCopy.Counts advancements,
                       boolean readable) {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String COMPONENTS = "components";
    private static final List<String> ENCHANTMENTS = List.of("minecraft:enchantments", "minecraft:stored_enchantments");

    static LiveCopyPreview read(UUID player, String liveSlot) {
        CompoundTag root = EnderChestFile.read(player);
        boolean readable = root != null;
        CompoundTag chests = readable ? root : new CompoundTag();
        HolderLookup.Provider registries = chests.isEmpty() ? null : VanillaRegistries.createLookup();
        return new LiveCopyPreview(stacks(chests, liveSlot, registries), stacks(chests, EnderChestFile.testSlot(), registries),
            LiveAdvancementCopy.counts(player), readable);
    }

    private static List<ItemStack> stacks(CompoundTag chests, String slot, HolderLookup.Provider registries) {
        List<ItemStack> out = new ArrayList<>(Collections.nCopies(EnderChestLayout.VANILLA_SLOTS, ItemStack.EMPTY));
        ListTag items = EnderChestFile.copyOf(chests, slot);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag entry = items.getCompound(i);
            int index = entry.getByte("Slot") & 255;
            if (index < out.size()) out.set(index, icon(entry, registries));
        }
        return out;
    }

    /** The whole stack if it reads; without its enchantments (another mod's, or a datapack's) if not; else plain. */
    private static ItemStack icon(CompoundTag entry, HolderLookup.Provider registries) {
        ItemStack whole = parse(entry, registries);
        if (!whole.isEmpty()) return whole;
        CompoundTag bare = entry.copy();
        CompoundTag components = bare.getCompound(COMPONENTS);
        boolean enchanted = ENCHANTMENTS.stream().anyMatch(components::contains);
        ENCHANTMENTS.forEach(components::remove);
        ItemStack stack = parse(bare, registries);
        if (stack.isEmpty()) {
            bare.remove(COMPONENTS);
            stack = parse(bare, registries);
        }
        if (enchanted && !stack.isEmpty()) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return stack;
    }

    private static ItemStack parse(CompoundTag entry, HolderLookup.Provider registries) {
        try {
            return ItemStack.CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE), entry)
                .result().orElse(ItemStack.EMPTY);
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] Live copy preview: {} did not read: {}", entry.getString("id"), e.toString());
            return ItemStack.EMPTY;
        }
    }
}
