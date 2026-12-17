package games.brennan.dungeontrain.perks.registry;

import games.brennan.dungeontrain.perks.PerksMod;
import games.brennan.dungeontrain.perks.effects.alchemist.PocketBrewingMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The menus perks open. */
public final class PerkMenus {

    private static final DeferredRegister<MenuType<?>> MENU_TYPES =
        DeferredRegister.create(Registries.MENU, PerksMod.NAMESPACE);

    /** Standless Brewing's pocket brewing stand; its bottle-slot count rides the open packet. */
    public static final DeferredHolder<MenuType<?>, MenuType<PocketBrewingMenu>> POCKET_BREWING =
        MENU_TYPES.register("pocket_brewing", () -> IMenuTypeExtension.create(PocketBrewingMenu::fromNetwork));

    private PerkMenus() {}

    public static void register(IEventBus modBus) {
        MENU_TYPES.register(modBus);
    }
}
