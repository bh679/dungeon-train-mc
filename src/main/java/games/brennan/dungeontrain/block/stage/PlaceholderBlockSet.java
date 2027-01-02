package games.brennan.dungeontrain.block.stage;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.block.stage.StageStoneFamily.Shape;
import games.brennan.dungeontrain.block.stage.StageStoneFamily.StoneKind;
import games.brennan.dungeontrain.block.stage.StageWoodFamily.FurnitureKind;
import games.brennan.dungeontrain.block.stage.StageWoodFamily.WoodKind;
import games.brennan.dungeontrain.editor.StageBlockReplacer;
import games.brennan.dungeontrain.template.StagePalette;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.GlazedTerracottaBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.PressurePlateBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.WoodType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * One set of stage placeholder blocks: the 69-slot catalogue (solid / stairs / slab slots, button,
 * plate, the wood set, the stone set, the colour and glass slots) under one registry-name prefix,
 * resolved through one per-stage {@link StagePalette}. Two sets exist: the carriage-side Stage blocks
 * ({@code stage_*}, {@link StagePlaceholderBlocks}) and the Track Stage blocks ({@code trackstage_*},
 * {@link TrackStagePlaceholderBlocks}), each with its own palette per stage.
 *
 * <p>Slot names are {@code <prefix><base>}, where the base is the same for both sets
 * ({@code block_1}, {@code stone_mossy_stairs}, {@code glass_pane_primary} …), so a set's base class
 * and palette read never depend on which set it is.</p>
 */
public final class PlaceholderBlockSet {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * One placeholder: registry name, how it maps a palette to a target block id, and whether the
     * slot only <em>repeats</em> an earlier one under that palette (a looped read past the end of
     * the solid / stairs / slab list — the inventory dims those).
     */
    public record Placeholder(String name, Function<StagePalette, String> target,
                              Predicate<StagePalette> repeat) {
        public Placeholder(String name, Function<StagePalette, String> target) {
            this(name, target, pal -> false);
        }
    }

    /** Colour-slot roles, in palette slot order (0 primary, 1 secondary, 2 background). */
    public static final List<String> COLOUR_ROLES = List.of("primary", "secondary", "background");

    /** Glass-slot roles: the accent colour, then the second accent. */
    public static final List<String> GLASS_ROLES = List.of("primary", "secondary");

    private final String prefix;
    private final Function<String, StagePalette> paletteByStage;
    private final List<Placeholder> placeholders;

    /** Registered blocks in {@link #placeholders} order (creative-tab order). */
    private final List<DeferredBlock<Block>> blocks = new ArrayList<>();
    private final List<DeferredItem<BlockItem>> items = new ArrayList<>();
    /**
     * The wall blocks of the sign placeholders, by the floor / ceiling placeholder whose item places them.
     * They have no item and no palette slot: they resolve through their placeholder's.
     */
    private final Map<String, DeferredBlock<Block>> wallSigns = new java.util.LinkedHashMap<>();

    /** {@code Block → Placeholder}, built lazily once registration has run. */
    private volatile Map<Block, Placeholder> byBlock;

    /**
     * @param prefix         registry-name prefix, e.g. {@code "stage_"}
     * @param paletteByStage the set's palette for a stage id (never null; unknown ⇒ default)
     */
    public PlaceholderBlockSet(String prefix, Function<String, StagePalette> paletteByStage) {
        this(prefix, paletteByStage, false);
    }

    /**
     * @param carriageOnly also carry the slots only the carriage set has: {@code <prefix>pedestal} (a BetterEnd
     *                     pedestal that holds one loot item), the furniture ({@code chair}, {@code taburet},
     *                     {@code bar_stool}), the {@code shelf} and the two signs ({@link StageSigns})
     */
    public PlaceholderBlockSet(String prefix, Function<String, StagePalette> paletteByStage, boolean carriageOnly) {
        this.prefix = prefix;
        this.paletteByStage = paletteByStage;
        this.placeholders = buildPlaceholders(prefix, carriageOnly);
    }

