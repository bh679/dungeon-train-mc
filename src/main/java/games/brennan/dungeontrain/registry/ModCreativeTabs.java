package games.brennan.dungeontrain.registry;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.menu.PrefabTabState;
import games.brennan.dungeontrain.editor.LootPrefabStore;
import games.brennan.dungeontrain.event.PrefabUseHandler;
import games.brennan.dungeontrain.net.PrefabRegistrySyncPacket;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredHolder;

/**
 * Custom {@link CreativeModeTab}s for prefab browsing. Each tab is populated
 * from {@link PrefabTabState} (synced on login) — entries are vanilla
 * {@code BlockItem} stacks (oak_planks, chest, barrel, etc.) so the icon
 * matches the source block exactly. A discriminator NBT tag
 * ({@link PrefabUseHandler#NBT_BV_PREFAB_ID} or
 * {@link PrefabUseHandler#NBT_LOOT_PREFAB_ID}) tells the use handler how to
 * interpret the stack on right-click.
 */
public final class ModCreativeTabs {

    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(
        Registries.CREATIVE_MODE_TAB, DungeonTrain.MOD_ID);

    /** Vista's Television item, looked up by id like the rest of DT's Vista content. */
    static final ResourceLocation VISTA_TELEVISION = ResourceLocation.fromNamespaceAndPath("vista", "television");

    /** Exposure's photo frames, looked up by id like {@link #VISTA_TELEVISION}. */
    static final ResourceLocation EXPOSURE_PHOTOGRAPH_FRAME =
        ResourceLocation.fromNamespaceAndPath("exposure", "photograph_frame");
    static final ResourceLocation EXPOSURE_GLASS_PHOTOGRAPH_FRAME =
        ResourceLocation.fromNamespaceAndPath("exposure", "glass_photograph_frame");

