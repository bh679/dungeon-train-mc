package games.brennan.dungeontrain.perks.registry;

import games.brennan.dungeontrain.perks.PerksMod;
import games.brennan.dungeontrain.perks.item.CosmicAppleItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The perk apples. */
public final class PerkItems {

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(PerksMod.NAMESPACE);

    /**
     * Edible loot finds, three tiers of active perk points for this life
     * ({@link CosmicAppleItem}); deeper carriages hold the rarer ones
     * ({@code trainperks/CosmicAppleDrops}).
     */
    public static final DeferredItem<Item> COSMIC_APPLE = ITEMS.register(
        "cosmic_apple",
        () -> new CosmicAppleItem(new Item.Properties().stacksTo(8), 1)
    );

    public static final DeferredItem<Item> CELESTIAL_BITE = ITEMS.register(
        "celestial_bite",
        () -> new CosmicAppleItem(
            new Item.Properties().stacksTo(8).rarity(Rarity.RARE), 5)
    );

    public static final DeferredItem<Item> VIOLET_CORE = ITEMS.register(
        "violet_core",
        () -> new CosmicAppleItem(
            new Item.Properties().stacksTo(8).rarity(Rarity.EPIC), 10)
    );

    private PerkItems() {}

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
    }
}
