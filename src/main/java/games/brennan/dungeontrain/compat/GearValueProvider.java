package games.brennan.dungeontrain.compat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.GearValueFormula.Category;
import games.brennan.dungeontrain.compat.GearValueFormula.Reference;
import games.brennan.dungeontrain.compat.GearValueFormula.Slot;
import games.brennan.dungeontrain.compat.GearValueFormula.Stats;
import games.brennan.tradeeverything.api.TradeEverythingApi;
import games.brennan.tradeeverything.trade.RecipeValues;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.util.AbstractMap;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Trade Everything value provider for swords, spears, tools, armour, bows, crossbows, tridents, maces,
 * shields, elytras and enchanted books, priced by
 * {@link GearValueFormula} from the stack's own stats and enchantments. Everything else returns
 * empty and falls through to Trade Everything's recipe valuation.
 *
 * <p>Each slot is scored against its iron item, whose price is asked of Trade Everything itself —
 * so iron gear keeps the value it has today. That nested ask runs every provider again, this one
 * included; {@link #IN_REFERENCE} makes it step aside so the iron item is priced by recipe.
 * Trade Everything builds its recipe prices lazily (the first time someone trades), so the provider
 * builds them first; where it can't (a client), it uses {@link #IRON_RECIPE_SIXTEENTHS}, the same
 * recipe prices worked out from Trade Everything's default ingot and stick values. Gear with no
 * iron version is scored against its own plain item the same way ({@link #PLAIN_RECIPE_SIXTEENTHS}).</p>
 */
public final class GearValueProvider {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Values above this are clamped — a corrupt stack must not overflow Trade Everything's arithmetic. */
    private static final int MAX_SIXTEENTHS = 1_000_000;

    private static final Map<Slot, Item> IRON = new EnumMap<>(Map.of(
        Slot.SWORD, Items.IRON_SWORD, Slot.SPEAR, spear("iron"), Slot.AXE, Items.IRON_AXE, Slot.PICKAXE, Items.IRON_PICKAXE,
        Slot.SHOVEL, Items.IRON_SHOVEL, Slot.HOE, Items.IRON_HOE, Slot.HELMET, Items.IRON_HELMET,
        Slot.CHESTPLATE, Items.IRON_CHESTPLATE, Slot.LEGGINGS, Items.IRON_LEGGINGS, Slot.BOOTS, Items.IRON_BOOTS));
    private static final Map<Slot, Item> DIAMOND = new EnumMap<>(Map.of(
        Slot.SWORD, Items.DIAMOND_SWORD, Slot.SPEAR, spear("diamond"), Slot.AXE, Items.DIAMOND_AXE, Slot.PICKAXE, Items.DIAMOND_PICKAXE,
        Slot.SHOVEL, Items.DIAMOND_SHOVEL, Slot.HOE, Items.DIAMOND_HOE, Slot.HELMET, Items.DIAMOND_HELMET,
        Slot.CHESTPLATE, Items.DIAMOND_CHESTPLATE, Slot.LEGGINGS, Items.DIAMOND_LEGGINGS, Slot.BOOTS, Items.DIAMOND_BOOTS));
    private static final Map<Slot, Item> NETHERITE = new EnumMap<>(Map.of(
        Slot.SWORD, Items.NETHERITE_SWORD, Slot.SPEAR, spear("netherite"), Slot.AXE, Items.NETHERITE_AXE, Slot.PICKAXE, Items.NETHERITE_PICKAXE,
        Slot.SHOVEL, Items.NETHERITE_SHOVEL, Slot.HOE, Items.NETHERITE_HOE, Slot.HELMET, Items.NETHERITE_HELMET,
        Slot.CHESTPLATE, Items.NETHERITE_CHESTPLATE, Slot.LEGGINGS, Items.NETHERITE_LEGGINGS, Slot.BOOTS, Items.NETHERITE_BOOTS));

    /**
     * Iron items' prices in sixteenths as Trade Everything gives them once its recipe table is built
     * (iron ingot 8, stick 1/8; the chestplate is DT's villager-stock price in
     * {@link TradeEverythingBridge#VILLAGER_STOCK_VALUES_256THS}). Used where the table isn't built —
     * a client — which would otherwise price every iron tool at 1 sixteenth.
     */
    private static final Map<Slot, Double> IRON_RECIPE_SIXTEENTHS = new EnumMap<>(Map.of(
        Slot.SWORD, 16.125, Slot.SPEAR, 8.25, Slot.AXE, 24.25, Slot.PICKAXE, 24.25, Slot.SHOVEL, 8.25, Slot.HOE, 16.25,
        Slot.HELMET, 40.0,
        Slot.CHESTPLATE, TradeEverythingBridge.VILLAGER_STOCK_VALUES_256THS.get("iron_chestplate") / 16.0,
        Slot.LEGGINGS, 56.0, Slot.BOOTS, 32.0));

    /** The vanilla item of each slot that has no iron version. */
    private static final Map<Slot, Item> PLAIN = new EnumMap<>(Map.of(
        Slot.BOW, Items.BOW, Slot.CROSSBOW, Items.CROSSBOW, Slot.TRIDENT, Items.TRIDENT,
        Slot.MACE, Items.MACE, Slot.SHIELD, Items.SHIELD));

    /**
     * Plain prices where the recipe table isn't built, as {@link #IRON_RECIPE_SIXTEENTHS}. Tridents
     * have no recipe: Trade Everything prices them by rarity, built table or not.
     */
    private static final Map<Item, Double> PLAIN_RECIPE_SIXTEENTHS = Map.of(
        Items.BOW, 1.875, Items.CROSSBOW, 13.5625, Items.MACE, 272.0, Items.SHIELD, 10.0);

    /** True while this thread asks Trade Everything for a reference price. */
    private static final ThreadLocal<Boolean> IN_REFERENCE = ThreadLocal.withInitial(() -> false);

    private static volatile boolean warned = false;

    private GearValueProvider() {}

    /** The provider registered with Trade Everything, in sixteenths of an emerald. */
    public static OptionalInt value(ItemStack stack) {
        if (stack.isEmpty() || IN_REFERENCE.get()) return OptionalInt.empty();
        try {
            return emeralds(stack).map(GearValueProvider::toSixteenths).map(OptionalInt::of).orElse(OptionalInt.empty());
        } catch (RuntimeException e) {
            // A throw would make Trade Everything drop this provider for the session; defer instead.
            if (!warned) {
                warned = true;
                LOGGER.warn("[trade-values] gear valuation failed for {}; using Trade Everything's default", stack, e);
            }
            return OptionalInt.empty();
        }
    }

    /** The stack's value in emeralds, or empty when it isn't priced gear or an enchanted book. */
    public static Optional<Double> emeralds(ItemStack stack) {
        if (stack.is(Items.ENCHANTED_BOOK)) {
            return Optional.of(GearValueFormula.bookEmeralds(GearStats.enchantments(stack), GearValueProvider::netherite));
        }
        return GearStats.slotOf(stack).map(slot ->
            GearValueFormula.emeralds(GearStats.read(stack, slot), reference(slot, stack.getItem()), GearStats.enchantments(stack)));
    }

    /** What {@code item} is scored against: the slot's iron item, or the plain {@code item} itself. */
    private static Reference reference(Slot slot, Item item) {
        if (slot == Slot.ELYTRA) return null; // set prices (GearValueFormula#elytraEmeralds)
        if (slot.category != Category.SPECIAL) return reference(slot);
        Reference swords = reference(Slot.SWORD);
        Stats plain = GearStats.read(new ItemStack(item), slot);
        return new Reference(swords.iron(), swords.diamond(), swords.ironEmeralds(), plain,
            plainEmeralds(item, PLAIN_RECIPE_SIXTEENTHS.get(item)));
    }

    private static Reference reference(Slot slot) {
        Stats iron = GearStats.read(new ItemStack(IRON.get(slot)), slot);
        Stats diamond = GearStats.read(new ItemStack(DIAMOND.get(slot)), slot);
        return new Reference(iron, diamond, ironEmeralds(slot));
    }

    /** VanillaBackport's {@code material} spear, or air without it. */
    private static Item spear(String material) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(material + "_spear"));
    }

    private static Map.Entry<Stats, Reference> netherite(Slot slot) {
        Item item = slot.category == Category.SPECIAL ? PLAIN.get(slot) : NETHERITE.get(slot);
        if (item == Items.AIR) return null; // spears, without VanillaBackport
        return new AbstractMap.SimpleImmutableEntry<>(GearStats.read(new ItemStack(item), slot), reference(slot, item));
    }

    private static double ironEmeralds(Slot slot) {
        return plainEmeralds(IRON.get(slot), IRON_RECIPE_SIXTEENTHS.get(slot));
    }

    /**
     * Trade Everything's own price for a plain {@code item}, or {@code unbuiltSixteenths} while its recipe
     * table isn't built; null for an item that has no recipe and so never waits for the table.
     */
    private static double plainEmeralds(Item item, Double unbuiltSixteenths) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        // Build on the server thread only; a singleplayer client thread reads whatever is built.
        if (server != null && server.isSameThread()) RecipeValues.ensureIndexed(server);
        if (unbuiltSixteenths != null && RecipeValues.derivedValue(item).isEmpty()) {
            return unbuiltSixteenths / 16.0;
        }
        IN_REFERENCE.set(true);
        try {
            return TradeEverythingApi.getValueSixteenths(new ItemStack(item)) / 16.0;
        } finally {
            IN_REFERENCE.set(false);
        }
    }

    private static int toSixteenths(double emeralds) {
        if (!Double.isFinite(emeralds)) return MAX_SIXTEENTHS;
        return (int) Math.max(1, Math.min(MAX_SIXTEENTHS, Math.round(emeralds * 16)));
    }
}