    /**
     * The special potions the train hands out or will: vanilla Luck, DT's Luck II, and Dungeon Totems'
     * Zombification and Morphing (looked up by id; absent without Dungeon Totems).
     */
    static final java.util.List<ResourceLocation> NARRATIVE_POTIONS = java.util.List.of(
        ResourceLocation.withDefaultNamespace("luck"),
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "strong_luck"),
        ResourceLocation.fromNamespaceAndPath("dungeontotems", "zombification"),
        ResourceLocation.fromNamespaceAndPath("dungeontotems", "morphing"));

    /** Edible Backpacks' two items, looked up by id like {@link #VISTA_TELEVISION}. */
    static final ResourceLocation EDIBLE_BACKPACK =
        ResourceLocation.fromNamespaceAndPath("ediblebackpacks", "edible_backpack");
    static final ResourceLocation GOLDEN_EDIBLE_BACKPACK =
        ResourceLocation.fromNamespaceAndPath("ediblebackpacks", "golden_edible_backpack");

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> PREFAB_VARIANTS = TABS.register(
        "prefab_variants",
        () -> CreativeModeTab.builder()
            .title(Component.translatable("gui.dungeontrain.prefab_tab.variants"))
            .icon(() -> new ItemStack(ModBlocks.VARIANT_PLACEHOLDER_ITEM.get()))
            .displayItems((parameters, output) -> {
                for (PrefabRegistrySyncPacket.VariantEntry entry : PrefabTabState.variantEntries()) {
                    ItemStack stack = buildPrefabStack(
                        entry.iconBlockId(), ModBlocks.VARIANT_PLACEHOLDER_ITEM.get(),
                        PrefabUseHandler.NBT_BV_PREFAB_ID, entry.id(), entry.committed());
                    output.accept(stack);
                }
            })
            .build()
    );

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> PREFAB_LOOT = TABS.register(
        "prefab_loot",
        () -> CreativeModeTab.builder()
            .title(Component.translatable("gui.dungeontrain.prefab_tab.loot"))
            .icon(() -> new ItemStack(Items.CHEST))
            .displayItems((parameters, output) -> {
                for (PrefabRegistrySyncPacket.LootEntry entry : PrefabTabState.lootEntries()) {
                    if (!LootPrefabStore.CATEGORY_LOOT.equals(entry.category())) continue;
                    ItemStack stack = buildPrefabStack(
                        entry.iconBlockId(), Items.CHEST,
                        PrefabUseHandler.NBT_LOOT_PREFAB_ID, entry.id(), entry.committed());
                    output.accept(stack);
                }
            })
            .build()
    );

    /**
     * Loot prefabs authored on armor stands or item frames. Combined into a
     * single tab so the two adjacent entity-loot flows stay near each other;
     * the underlying category field is still granular ({@code armor_stand}
     * vs {@code item_frame}) so a future split into two tabs is a one-line
     * filter change.
     */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> PREFAB_LOOT_ENTITY = TABS.register(
        "prefab_loot_entity",
        () -> CreativeModeTab.builder()
            .title(Component.translatable("gui.dungeontrain.prefab_tab.loot_entity"))
            .icon(() -> new ItemStack(Items.ARMOR_STAND))
            .displayItems((parameters, output) -> {
                for (PrefabRegistrySyncPacket.LootEntry entry : PrefabTabState.lootEntries()) {
                    String cat = entry.category();
                    if (!LootPrefabStore.CATEGORY_ARMOR_STAND.equals(cat)
                        && !LootPrefabStore.CATEGORY_ITEM_FRAME.equals(cat)) continue;
                    Item fallback = LootPrefabStore.CATEGORY_ITEM_FRAME.equals(cat)
                        ? Items.ITEM_FRAME : Items.ARMOR_STAND;
                    ItemStack stack = buildPrefabStack(
                        entry.iconBlockId(), fallback,
                        PrefabUseHandler.NBT_LOOT_PREFAB_ID, entry.id(), entry.committed());
                    output.accept(stack);
                }
            })
            .build()
    );

    /**
     * Narrative content tab — collects every mod item and block that drives
     * in-world story delivery. Currently:
     * <ul>
     *   <li>{@link ModItems#RANDOM_BOOK} — placeholder for the chest-loot
     *       random-book intercept (substitutes a stamped vanilla written book
     *       at carriage-spawn time).</li>
     *   <li>{@link ModItems#RANDOM_PLAYERBOOK} — sibling placeholder that
     *       substitutes an exclusively player-written community book (local
     *       fallback when the shared pool is unavailable).</li>
     *   <li>{@link ModItems#RANDOM_LEADERBOARD_BOOK} — sibling placeholder
     *       that substitutes a ranked list of the top players in one
     *       category, fetched from the relay.</li>
     *   <li>{@link ModItems#RANDOM_STAT_BOOK} — sibling placeholder that
     *       substitutes a note signed by Faulthurst naming one number from
     *       the reader's current run.</li>
     *   <li>{@link ModItems#STATS_BOOK} — the loot-facing coin-flip between
     *       the two above, and the one ordinary loot tables place.</li>
     *   <li>Dungeon Train Flags 1-8
     *       ({@link games.brennan.dungeontrain.block.flag.FlagPlaceholders}) — roll into logo
     *       banners when a template stamps.</li>
     *   <li>Edible Backpacks' backpack and golden backpack ({@link #EDIBLE_BACKPACK},
     *       {@link #GOLDEN_EDIBLE_BACKPACK}).</li>
     *   <li>{@link ModBlocks#NARRATIVE_LECTERN_ITEM} — progression-aware
     *       lectern variant (also remains in vanilla FUNCTIONAL_BLOCKS for
     *       discoverability).</li>
     *   <li>Vanilla bookshelf and chiseled bookshelf.</li>
     *   <li>{@link #NARRATIVE_POTIONS}: Luck, Luck II, Zombification and Morphing, as drinkable potions.</li>
     *   <li>{@link ModItems#RANDOM_PLAYERPHOTO} — placeholder that substitutes
     *       a community photo from the relay pool when a container rolls.</li>
     *   <li>{@link ModItems#RANDOM_PLAYERPHOTOALBUM} / {@link ModItems#YOUR_PHOTOALBUM} — someone
     *       else's album (read-only, burns on close) and the holder's own album.</li>
     *   <li>Exposure's photograph frame and glass photograph frame.</li>
     *   <li>Vista's Television ({@link #VISTA_TELEVISION}) — shows the Live Feed by itself.</li>
     * </ul>
     */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> NARRATIVE = TABS.register(
        "narrative",
        () -> CreativeModeTab.builder()
            .title(Component.translatable("gui.dungeontrain.creative_tab.narrative"))
            .icon(() -> new ItemStack(Items.WRITTEN_BOOK))
            .displayItems((parameters, output) -> {
                output.accept(ModItems.RANDOM_BOOK.get());
                output.accept(ModItems.RANDOM_PLAYERBOOK.get());
                output.accept(ModItems.RANDOM_LEADERBOARD_BOOK.get());
                output.accept(ModItems.RANDOM_STAT_BOOK.get());
                output.accept(ModItems.STATS_BOOK.get());
                output.accept(ModItems.RANDOM_POTION.get());
                // Perk items stay out of the tab until perks launch (PerksGate).
                if (games.brennan.dungeontrain.perks.PerksGate.LAUNCHED) {
                    output.accept(ModItems.COSMIC_APPLE.get());
                    output.accept(ModItems.CELESTIAL_BITE.get());
                    output.accept(ModItems.VIOLET_CORE.get());
                }
                output.accept(ModItems.RANDOM_GOOD_POTION.get());
                output.accept(ModItems.RANDOM_BAD_POTION.get());
                acceptPotions(output, parameters.holders(), NARRATIVE_POTIONS);
                output.accept(ModItems.RANDOM_POTTERY_SHERD.get());
                output.accept(ModItems.RANDOM_GOAT_HORN.get());
                output.accept(ModItems.RANDOM_TOTEM.get());
                // The Dungeon Train flags: editor-only placeholders that roll into logo banners.
                for (var flag : games.brennan.dungeontrain.block.flag.FlagPlaceholders.items()) {
                    output.accept(flag.get());
                }
                acceptIfPresent(output, EDIBLE_BACKPACK);
                acceptIfPresent(output, GOLDEN_EDIBLE_BACKPACK);
                output.accept(ModBlocks.NARRATIVE_LECTERN_ITEM.get());
                output.accept(Items.BOOKSHELF);
                output.accept(Items.CHISELED_BOOKSHELF);
                output.accept(ModItems.LIVE_HEADPIECE.get());
                // Vista's Television — it tunes itself to the Live Feed (mixin.vista.TVBlockMixin).
                acceptIfPresent(output, VISTA_TELEVISION);
                // No Live Feed Cassette or camcorder placeholder: TVs tune themselves, and neither is
                // ever a player's item (event.UnobtainableLiveItems).
                output.accept(ModItems.RANDOM_PLAYERPHOTO.get());
                output.accept(ModItems.RANDOM_PLAYERPHOTOALBUM.get());
                output.accept(ModItems.YOUR_PHOTOALBUM.get());
                acceptIfPresent(output, EXPOSURE_PHOTOGRAPH_FRAME);
                acceptIfPresent(output, EXPOSURE_GLASS_PHOTOGRAPH_FRAME);
                // The one camera players get — Exposure's own tab is hidden (DisabledModContent).
                output.accept(games.brennan.dungeontrain.compat.DisposableCamera.create());
            })
            .build()
    );

    /**
     * The stage placeholder blocks, grouped by material family — see
     * {@link games.brennan.dungeontrain.block.stage.StageBlocksTabLayout}.
     */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> STAGE_BLOCKS = TABS.register(
        "stage_blocks",
        () -> CreativeModeTab.builder()
            .title(Component.translatable("gui.dungeontrain.creative_tab.stage_blocks"))
            .icon(() -> new ItemStack(
                games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks.items().get(0).get()))
            .displayItems((parameters, output) -> {
                java.util.Map<String, Item> byName = new java.util.HashMap<>();
                for (var item : games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks.items()) {
                    byName.put(item.getId().getPath(), item.get());
                }
                // Exactly the layout's items: CreativeStageBlocksLayoutMixin pads the rows only when
                // the count matches, so anything extra here collapses the whole tab.
                for (String name : games.brennan.dungeontrain.block.stage.StageBlocksTabLayout.names()) {
                    output.accept(byName.get(name));
                }
            })
            .build()
    );

    /**
     * The Track Stage placeholder blocks ({@code trackstage_*}), laid out like Stage Blocks. Filled
     * only while the editor's resident category is Tracks &amp; Tunnels
     * ({@link games.brennan.dungeontrain.client.ClientEditorCategory}); an empty tab is not drawn, so
     * everywhere else it is hidden. Contents are only ever built on the client.
     */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TRACK_STAGE_BLOCKS = TABS.register(
        "track_stage_blocks",
        () -> CreativeModeTab.builder()
            .title(Component.translatable("gui.dungeontrain.creative_tab.track_stage_blocks"))
            .icon(() -> new ItemStack(
                games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks.items().get(0).get()))
            .displayItems((parameters, output) -> {
                if (!tracksEditorOnClient()) return;
                java.util.Map<String, Item> byName = new java.util.HashMap<>();
                for (var item : games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks.items()) {
                    byName.put(item.getId().getPath(), item.get());
                }
                // Exactly the layout's items, as for Stage Blocks (CreativeStageBlocksLayoutMixin).
                for (String name : games.brennan.dungeontrain.block.stage.StageBlocksTabLayout.trackNames()) {
                    output.accept(byName.get(name));
                }
            })
            .build()
    );

    private ModCreativeTabs() {}

    /** True on a client whose editor is on Tracks &amp; Tunnels; false on a dedicated server. */
    private static boolean tracksEditorOnClient() {
        return net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT
            && games.brennan.dungeontrain.client.ClientEditorCategory.onTracks();
    }

    /** Add another mod's item by id, skipping it when that mod's item isn't registered. */
    /** Each potion in {@code ids} that is registered, as a drinkable bottle; unknown ids are skipped. */
    private static void acceptPotions(CreativeModeTab.Output output, net.minecraft.core.HolderLookup.Provider holders,
                                      java.util.List<ResourceLocation> ids) {
        var potions = holders.lookupOrThrow(Registries.POTION);
        for (ResourceLocation id : ids) {
            potions.get(net.minecraft.resources.ResourceKey.create(Registries.POTION, id)).ifPresent(potion ->
                output.accept(net.minecraft.world.item.alchemy.PotionContents.createItemStack(Items.POTION, potion)));
        }
    }

    private static void acceptIfPresent(CreativeModeTab.Output output, ResourceLocation id) {
        Item item = BuiltInRegistries.ITEM.get(id);
        if (item != Items.AIR) output.accept(item);
    }

    public static void register(IEventBus modBus) {
        TABS.register(modBus);
    }

    /**
     * Build a vanilla {@code BlockItem} stack for {@code blockIdString} with
     * an NBT discriminator the use handler can read. Falls back to
     * {@code fallbackItem} if the block id doesn't resolve to a real item
     * (e.g. blocks with no item form). When {@code committed} is false the
     * stack also gets {@link PrefabUseHandler#NBT_PREFAB_UNCOMMITTED} so the
     * slot mixin renders a tinted background — visual cue that the prefab
     * exists only in user config and hasn't been promoted to the source tree.
     */
    private static ItemStack buildPrefabStack(String blockIdString, Item fallbackItem,
                                              String nbtKey, String prefabId, boolean committed) {
        ResourceLocation rl = ResourceLocation.tryParse(blockIdString);
        Item item = fallbackItem;
        if (rl != null) {
            Block block = BuiltInRegistries.BLOCK.get(rl);
            if (block != null) {
                Item resolved = block.asItem();
                if (resolved != Items.AIR) item = resolved;
            }
            // Item-only ids (armor_stand, item_frame, glow_item_frame, …) don't
            // resolve via the Block registry — fall through to the Item
            // registry so entity-category prefabs show with their item icon.
            if (item == fallbackItem) {
                Item itemOnly = BuiltInRegistries.ITEM.get(rl);
                if (itemOnly != Items.AIR) item = itemOnly;
            }
        }
        ItemStack stack = new ItemStack(item);
        CompoundTag tag = new CompoundTag();
        tag.putString(nbtKey, prefabId);
        if (!committed) tag.putBoolean(PrefabUseHandler.NBT_PREFAB_UNCOMMITTED, true);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }
}
