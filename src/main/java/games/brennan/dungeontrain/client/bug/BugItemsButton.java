package games.brennan.dungeontrain.client.bug;

import games.brennan.dungeontrain.client.widget.ExpandingEditBox;
import games.brennan.dungeontrain.compat.CarriedSlots;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * The chest at the end of the {@code /bug} text box: a vanilla chest while nothing is picked, then the first
 * picked item with how many there are. Hovering says what it does, or lists the items.
 */
public final class BugItemsButton implements ExpandingEditBox.EndButton {

    /** Items named in the tooltip before the rest become "+N". */
    static final int MAX_LISTED = 10;

    private static final ItemStack CHEST = new ItemStack(Items.CHEST);

    private final Supplier<List<Integer>> slots;
    private final Runnable onPress;

    public BugItemsButton(Supplier<List<Integer>> slots, Runnable onPress) {
        this.slots = slots;
        this.onPress = onPress;
    }

    /** The picked slots' items as they are now; a slot emptied since is left out. */
    private List<ItemStack> stacks() {
        var player = Minecraft.getInstance().player;
        if (player == null) return List.of();
        return slots.get().stream().map(slot -> CarriedSlots.stack(player, slot)).filter(s -> !s.isEmpty()).toList();
    }

    @Override
    public ItemStack icon() {
        var player = Minecraft.getInstance().player;
        if (player == null) return CHEST;
        for (int slot : slots.get()) {
            ItemStack stack = CarriedSlots.stack(player, slot);
            if (!stack.isEmpty()) return stack;
        }
        return CHEST;
    }

    @Override
    public int count() {
        var player = Minecraft.getInstance().player;
        if (player == null) return 0;
        int count = 0;
        for (int slot : slots.get()) if (!CarriedSlots.stack(player, slot).isEmpty()) count++;
        return count;
    }

    @Override
    public List<Component> tooltip() {
        List<ItemStack> stacks = stacks();
        if (stacks.isEmpty()) return List.of(Component.translatable("screen.dungeontrain.bug_items.add"));
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("screen.dungeontrain.bug_items.picked"));
        for (ItemStack s : stacks.subList(0, Math.min(MAX_LISTED, stacks.size()))) {
            var line = Component.empty().append(s.getHoverName());
            if (s.getCount() > 1) line.append(" x" + s.getCount());
            lines.add(line.withStyle(ChatFormatting.GRAY));
        }
        if (stacks.size() > MAX_LISTED) {
            lines.add(Component.literal("+" + (stacks.size() - MAX_LISTED)).withStyle(ChatFormatting.GRAY));
        }
        return lines;
    }

    @Override
    public void press() {
        onPress.run();
    }
}
