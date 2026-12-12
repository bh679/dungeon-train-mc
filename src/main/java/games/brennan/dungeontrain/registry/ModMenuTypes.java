package games.brennan.dungeontrain.registry;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.engine.EngineMenu;
import games.brennan.dungeontrain.perks.effects.builder.DriftGiftMenu;
import games.brennan.dungeontrain.player.FreePlayEnderChestMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Container menus registered by Dungeon Train.
 *
 * <p>The Free Play Ender Chest, which needs its own type because vanilla has no
 * nine-row chest menu and the client must know how many rows (and whether to offer the expand button)
 * before the screen opens — {@link IMenuTypeExtension#create} carries that in the open-screen packet —
 * and the Drifting Engine Block's coal screen.</p>
 */
public final class ModMenuTypes {

    public static final DeferredRegister<MenuType<?>> MENU_TYPES =
        DeferredRegister.create(Registries.MENU, DungeonTrain.MOD_ID);

    public static final DeferredHolder<MenuType<?>, MenuType<FreePlayEnderChestMenu>> FREE_PLAY_ENDER_CHEST =
        MENU_TYPES.register("ender_chest", () -> IMenuTypeExtension.create(FreePlayEnderChestMenu::fromNetwork));

    /** The Drifting Engine Block's coal screen — see {@link EngineMenu}. */
    public static final DeferredHolder<MenuType<?>, MenuType<EngineMenu>> ENGINE_BLOCK =
        MENU_TYPES.register("drifting_engine_block", () -> IMenuTypeExtension.create(EngineMenu::fromNetwork));

    /**
     * Drift Gift Repaid's chest-plus-gift-slot menu over a drifting carriage's storage. Its own type
     * because the extra slot sits outside vanilla's window; rows and payout rank ride the open packet.
     */
    public static final DeferredHolder<MenuType<?>, MenuType<DriftGiftMenu>> DRIFT_GIFT =
        MENU_TYPES.register("drift_gift", () -> IMenuTypeExtension.create(DriftGiftMenu::fromNetwork));

    /** Standless Brewing's pocket brewing stand; its bottle-slot count rides the open packet. */
    public static final DeferredHolder<MenuType<?>, MenuType<games.brennan.dungeontrain.perks.effects.alchemist.PocketBrewingMenu>> POCKET_BREWING =
        MENU_TYPES.register("pocket_brewing", () -> IMenuTypeExtension.create(games.brennan.dungeontrain.perks.effects.alchemist.PocketBrewingMenu::fromNetwork));

    /** The broker's consignment window; his name and the opening pane ride the open packet. */
    public static final DeferredHolder<MenuType<?>, MenuType<games.brennan.dungeontrain.trader.consign.ConsignmentMenu>> CONSIGNMENT =
        MENU_TYPES.register("consignment", () -> IMenuTypeExtension.create(games.brennan.dungeontrain.trader.consign.ConsignmentMenu::fromNetwork));

    /** The Dungeon Chest's fixed-slot screen; nothing rides the open packet. */
    public static final DeferredHolder<MenuType<?>, MenuType<games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu>> DUNGEON_CHEST =
        MENU_TYPES.register("dungeon_chest", () -> new MenuType<>(
            games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu::client, net.minecraft.world.flag.FeatureFlags.VANILLA_SET));

    private ModMenuTypes() {}

    public static void register(IEventBus modBus) {
        MENU_TYPES.register(modBus);
    }
}
