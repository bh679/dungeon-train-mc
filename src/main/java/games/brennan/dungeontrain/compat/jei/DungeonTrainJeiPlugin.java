package games.brennan.dungeontrain.compat.jei;

import games.brennan.dungeontrain.trainperks.PerksLaunch;
import games.brennan.dungeonperks.perks.registry.PerkItems;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.EngineScreen;
import games.brennan.dungeontrain.client.dungeonchest.TributeStashScreen;
import games.brennan.dungeontrain.compat.DisabledModContent;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.registration.IExtraIngredientRegistration;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Lists {@link DisabledModContent#JEI_EXTRA_ITEMS} in JEI. DT hides the biome mods' creative tabs, and JEI builds
 * its item list from the tabs, so those items would otherwise be missing from it. Loaded only by JEI's own
 * annotation scan — nothing references this class when JEI is not installed.
 */
@JeiPlugin
public final class DungeonTrainJeiPlugin implements IModPlugin {

    private static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "jei");

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void registerExtraIngredients(IExtraIngredientRegistration registration) {
        // Either creative setting on already lets the hidden tabs' contents reach JEI; adding them again would list them twice.
        // The extras are BetterNether's (the Cincinnasite Forge); its own tabs setting brings them back the same way.
        if (ClientDisplayConfig.isCreativeModBlockTabs() || ClientDisplayConfig.isCreativeModBlocksInSearch()
            || ClientDisplayConfig.isBetterNetherTabs()) {
            return;
        }
        List<ItemStack> extras = new ArrayList<>();
        for (String id : DisabledModContent.JEI_EXTRA_ITEMS) {
            BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id))
                .map(ItemStack::new)
                .ifPresent(extras::add);
        }
        registration.addExtraItemStacks(extras);
    }

    /** Screens that draw past the window JEI knows about: the stash, and an engine with its Logbook open. */
    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGuiContainerHandler(TributeStashScreen.class, new IGuiContainerHandler<>() {
            @Override
            public List<Rect2i> getGuiExtraAreas(TributeStashScreen screen) {
                return screen.extraAreas();
            }
        });
        registration.addGuiContainerHandler(EngineScreen.class, new IGuiContainerHandler<>() {
            @Override
            public List<Rect2i> getGuiExtraAreas(EngineScreen screen) {
                return screen.extraAreas();
            }
        });
    }

    /**
     * Applies DT's JEI on/off setting, removes the editor-only blocks ({@link EditorBlocksInJei}), then keeps
     * perk items out of JEI until perks launch (PerksGate), as they stay out of the creative tab.
     */
    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        // JEI starts with its overlays on; DT's setting (off by default) decides. See JeiGate.
        JeiGate.applySetting();
        // Editor-only blocks stay in the creative tabs, never in JEI.
        runtime.getIngredientManager().removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK, EditorBlocksInJei.stacks());
        if (PerksLaunch.live()) return;
        List<ItemStack> perkItems = List.of(
            new ItemStack(PerkItems.COSMIC_APPLE.get()),
            new ItemStack(PerkItems.CELESTIAL_BITE.get()),
            new ItemStack(PerkItems.VIOLET_CORE.get()),
            new ItemStack(games.brennan.dungeontrain.registry.ModItems.TRIBUTE_CASSETTE.get()),
            new ItemStack(games.brennan.dungeontrain.registry.ModBlocks.TRIBUTE_CHEST_ITEM.get()));
        runtime.getIngredientManager().removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK, perkItems);
    }
}