    public String prefix() {
        return prefix;
    }

    // ---------------------------------------------------------------- registration

    /** Register every placeholder block + block item on the mod's deferred registers. */
    public void register(DeferredRegister.Blocks blockRegister, DeferredRegister.Items itemRegister) {
        for (Placeholder p : placeholders) {
            DeferredBlock<Block> block = blockRegister.register(p.name(), factoryFor(baseOf(p.name())));
            blocks.add(block);
            if (StageSigns.isSignSlot(p.name())) {
                DeferredBlock<Block> wall =
                    blockRegister.register(StageSigns.wallName(p.name()), StageSigns.wallFactory(p.name()));
                wallSigns.put(p.name(), wall);
                items.add(itemRegister.register(p.name(), () -> StageSigns.item(p.name(), block.get(), wall.get())));
                continue;
            }
            items.add(itemRegister.register(p.name(), () -> new BlockItem(block.get(), new Item.Properties())));
        }
    }

    /** Registered block items in slot order — the creative tab feed. */
    public List<DeferredItem<BlockItem>> items() {
        return Collections.unmodifiableList(items);
    }

    /** Registered blocks in slot order. */
    public List<DeferredBlock<Block>> blocks() {
        return Collections.unmodifiableList(blocks);
    }

    /** The floor / ceiling and wall blocks of sign placeholder {@code name}: what its block entity type covers. */
    public Block[] signBlocks(String name) {
        for (DeferredBlock<Block> block : blocks) {
            if (block.getId().getPath().equals(name)) return new Block[] {block.get(), wallSigns.get(name).get()};
        }
        throw new IllegalStateException(name + " is not registered");
    }

    /** Default state of the placeholder registered as {@code name} (no namespace), or null. */
    public BlockState defaultState(String name) {
        for (DeferredBlock<Block> block : blocks) {
            if (block.getId().getPath().equals(name)) return block.get().defaultBlockState();
        }
        return null;
    }

    /** The catalogue in slot order. */
    public List<Placeholder> placeholders() {
        return placeholders;
    }

    /** What {@code p} becomes under {@code palette}: the user override when one is set, else the derived slot. */
    public static String effectiveTarget(Placeholder p, StagePalette palette) {
        StagePalette pal = palette == null ? StagePalette.DEFAULT : palette;
        String ov = pal.override(p.name());
        return ov != null ? ov : p.target().apply(pal);
    }

    /** True when {@code p} only repeats an earlier slot under {@code palette}. */
    public static boolean isRepeat(Placeholder p, StagePalette palette) {
        return p.repeat().test(palette == null ? StagePalette.DEFAULT : palette);
    }

    /** All placeholder registry names (no namespace), slot order. */
    public List<String> names() {
        List<String> out = new ArrayList<>(placeholders.size());
        for (Placeholder p : placeholders) out.add(p.name());
        return out;
    }

    // ---------------------------------------------------------------- queries

    public boolean isPlaceholder(Block block) {
        return block != null && index().containsKey(block);
    }

    public boolean isPlaceholder(BlockState state) {
        return state != null && isPlaceholder(state.getBlock());
    }

    /**
     * The real block state {@code state} becomes in stage {@code stageId} under this set's palette,
     * with every shared block-state property copied over. Non-members come back unchanged; a null /
     * unknown / unbaked stage resolves through {@link StagePalette#DEFAULT}.
     */
    public BlockState resolve(BlockState state, String stageId) {
        if (state == null) return null;
        Placeholder p = index().get(state.getBlock());
        if (p == null) return state;
        return resolve(state, p, paletteFor(stageId));
    }

    /** {@link #resolve(BlockState, String)} against an explicit palette. */
    public BlockState resolve(BlockState state, StagePalette palette) {
        if (state == null) return null;
        Placeholder p = index().get(state.getBlock());
        if (p == null) return state;
        return resolve(state, p, palette == null ? StagePalette.DEFAULT : palette);
    }

