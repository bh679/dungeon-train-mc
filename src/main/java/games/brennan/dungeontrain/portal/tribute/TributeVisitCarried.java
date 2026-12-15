package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.compat.BackpackContents;
import games.brennan.dungeontrain.perks.effects.alchemist.PocketBrewStand;
import games.brennan.dungeontrain.perks.effects.alchemist.PocketBrewing;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * What a visitor carries, as a tag and back: inventory, Edible Backpacks slots, the Pocket Brewing stand,
 * XP, and whatever is loose in an open menu (on the cursor, in a crafting grid or an anvil), which no
 * player save holds.
 */
final class TributeVisitCarried {

    private TributeVisitCarried() {}

    /** Take what {@code player} carries: a record holds it, so this is a second copy. */
    static void takeAway(ServerPlayer player) {
        putBack(player, new CompoundTag());
        player.removeData(ModDataAttachments.POCKET_BREWING.get());
    }

    static CompoundTag capture(ServerPlayer player) {
        HolderLookup.Provider registries = player.registryAccess();
        CompoundTag out = new CompoundTag();
        out.put("inventory", player.getInventory().save(new ListTag()));
        out.put("backpack", BackpackContents.save(player, registries));
        PocketBrewStand.CODEC.encodeStart(ops(registries), PocketBrewing.stand(player)).result()
            .ifPresent(tag -> out.put("brewing", tag));
        out.put("loose", save(loose(player), registries));
        out.putInt("xpLevels", player.experienceLevel);
        out.putFloat("xpProgress", player.experienceProgress);
        out.putInt("xpTotal", player.totalExperience);
        return out;
    }

    /** Put {@code carried} back exactly as it was, replacing everything {@code player} carries now. */
    static void putBack(ServerPlayer player, CompoundTag carried) {
        HolderLookup.Provider registries = player.registryAccess();
        player.containerMenu.setCarried(ItemStack.EMPTY);
        player.getInventory().load(carried.getList("inventory", Tag.TAG_COMPOUND));
        BackpackContents.load(player, carried.getCompound("backpack"), registries);
        if (carried.contains("brewing")) {
            PocketBrewStand.CODEC.parse(ops(registries), carried.get("brewing")).result()
                .ifPresent(stand -> player.setData(ModDataAttachments.POCKET_BREWING.get(), stand));
        }
        for (ItemStack stack : parse(carried.getList("loose", Tag.TAG_COMPOUND), registries)) {
            player.getInventory().placeItemBackInInventory(stack);
        }
        player.experienceLevel = carried.getInt("xpLevels");
        player.experienceProgress = carried.getFloat("xpProgress");
        player.totalExperience = carried.getInt("xpTotal");
        player.inventoryMenu.broadcastChanges();
    }

    /** Every stack in {@code carried} that was the player's own: all of it but the room's {@code kit} copies. */
    static List<ItemStack> owned(CompoundTag carried, ListTag kit, HolderLookup.Provider registries) {
        List<ItemStack> all = new ArrayList<>(parse(carried.getList("inventory", Tag.TAG_COMPOUND), registries));
        all.addAll(parse(carried.getCompound("backpack").getList("Items", Tag.TAG_COMPOUND), registries));
        if (carried.contains("brewing")) {
            PocketBrewStand.CODEC.parse(ops(registries), carried.get("brewing")).result().ifPresent(stand -> {
                for (int i = 0; i < stand.getContainerSize(); i++) all.add(stand.getItem(i).copy());
            });
        }
        all.addAll(parse(carried.getList("loose", Tag.TAG_COMPOUND), registries));
        return without(all, parse(kit, registries));
    }

    /**
     * {@code stacks} less {@code kit}, count for count. Wear is ignored, so a kit tool used in the room is
     * still the kit's. New stacks throughout.
     */
    static List<ItemStack> without(List<ItemStack> stacks, List<ItemStack> kit) {
        int[] left = kit.stream().mapToInt(ItemStack::getCount).toArray();
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack stack : stacks) {
            int keep = stack.getCount();
            for (int i = 0; i < left.length && keep > 0; i++) {
                if (left[i] == 0 || !sameButWear(stack, kit.get(i))) continue;
                int taken = Math.min(keep, left[i]);
                left[i] -= taken;
                keep -= taken;
            }
            if (keep > 0) out.add(stack.copyWithCount(keep));
        }
        return List.copyOf(out);
    }

    private static boolean sameButWear(ItemStack a, ItemStack b) {
        ItemStack x = a.copy(), y = b.copy();
        x.remove(DataComponents.DAMAGE);
        y.remove(DataComponents.DAMAGE);
        return ItemStack.isSameItemSameComponents(x, y);
    }

    static ListTag save(List<ItemStack> stacks, HolderLookup.Provider registries) {
        ListTag out = new ListTag();
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) out.add(stack.save(registries, new CompoundTag()));
        }
        return out;
    }

    private static List<ItemStack> parse(ListTag tags, HolderLookup.Provider registries) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < tags.size(); i++) {
            ItemStack.parse(registries, tags.getCompound(i)).filter(s -> !s.isEmpty()).ifPresent(out::add);
        }
        return out;
    }

    /** Stacks in the player's hands but in no container that is saved: the cursor, and a crafting or anvil input. */
    private static List<ItemStack> loose(ServerPlayer player) {
        List<ItemStack> out = new ArrayList<>();
        Set<AbstractContainerMenu> menus = Collections.newSetFromMap(new IdentityHashMap<>());
        menus.add(player.inventoryMenu);
        menus.add(player.containerMenu);
        for (AbstractContainerMenu menu : menus) {
            out.add(menu.getCarried().copy());
            for (Slot slot : menu.slots) {
                boolean input = slot.container instanceof CraftingContainer
                    || menu instanceof ItemCombinerMenu && slot.container != player.getInventory()
                        && !(slot.container instanceof ResultContainer);
                if (input) out.add(slot.getItem().copy());
            }
        }
        return out;
    }

    private static RegistryOps<Tag> ops(HolderLookup.Provider registries) {
        return registries.createSerializationContext(NbtOps.INSTANCE);
    }
}
