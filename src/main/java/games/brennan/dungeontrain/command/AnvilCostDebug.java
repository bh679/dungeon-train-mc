package games.brennan.dungeontrain.command;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Which anvil jobs raise an item's later costs, on a real anvil, for {@link HackCheckDebug}: material
 * repairs and renames don't ({@code mixin.AnvilMaterialRepairCostMixin}), combining and books do.
 */
final class AnvilCostDebug {

    private AnvilCostDebug() {}

    /** Each result reads "levels paid / penalty left on the item". */
    static int checks(CommandSourceStack source, ServerPlayer player, ItemStack book) {
        ItemStack diamonds = new ItemStack(Items.DIAMOND, 2);
        int failures = 0;
        failures += expect(source, "material repair", job(player, pickaxe(0), diamonds, null), "2/0");
        failures += expect(source, "material repair, penalty 3", job(player, pickaxe(3), diamonds, null), "5/3");
        failures += expect(source, "material repair + rename", job(player, pickaxe(3), diamonds, "Digger"), "6/3");
        failures += expect(source, "rename", job(player, pickaxe(3), ItemStack.EMPTY, "Digger"), "4/3");
        failures += expect(source, "two pickaxes", job(player, pickaxe(0), pickaxe(0), null), "2/1");
        failures += expect(source, "book", job(player, pickaxe(0), book, null), "1/1");
        failures += expect(source, "two pickaxes after a material repair", afterRepair(player, diamonds), "2/1");
        return failures;
    }

    /** One anvil: a repair, then a combine, so nothing of the repair carries into the next job. */
    private static String afterRepair(ServerPlayer player, ItemStack diamonds) {
        AnvilMenu menu = new AnvilMenu(0, player.getInventory());
        run(menu, pickaxe(0), diamonds, null);
        return run(menu, pickaxe(0), pickaxe(0), null);
    }

    private static String job(ServerPlayer player, ItemStack left, ItemStack right, String name) {
        return run(new AnvilMenu(0, player.getInventory()), left, right, name);
    }

    private static String run(AnvilMenu menu, ItemStack left, ItemStack right, String name) {
        menu.getSlot(0).set(left.copy());
        menu.getSlot(1).set(right.copy());
        if (name != null) menu.setItemName(name);
        menu.createResult();
        ItemStack result = menu.getSlot(2).getItem();
        if (result.isEmpty()) return "no result";
        return menu.getCost() + "/" + result.getOrDefault(DataComponents.REPAIR_COST, 0);
    }

    /** Worn down enough to take two diamonds. */
    private static ItemStack pickaxe(int penalty) {
        ItemStack stack = new ItemStack(Items.DIAMOND_PICKAXE);
        stack.setDamageValue(stack.getMaxDamage() - 1);
        stack.set(DataComponents.REPAIR_COST, penalty);
        return stack;
    }

    private static int expect(CommandSourceStack source, String what, String got, String want) {
        return HackCheckDebug.expect(source, "anvil levels/penalty: " + what, got, want);
    }
}