    private BlockState resolve(BlockState state, Placeholder p, StagePalette palette) {
        String id = effectiveTarget(p, palette);
        Block target = lookup(id);
        if (target == null) {
            // Hand-edited palette pointing at an unknown block — degrade to the built-in default
            // rather than stamping a placeholder into the world.
            LOGGER.warn("[DungeonTrain] Stage palette maps {} to unknown block '{}'; using default.",
                p.name(), id);
            target = lookup(p.target().apply(StagePalette.DEFAULT));
            if (target == null) return state;
        }
        return StageBlockReplacer.transfer(state, StageSigns.mountedLike(state, target));
    }

    /** This set's palette for {@code stageId}, or {@link StagePalette#DEFAULT}. */
    public StagePalette paletteFor(String stageId) {
        if (stageId == null || stageId.isBlank()) return StagePalette.DEFAULT;
        StagePalette pal = paletteByStage.apply(stageId);
        return pal == null ? StagePalette.DEFAULT : pal;
    }

    static Block lookup(String id) {
        if (id == null || id.isBlank()) return null;
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null || !BuiltInRegistries.BLOCK.containsKey(rl)) return null;
        return BuiltInRegistries.BLOCK.get(rl);
    }

    private Map<Block, Placeholder> index() {
        Map<Block, Placeholder> map = byBlock;
        if (map == null) {
            synchronized (this) {
                map = byBlock;
                if (map == null) {
                    map = new IdentityHashMap<>();
                    for (int i = 0; i < blocks.size(); i++) {
                        Placeholder p = placeholders.get(i);
                        map.put(blocks.get(i).get(), p);
                        DeferredBlock<Block> wall = wallSigns.get(p.name());
                        if (wall != null) map.put(wall.get(), p);
                    }
                    byBlock = map;
                }
            }
        }
        return map;
    }

    // ---------------------------------------------------------------- catalogue

    private String baseOf(String name) {
        return name.substring(prefix.length());
    }

    /** {@code <prefix>stone_<kind>}; the plain kind is {@code <prefix>stone} itself. */
    public String stoneName(StoneKind kind) {
        return stoneName(prefix, kind);
    }

    static String stoneName(String prefix, StoneKind kind) {
        return kind == StoneKind.STONE ? prefix + "stone" : prefix + "stone_" + kind.id();
    }

    private static List<Placeholder> buildPlaceholders(String px, boolean carriageOnly) {
        List<Placeholder> out = new ArrayList<>();
        for (int i = 0; i < StagePalette.SOLID_SLOTS; i++) {
            final int slot = i;
            out.add(new Placeholder(px + "block_" + (i + 1), pal -> pal.solid(slot), pal -> slot >= pal.solid().size()));
        }
        for (int i = 0; i < StagePalette.STAIRS_SLOTS; i++) {
            final int slot = i;
            out.add(new Placeholder(px + "stairs_" + (i + 1), pal -> pal.stairs(slot), pal -> slot >= pal.stairs().size()));
        }
        for (int i = 0; i < StagePalette.SLAB_SLOTS; i++) {
            final int slot = i;
            out.add(new Placeholder(px + "slab_" + (i + 1), pal -> pal.slab(slot), pal -> slot >= pal.slabs().size()));
        }
        out.add(new Placeholder(px + "button", StagePalette::button));
        out.add(new Placeholder(px + "pressure_plate", StagePalette::pressurePlate));
        out.add(wood(px + "log", WoodKind.LOG));
        out.add(wood(px + "stripped_log", WoodKind.STRIPPED_LOG));
        out.add(wood(px + "wood", WoodKind.WOOD));
        out.add(wood(px + "stripped_wood", WoodKind.STRIPPED_WOOD));
        out.add(wood(px + "planks", WoodKind.PLANKS));
        out.add(wood(px + "wood_stairs", WoodKind.STAIRS));
        out.add(wood(px + "wood_slab", WoodKind.SLAB));
        out.add(wood(px + "fence", WoodKind.FENCE));
        out.add(wood(px + "fence_gate", WoodKind.FENCE_GATE));
        out.add(wood(px + "wood_button", WoodKind.BUTTON));
        out.add(wood(px + "wood_pressure_plate", WoodKind.PRESSURE_PLATE));
        out.add(wood(px + "door", WoodKind.DOOR));
        out.add(wood(px + "trapdoor", WoodKind.TRAPDOOR));
        out.add(wood(px + "leaves", WoodKind.LEAVES));
        for (StoneKind kind : StoneKind.values()) {
            String base = stoneName(px, kind);
            out.add(new Placeholder(base, pal -> pal.stoneFamily().block(kind)));
            out.add(new Placeholder(base + "_stairs", pal -> stoneShape(pal, kind, Shape.STAIRS)));
            out.add(new Placeholder(base + "_slab", pal -> stoneShape(pal, kind, Shape.SLAB)));
            out.add(new Placeholder(base + "_wall", pal -> stoneShape(pal, kind, Shape.WALL)));
        }
        for (int i = 0; i < COLOUR_ROLES.size(); i++) {
            final int slot = i;
            out.add(new Placeholder(px + "terracotta_" + COLOUR_ROLES.get(i), pal -> pal.terracotta(slot)));
        }
        for (int i = 0; i < COLOUR_ROLES.size(); i++) {
            final int slot = i;
            out.add(new Placeholder(px + "concrete_" + COLOUR_ROLES.get(i), pal -> pal.concrete(slot)));
        }
        out.add(new Placeholder(px + "glazed_terracotta", StagePalette::glazedTerracotta));
        for (int i = 0; i < GLASS_ROLES.size(); i++) {
            final int slot = i;
            out.add(new Placeholder(px + "glass_" + GLASS_ROLES.get(i), pal -> pal.glass(slot)));
        }
        for (int i = 0; i < GLASS_ROLES.size(); i++) {
            final int slot = i;
            out.add(new Placeholder(px + "glass_pane_" + GLASS_ROLES.get(i), pal -> pal.glassPane(slot)));
        }
        if (carriageOnly) {
            out.add(new Placeholder(px + "pedestal", StagePalette::pedestal));
            for (FurnitureKind kind : FurnitureKind.values()) {
                out.add(new Placeholder(px + kind.suffix(), pal -> pal.woodFamily().furniture(kind)));
            }
            out.add(new Placeholder(px + "shelf", pal -> pal.woodFamily().shelf()));
            out.add(new Placeholder(px + "sign", pal -> pal.woodFamily().sign()));
            out.add(new Placeholder(px + "hanging_sign", pal -> pal.woodFamily().hangingSign()));
        }
        return List.copyOf(out);
    }

    private static String stoneShape(StagePalette pal, StoneKind kind, Shape shape) {
        return pal.stoneFamily().shape(kind, shape, id -> lookup(id) != null);
    }

    private static Placeholder wood(String name, WoodKind kind) {
        return new Placeholder(name, pal -> pal.woodFamily().block(kind));
    }

    /**
     * The vanilla base class for a placeholder, by its prefix-free base name — the same one the
     * resolved block uses, so the placeholder carries the same block-state properties and the same
     * placement/orientation UX.
     */
    static Supplier<Block> factoryFor(String base) {
        if (base.startsWith("block_")) return () -> new Block(stone());
        if (base.startsWith("stone")) {
            if (base.endsWith("_stairs")) return () -> new StairBlock(Blocks.STONE.defaultBlockState(), stone());
            if (base.endsWith("_slab")) return () -> new SlabBlock(stone());
            if (base.endsWith("_wall")) return () -> new WallBlock(copyOf(Blocks.COBBLESTONE_WALL));
            return () -> new Block(stone());
        }
        if (base.startsWith("terracotta_")) return () -> new Block(copyOf(Blocks.TERRACOTTA));
        if (base.startsWith("concrete_")) return () -> new Block(copyOf(Blocks.WHITE_CONCRETE));
        if (base.startsWith("glass_pane_")) {
            return () -> new StainedGlassPaneBlock(DyeColor.WHITE, copyOf(Blocks.WHITE_STAINED_GLASS_PANE));
        }
        if (base.startsWith("glass_")) {
            return () -> new StainedGlassBlock(DyeColor.WHITE, copyOf(Blocks.WHITE_STAINED_GLASS));
        }
        if (base.equals("glazed_terracotta")) {
            return () -> new GlazedTerracottaBlock(copyOf(Blocks.WHITE_GLAZED_TERRACOTTA));
        }
        if (base.startsWith("stairs_")) return () -> new StairBlock(Blocks.STONE.defaultBlockState(), stone());
        if (base.startsWith("slab_")) return () -> new SlabBlock(stone());
        return switch (base) {
            case "pedestal" -> () -> new StagePedestalBlock(copyOf(Blocks.QUARTZ_BLOCK).noOcclusion());
            case "chair" -> () -> new StageChairBlock(copyOf(Blocks.OAK_PLANKS).noOcclusion());
            case "taburet", "bar_stool" -> () -> new StageSeatBlock(copyOf(Blocks.OAK_PLANKS).noOcclusion());
            case "sign" -> StageSigns.floorFactory();
            case "hanging_sign" -> StageSigns.ceilingFactory();
            case "shelf" -> () -> new StageShelfBlock(copyOf(Blocks.OAK_PLANKS).noOcclusion());
            case "button" -> () -> new ButtonBlock(BlockSetType.STONE, 20, copyOf(Blocks.STONE_BUTTON));
            case "pressure_plate" ->
                () -> new PressurePlateBlock(BlockSetType.STONE, copyOf(Blocks.STONE_PRESSURE_PLATE));
            case "log", "stripped_log", "wood", "stripped_wood" ->
                () -> new RotatedPillarBlock(copyOf(Blocks.OAK_LOG));
            case "planks" -> () -> new Block(copyOf(Blocks.OAK_PLANKS));
            case "wood_stairs" ->
                () -> new StairBlock(Blocks.OAK_PLANKS.defaultBlockState(), copyOf(Blocks.OAK_STAIRS));
            case "wood_slab" -> () -> new SlabBlock(copyOf(Blocks.OAK_SLAB));
            case "fence" -> () -> new FenceBlock(copyOf(Blocks.OAK_FENCE));
            case "fence_gate" -> () -> new FenceGateBlock(WoodType.OAK, copyOf(Blocks.OAK_FENCE_GATE));
            case "wood_button" -> () -> new ButtonBlock(BlockSetType.OAK, 30, copyOf(Blocks.OAK_BUTTON));
            case "wood_pressure_plate" ->
                () -> new PressurePlateBlock(BlockSetType.OAK, copyOf(Blocks.OAK_PRESSURE_PLATE));
            case "door" -> () -> new DoorBlock(BlockSetType.OAK, copyOf(Blocks.OAK_DOOR));
            case "trapdoor" -> () -> new TrapDoorBlock(BlockSetType.OAK, copyOf(Blocks.OAK_TRAPDOOR));
            // Placed by hand ⇒ persistent=true, which carries onto the stamped leaves so they never decay.
            case "leaves" -> () -> new LeavesBlock(copyOf(Blocks.OAK_LEAVES));
            default -> throw new IllegalStateException("No factory for stage placeholder " + base);
        };
    }

    private static BlockBehaviour.Properties stone() {
        return BlockBehaviour.Properties.ofFullCopy(Blocks.STONE).noLootTable();
    }

    /** Full copy of a vanilla base's properties, minus its loot table (placeholders never drop). */
    private static BlockBehaviour.Properties copyOf(Block base) {
        return BlockBehaviour.Properties.ofFullCopy(base).noLootTable();
    }
}
