package games.brennan.dungeontrain.registry;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.block.ConstellationHazeBlock;
import games.brennan.dungeontrain.block.ConstellationWindowBlock;
import games.brennan.dungeontrain.block.ForcedAirBlock;
import games.brennan.dungeontrain.block.PhotographFrameBlock;
import games.brennan.dungeontrain.block.SkyboxBlock;
import games.brennan.dungeontrain.block.SkyboxSky;
import games.brennan.dungeontrain.block.VariantPlaceholderBlock;
import games.brennan.dungeontrain.block.engine.EngineBlock;
import games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks;
import games.brennan.dungeontrain.narrative.block.NarrativeLecternBlock;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Mod-side block registry. Wires custom blocks via the mod-event bus during
 * construction.
 *
 * <p>First (and currently only) entry: {@link #NARRATIVE_LECTERN} — a
 * progression-aware lectern variant. Reuses vanilla
 * {@link net.minecraft.world.level.block.entity.LecternBlockEntity} via
 * {@link games.brennan.dungeontrain.narrative.block.NarrativeLecternHooks}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ModBlocks {

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(DungeonTrain.MOD_ID);
    public static final DeferredRegister.Items BLOCK_ITEMS = DeferredRegister.createItems(DungeonTrain.MOD_ID);

    /**
     * The narrative_lectern block. Identical render / hitbox to vanilla
     * lectern; lazy per-player book resolution on right-click.
     */
    public static final DeferredBlock<NarrativeLecternBlock> NARRATIVE_LECTERN = BLOCKS.register(
        "narrative_lectern",
        () -> new NarrativeLecternBlock(
            BlockBehaviour.Properties.ofFullCopy(Blocks.LECTERN)
                .lightLevel(s -> 12)
        )
    );

    /** Matching {@link BlockItem} so the block is craftable / placeable. */
    public static final DeferredItem<BlockItem> NARRATIVE_LECTERN_ITEM = BLOCK_ITEMS.register(
        "narrative_lectern",
        () -> new BlockItem(NARRATIVE_LECTERN.get(), new Item.Properties())
    );

    /**
     * Shared properties for every skybox variant.
     *
     * <p>{@code strength(-1, 3600000.8)} is vanilla's bedrock/barrier pair — negative destroy
     * time makes it unmineable in survival (creative can still break it) and the resistance
     * makes it blast-proof. Deliberately <b>no</b> {@code noOcclusion()}: we want vanilla to
     * treat it as opaque so it culls neighbouring faces and whole sections behind the hole.
     * Light is the one exception, and it is handled on the block rather than here — see
     * {@link SkyboxBlock#getLightBlock}.</p>
     */
    private static BlockBehaviour.Properties skyboxProperties(MapColor color) {
        return BlockBehaviour.Properties.of()
            .mapColor(color)
            .strength(-1.0F, 3600000.8F)
            .noLootTable()
            .noTerrainParticles()
            .isValidSpawn((state, level, pos, type) -> false)
            .pushReaction(PushReaction.BLOCK)
            .sound(SoundType.GLASS);
    }

    /** Reveals whatever sky vanilla drew this frame. See {@link SkyboxSky#LIVE}. */
    public static final DeferredBlock<SkyboxBlock> SKYBOX_BLOCK = BLOCKS.register(
        SkyboxSky.LIVE.blockName(),
        () -> new SkyboxBlock(SkyboxSky.LIVE, skyboxProperties(MapColor.COLOR_LIGHT_BLUE))
    );

    /** The above-ground overworld sky, correct at any Y. See {@link SkyboxSky#SURFACE}. */
    public static final DeferredBlock<SkyboxBlock> SKYBOX_SURFACE = BLOCKS.register(
        SkyboxSky.SURFACE.blockName(),
        () -> new SkyboxBlock(SkyboxSky.SURFACE, skyboxProperties(MapColor.COLOR_LIGHT_BLUE))
    );

    /** The End starfield. */
    public static final DeferredBlock<SkyboxBlock> SKYBOX_END = BLOCKS.register(
        SkyboxSky.END.blockName(),
        () -> new SkyboxBlock(SkyboxSky.END, skyboxProperties(MapColor.COLOR_BLACK))
    );

    /** The Nether sky. */
    public static final DeferredBlock<SkyboxBlock> SKYBOX_NETHER = BLOCKS.register(
        SkyboxSky.NETHER.blockName(),
        () -> new SkyboxBlock(SkyboxSky.NETHER, skyboxProperties(MapColor.COLOR_RED))
    );

    /** The upside-down band's sky, sun and moon orbiting the horizon. */
    public static final DeferredBlock<SkyboxBlock> SKYBOX_UPSIDE_DOWN = BLOCKS.register(
        SkyboxSky.UPSIDE_DOWN.blockName(),
        () -> new SkyboxBlock(SkyboxSky.UPSIDE_DOWN, skyboxProperties(MapColor.COLOR_LIGHT_BLUE))
    );

    /** Night on both halves of the day, no sunrise. See {@link SkyboxSky#NIGHT}. */
    public static final DeferredBlock<SkyboxBlock> SKYBOX_NIGHT = BLOCKS.register(
        SkyboxSky.NIGHT.blockName(),
        () -> new SkyboxBlock(SkyboxSky.NIGHT, skyboxProperties(MapColor.COLOR_BLACK))
    );

    /** A permanent dawn sweeping sideways round the horizon. See {@link SkyboxSky#SUNRISE}. */
    public static final DeferredBlock<SkyboxBlock> SKYBOX_SUNRISE = BLOCKS.register(
        SkyboxSky.SUNRISE.blockName(),
        () -> new SkyboxBlock(SkyboxSky.SUNRISE, skyboxProperties(MapColor.COLOR_ORANGE))
    );

    /**
     * Shared properties for the two constellation blocks: walk-in, never stand-on. {@code noCollission}
     * also clears occlusion, and the pair are never suffocating or view-blocking, so a camera inside
     * one sees the world as before. No loot, and only do anything where perks are on. How hard each
     * is to break is the block's own: see {@link #constellationWindowProperties()} and
     * {@link #constellationHazeProperties()}.
     */
    private static BlockBehaviour.Properties constellationProperties() {
        return BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_BLUE)
            .noCollission()
            .noOcclusion()
            .noLootTable()
            .isValidSpawn((state, level, pos, type) -> false)
            .isSuffocating((state, level, pos) -> false)
            .isViewBlocking((state, level, pos) -> false)
            .isRedstoneConductor((state, level, pos) -> false)
            .pushReaction(PushReaction.BLOCK);
    }

    /** Glass's hardness: the cosmic carpet breaks as quickly as a glass pane, by hand or any tool. */
    static final float CONSTELLATION_WINDOW_HARDNESS = 0.3F;

    /**
     * The cosmic carpet: mined like glass, with glass's sound and shatter (its particle is blue stained
     * glass), and destroyed by it: no loot, you get nothing back.
     */
    private static BlockBehaviour.Properties constellationWindowProperties() {
        return constellationProperties()
            .strength(CONSTELLATION_WINDOW_HARDNESS)
            .sound(SoundType.GLASS);
    }

    /** The haze: unmineable in survival; it only reaches a world through {@code /give} or {@code /setblock}. */
    private static BlockBehaviour.Properties constellationHazeProperties() {
        return constellationProperties()
            .strength(-1.0F, 3600000.8F)
            .noTerrainParticles()
            .sound(SoundType.AMETHYST);
    }

    /** Constellation block, look 1: a skybox window onto the constellation sky. */
    public static final DeferredBlock<ConstellationWindowBlock> CONSTELLATION_WINDOW = BLOCKS.register(
        SkyboxSky.CONSTELLATION.blockName(), () -> new ConstellationWindowBlock(constellationWindowProperties()));

    /** Constellation block, look 2: a translucent starry haze. */
    public static final DeferredBlock<ConstellationHazeBlock> CONSTELLATION_HAZE = BLOCKS.register(
        "constellation_haze", () -> new ConstellationHazeBlock(constellationHazeProperties()));

    /** Block items for {@code /give}; deliberately in no creative tab. */
    public static final DeferredItem<BlockItem> CONSTELLATION_WINDOW_ITEM = BLOCK_ITEMS.register(
        SkyboxSky.CONSTELLATION.blockName(), () -> new BlockItem(CONSTELLATION_WINDOW.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> CONSTELLATION_HAZE_ITEM = BLOCK_ITEMS.register(
        "constellation_haze", () -> new BlockItem(CONSTELLATION_HAZE.get(), new Item.Properties()));

    /** Matching {@link BlockItem}s so the blocks can be placed from the creative tab. */
    public static final DeferredItem<BlockItem> SKYBOX_BLOCK_ITEM = BLOCK_ITEMS.register(
        SkyboxSky.LIVE.blockName(), () -> new BlockItem(SKYBOX_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> SKYBOX_SURFACE_ITEM = BLOCK_ITEMS.register(
        SkyboxSky.SURFACE.blockName(), () -> new BlockItem(SKYBOX_SURFACE.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> SKYBOX_END_ITEM = BLOCK_ITEMS.register(
        SkyboxSky.END.blockName(), () -> new BlockItem(SKYBOX_END.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> SKYBOX_NETHER_ITEM = BLOCK_ITEMS.register(
        SkyboxSky.NETHER.blockName(), () -> new BlockItem(SKYBOX_NETHER.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> SKYBOX_UPSIDE_DOWN_ITEM = BLOCK_ITEMS.register(
        SkyboxSky.UPSIDE_DOWN.blockName(), () -> new BlockItem(SKYBOX_UPSIDE_DOWN.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> SKYBOX_NIGHT_ITEM = BLOCK_ITEMS.register(
        SkyboxSky.NIGHT.blockName(), () -> new BlockItem(SKYBOX_NIGHT.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> SKYBOX_SUNRISE_ITEM = BLOCK_ITEMS.register(
        SkyboxSky.SUNRISE.blockName(), () -> new BlockItem(SKYBOX_SUNRISE.get(), new Item.Properties()));

    /**
     * The block-variant editor's empty-placeholder sentinel — see {@link VariantPlaceholderBlock}.
     * Same unmineable / blast-proof / no-drop pair as the skyboxes, but {@code noOcclusion()} so the
     * translucent cube does not cull the faces of whatever the author builds behind it.
     */
    public static final DeferredBlock<VariantPlaceholderBlock> VARIANT_PLACEHOLDER = BLOCKS.register(
        "variant_placeholder",
        () -> new VariantPlaceholderBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.NONE)
                .strength(-1.0F, 3600000.8F)
                .noLootTable()
                .noOcclusion()
                .noTerrainParticles()
                .isValidSpawn((state, level, pos, type) -> false)
                // Never suffocating or view-blocking: the default derives both from the cached
                // context-free collision shape, which is a full cube (CollisionContext.empty()
                // answers "above" to the scaffolding test), so a head inside a marker got the
                // dark in-wall overlay drawn over the view.
                .isSuffocating((state, level, pos) -> false)
                .isViewBlocking((state, level, pos) -> false)
                .pushReaction(PushReaction.BLOCK)
                .sound(SoundType.GLASS)
        )
    );

    public static final DeferredItem<BlockItem> VARIANT_PLACEHOLDER_ITEM = BLOCK_ITEMS.register(
        "variant_placeholder", () -> new BlockItem(VARIANT_PLACEHOLDER.get(), new Item.Properties()));

    /**
     * Forced Air — air in the editor, and written as plain air over water or terrain in live runs.
     * See {@link ForcedAirBlock} and {@link games.brennan.dungeontrain.block.ForcedAir}. Properties
     * follow vanilla's light block: replaceable, unbreakable, no drops, no occlusion.
     */
    public static final DeferredBlock<ForcedAirBlock> FORCED_AIR = BLOCKS.register(
        "forced_air",
        () -> new ForcedAirBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.NONE)
                .replaceable()
                .strength(-1.0F, 3600000.8F)
                .noLootTable()
                .noOcclusion()
                .noTerrainParticles()
                .isValidSpawn((state, level, pos, type) -> false)
                .isSuffocating((state, level, pos) -> false)
                .isViewBlocking((state, level, pos) -> false)
                .pushReaction(PushReaction.DESTROY)
        )
    );

    public static final DeferredItem<BlockItem> FORCED_AIR_ITEM = BLOCK_ITEMS.register(
        "forced_air", () -> new BlockItem(FORCED_AIR.get(), new Item.Properties()));

    /**
     * Exposure's hanging photo frame as blocks, so it rides the train — see {@link PhotographFrameBlock}.
     * No {@link BlockItem}: players hang it with Exposure's own frame items. Breaks in one hit like
     * the entity; drops come from the block entity, not a loot table.
     */
    public static final DeferredBlock<PhotographFrameBlock> PHOTOGRAPH_FRAME = BLOCKS.register(
        "photograph_frame",
        () -> new PhotographFrameBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.NONE)
                .instabreak()
                .noCollission()
                .noOcclusion()
                .noLootTable()
                .isValidSpawn((state, level, pos, type) -> false)
                .pushReaction(PushReaction.DESTROY)
                .sound(SoundType.WOOD)
        )
    );

    /**
     * The Drifting Engine Block: what makes a carriage drift — see {@link EngineBlock}. Creative and
     * editor only, so no recipe. Mines exactly like obsidian (same hardness and blast resistance, and
     * the {@code mineable/pickaxe} + {@code needs_diamond_tool} tags, so a diamond pickaxe is fast and
     * anything else slow), but always drops itself whatever the tool — see
     * {@link EngineBlock#canHarvestBlock}. Its coal is burnt and never drops.
     */
    public static final DeferredBlock<EngineBlock> ENGINE_BLOCK = BLOCKS.register(
        "drifting_engine_block",
        () -> new EngineBlock(
            BlockBehaviour.Properties.ofFullCopy(Blocks.OBSIDIAN)
                .mapColor(MapColor.COLOR_BLACK)
                .lightLevel(EngineBlock::lightLevel)
                .sound(SoundType.METAL)
        )
    );

    public static final DeferredItem<BlockItem> ENGINE_BLOCK_ITEM = BLOCK_ITEMS.register(
        "drifting_engine_block", () -> new BlockItem(ENGINE_BLOCK.get(), new Item.Properties()));

    /**
     * The Dungeon Chest: opens on the player's own gear, the same in every Dungeon Chest of every life —
     * see {@link games.brennan.dungeontrain.block.dungeonchest.DungeonChestBlock}. Placed in templates only:
     * no recipe, no drop, and like the variant placeholder survival can't mine it or blow it up, while
     * creative (and so the editor) still breaks it. Sounds and particles are a dark oak chest's.
     */
    public static final DeferredBlock<games.brennan.dungeontrain.block.dungeonchest.DungeonChestBlock> DUNGEON_CHEST =
        BLOCKS.register("dungeon_chest", () -> new games.brennan.dungeontrain.block.dungeonchest.DungeonChestBlock(
            BlockBehaviour.Properties.ofFullCopy(Blocks.CHEST)
                .mapColor(MapColor.COLOR_BROWN)
                .strength(-1.0F, 3600000.8F)
                .noLootTable()));

    public static final DeferredItem<BlockItem> DUNGEON_CHEST_ITEM = BLOCK_ITEMS.register(
        "dungeon_chest", () -> new BlockItem(DUNGEON_CHEST.get(), new Item.Properties()));

    /**
     * The Engine Star a cosmic apple puts at the player's feet, a carpet-thin night-sky window — see
     * {@link games.brennan.dungeontrain.block.EngineStarBlock}. No {@link BlockItem}, no loot, no
     * collision: {@code perks/EngineStarPlacement} places and removes it. It can also be mined, as
     * quickly as glass and with glass's sound and shatter, and is destroyed by it: you get nothing.
     */
    /** Glass's hardness: the Engine Star breaks as quickly as a glass pane, by hand or any tool. */
    static final float ENGINE_STAR_HARDNESS = 0.3F;

    public static final DeferredBlock<games.brennan.dungeontrain.block.EngineStarBlock> ENGINE_STAR = BLOCKS.register(
        "engine_star",
        () -> new games.brennan.dungeontrain.block.EngineStarBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_PURPLE)
                .strength(ENGINE_STAR_HARDNESS)
                .noCollission()
                .noOcclusion()
                .noLootTable()
                .lightLevel(state -> 7)
                .isValidSpawn((state, level, pos, type) -> false)
                .pushReaction(PushReaction.BLOCK)
                .sound(SoundType.GLASS)
        )
    );

    /** Obsidian's hardness and blast resistance: the mailbox mines like obsidian. */
    static final float MAILBOX_HARDNESS = 50.0F;
    static final float MAILBOX_RESISTANCE = 1200.0F;
    /** Its copper-bulb lamp, while it holds mail: bright enough to light the carriage around it. */
    static final int MAILBOX_LIGHT = 12;

    /**
     * The mailbox the train puts in a carriage for a player with mail, a dispenser-shaped cube with a button
     * — see {@link games.brennan.dungeontrain.block.mail.MailboxBlock}. No {@link BlockItem}, no loot:
     * {@code mail/MailboxDelivery} places it and it goes by itself once empty. Mines like obsidian (same
     * hardness and blast resistance, diamond pickaxe via the block tags); mined, it drops only the letters
     * it still holds.
     */
    public static final DeferredBlock<games.brennan.dungeontrain.block.mail.MailboxBlock> MAILBOX = BLOCKS.register(
        "mailbox",
        () -> new games.brennan.dungeontrain.block.mail.MailboxBlock(
            BlockBehaviour.Properties.of()
                .mapColor(state -> state.getValue(games.brennan.dungeontrain.block.mail.MailboxBlock.FINISH).mapColor())
                .strength(MAILBOX_HARDNESS, MAILBOX_RESISTANCE)
                .requiresCorrectToolForDrops()
                .noLootTable()
                .lightLevel(state -> state.getValue(games.brennan.dungeontrain.block.mail.MailboxBlock.LIT) ? MAILBOX_LIGHT : 0)
                .isValidSpawn((state, level, pos, type) -> false)
                .pushReaction(PushReaction.BLOCK)
                .sound(SoundType.COPPER)
        )
    );

    /**
     * The Tribute Chest ({@link games.brennan.dungeontrain.block.tribute.TributeChestBlock}): placed in each
     * tribute room as it stands, opening its owner's chest stored outside the world. Can't be broken
     * (bedrock's hardness), drops nothing. Its block item is for {@code /give} and the editor only.
     */
    public static final DeferredBlock<games.brennan.dungeontrain.block.tribute.TributeChestBlock> TRIBUTE_CHEST = BLOCKS.register(
        "tribute_chest",
        () -> new games.brennan.dungeontrain.block.tribute.TributeChestBlock(
            BlockBehaviour.Properties.of()
                .mapColor(net.minecraft.world.level.material.MapColor.GOLD)
                .strength(-1.0F, 3600000.0F)
                .noOcclusion()
                .noLootTable()
                .isValidSpawn((state, level, pos, type) -> false)
                .pushReaction(PushReaction.BLOCK)
                .sound(SoundType.WOOD)
        )
    );
    public static final DeferredItem<BlockItem> TRIBUTE_CHEST_ITEM = BLOCK_ITEMS.register(
        "tribute_chest", () -> new BlockItem(TRIBUTE_CHEST.get(), new Item.Properties()));

    /**
     * The stage placeholder blocks ({@code stage_block_1..10}, stairs/slab slots, button, plate and
     * the wood set) — registered in bulk by {@link StagePlaceholderBlocks}, which owns the catalogue.
     * Static-init ordering: this runs after the fields above, so the deferred registers exist.
     */
    static {
        StagePlaceholderBlocks.register(BLOCKS, BLOCK_ITEMS);
        // The Track Stage set (trackstage_*): same catalogue, its own per-stage palette.
        games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks.register(BLOCKS, BLOCK_ITEMS);
        games.brennan.dungeontrain.block.flag.FlagPlaceholders.register(BLOCKS, BLOCK_ITEMS);
    }

    private ModBlocks() {}

    /** Call from the mod constructor to attach both registers to the mod-event bus. */
    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        BLOCK_ITEMS.register(modBus);
    }

    /**
     * Add DT's blocks to the FUNCTIONAL_BLOCKS creative tab so OP playtesters can
     * grab them next to their vanilla counterparts.
     */
    @SubscribeEvent
    public static void onBuildCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(NARRATIVE_LECTERN_ITEM.get());
            event.accept(SKYBOX_BLOCK_ITEM.get());
            event.accept(SKYBOX_SURFACE_ITEM.get());
            event.accept(SKYBOX_END_ITEM.get());
            event.accept(SKYBOX_NETHER_ITEM.get());
            event.accept(SKYBOX_UPSIDE_DOWN_ITEM.get());
            event.accept(SKYBOX_NIGHT_ITEM.get());
            event.accept(SKYBOX_SUNRISE_ITEM.get());
            event.accept(VARIANT_PLACEHOLDER_ITEM.get());
            event.accept(FORCED_AIR_ITEM.get());
            event.accept(ENGINE_BLOCK_ITEM.get());
            // A perk block: hidden like the other perk items (ModCreativeTabs#perkItemsVisible).
            if (ModCreativeTabs.perkItemsVisible()) event.accept(DUNGEON_CHEST_ITEM.get());
        }
    }
}
