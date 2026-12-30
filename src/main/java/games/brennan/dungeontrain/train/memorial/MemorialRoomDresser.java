package games.brennan.dungeontrain.train.memorial;

import games.brennan.dungeontrain.narrative.FlowerTributeBook;
import games.brennan.dungeontrain.narrative.FlowerTributePool;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Honour;
import games.brennan.dungeontrain.train.CarriageStampGuard;
import games.brennan.dungeontrain.train.ContentsFlip;
import games.brennan.dungeontrain.train.chatplant.PlantNames;
import games.brennan.dungeontrain.train.memorial.MemorialLayout.Cell;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringUtil;
import net.minecraft.world.Clearable;
import net.minecraft.world.Container;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import com.mojang.authlib.properties.PropertyMap;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Turns a just stamped {@code memorial} template into one player's: grass underfoot, their name and face on the
 * headstone, their book on the lectern, and every flower planted for them. The lectern, sign and head are found by what
 * they are, so the template can be rearranged in the editor. The grave and the path are floor, which a template does not
 * reach, so it holds them (and their block variants) one block up and they are sunk from there. {@link #undress} puts back what stood there before.
 */
final class MemorialRoomDresser {

    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_SUPPRESS_DROPS;
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    /** A sign line holds about this many wide letters; a longer name takes two lines. */
    static final int SIGN_CHARS = 14;
    /** The floor, then the interior above it. */
    private static final Vec3i BOX = new Vec3i(MemorialLayout.LENGTH, MemorialLayout.HEIGHT + 1, MemorialLayout.WIDTH);

    /** Flowers stand side by side, so neighbours' names float at different heights. */
    private static final double TAG_STEP = 0.3;

    /** Puts {@code name} over the {@code plant} at {@code pos}, {@code lift} higher than usual. */
    @FunctionalInterface
    interface NameTags {
        void over(BlockPos pos, Block plant, String name, double lift);
    }

    private MemorialRoomDresser() {}

    /** What stands in the room now, its floor included, for {@link #undress}. {@code floor}: its low corner. */
    static StructureTemplate remember(ServerLevel level, BlockPos floor) {
        StructureTemplate before = new StructureTemplate();
        before.fillFromWorld(level, floor, BOX, false, null);
        return before;
    }

    static void undress(ServerLevel level, BlockPos floor, StructureTemplate before) {
        CarriageStampGuard.run(() -> {
            for (BlockPos pos : BlockPos.betweenClosed(floor, floor.offset(BOX.getX() - 1, BOX.getY() - 1, BOX.getZ() - 1))) {
                // Emptied first: a replaced barrel spills what it holds, and a replaced lectern drops its book.
                Clearable.tryClear(level.getBlockEntity(pos));
                BlockState state = level.getBlockState(pos);
                if (state.hasProperty(LecternBlock.HAS_BOOK)) level.setBlock(pos, state.setValue(LecternBlock.HAS_BOOK, false), QUIET);
            }
            // Top down, so nothing is left hanging for its neighbours to break.
            for (int y = BOX.getY() - 1; y >= 1; y--) {
                for (int x = 0; x < BOX.getX(); x++) {
                    for (int z = 0; z < BOX.getZ(); z++) level.setBlock(floor.offset(x, y, z), Blocks.AIR.defaultBlockState(), QUIET);
                }
            }
            before.placeInWorld(level, floor, floor, new StructurePlaceSettings(), level.random, CarriageStampGuard.STAMP_FLAGS);
        });
    }

    /** A flower to plant, and whose name goes over it (empty for none). */
    private record Sent(Block block, String name) {}

    static void dress(ServerLevel level, BlockPos floor, ContentsFlip.Flip flip, FlowerTributePool.Book book, String locale,
                      MemorialHeadstone headstone, NameTags tags) {
        CarriageStampGuard.run(() -> {
            interior(floor).filter(pos -> level.getBlockState(pos).getBlock() instanceof WallSignBlock).findFirst()
                .ifPresent(sign -> headstone.build(level, sign, QUIET));
            BlockState grave = lift(level, at(floor, flip, MemorialLayout.GRAVE_SAMPLE, 1), Blocks.COARSE_DIRT.defaultBlockState());
            Map<Cell, BlockState> walk = MemorialLayout.WALK.stream().collect(Collectors.toMap(Function.identity(),
                cell -> lift(level, at(floor, flip, cell, 1), GRASS)));
            // The template may have grown a decoration on a cell: leave it, the flower takes the next one or the barrel.
            MemorialPlanting<Sent> planting = MemorialPlanting.of(sent(book.flowers()),
                cell -> level.getBlockState(at(floor, flip, cell, 1)).isAir(),
                cell -> !level.getBlockState(at(floor, flip, cell, 2)).isAir(),
                sent -> sent.block().defaultBlockState().hasProperty(DoublePlantBlock.HALF));
            layFloor(level, floor, flip, grave, planting.walkClear() ? walk : Map.of());
            furnish(level, floor, book, locale);
            plant(level, floor, flip, planting, tags);
        });
    }

    /** Every block of the room above its floor. */
    private static Stream<BlockPos> interior(BlockPos floor) {
        return BlockPos.betweenClosedStream(floor.above(), floor.offset(BOX.getX() - 1, BOX.getY() - 1, BOX.getZ() - 1)).map(BlockPos::immutable);
    }

    private static BlockPos at(BlockPos floor, ContentsFlip.Flip flip, Cell cell, int up) {
        int x = flip.x() ? MemorialLayout.LENGTH - 1 - cell.x() : cell.x();
        return floor.offset(x, up, cell.z());
    }

    private static void layFloor(ServerLevel level, BlockPos floor, ContentsFlip.Flip flip, BlockState grave, Map<Cell, BlockState> path) {
        for (int x = 0; x < MemorialLayout.LENGTH; x++) {
            for (int z = 0; z < MemorialLayout.WIDTH; z++) {
                Cell cell = new Cell(x, z);
                level.setBlock(at(floor, flip, cell, 0), MemorialLayout.GRAVE.contains(cell) ? grave : path.getOrDefault(cell, GRASS), QUIET);
            }
        }
    }

    /** Take away the floor block the template holds at {@code pos}, above where it belongs; {@code none} when it holds none. */
    private static BlockState lift(ServerLevel level, BlockPos pos, BlockState none) {
        BlockState held = level.getBlockState(pos);
        if (held.isAir()) return none;
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), QUIET);
        return held;
    }

    private static void furnish(ServerLevel level, BlockPos floor, FlowerTributePool.Book book, String locale) {
        for (BlockPos pos : interior(floor).toList()) {
            BlockState state = level.getBlockState(pos);
            if (level.getBlockEntity(pos) instanceof LecternBlockEntity lectern) {
                lectern.setBook(FlowerTributeBook.build(book, locale, level.registryAccess()));
                level.setBlock(pos, state.setValue(LecternBlock.HAS_BOOK, true), QUIET);
                lectern.setChanged();
            } else if (level.getBlockEntity(pos) instanceof SignBlockEntity sign) {
                sign.setText(named(book.name()), true);
                sign.setWaxed(true);
                level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
            } else if (level.getBlockEntity(pos) instanceof SkullBlockEntity head && StringUtil.isValidPlayerName(book.name())) {
                // Only the name is known; the head looks the face up itself and stays plain without an answer.
                head.setOwner(new ResolvableProfile(Optional.of(book.name()), Optional.empty(), new PropertyMap()));
                head.setChanged();
                level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
            }
        }
    }

    private static SignText named(String name) {
        SignText text = new SignText().setColor(DyeColor.WHITE).setHasGlowingText(true);
        List<String> lines = signLines(name);
        for (int i = 0; i < lines.size(); i++) text = text.setMessage(1 + i, Component.literal(lines.get(i)));
        return text;
    }

    /** {@code name} on one line, or on two: after an underscore near its middle, else at the middle. */
    static List<String> signLines(String name) {
        if (name.length() <= SIGN_CHARS) return List.of(name);
        int middle = name.length() / 2;
        int gap = name.lastIndexOf('_', middle);
        int cut = gap >= name.length() - SIGN_CHARS && gap > 0 ? gap + 1 : middle;
        return List.of(name.substring(0, cut), name.substring(cut));
    }

    private static void plant(ServerLevel level, BlockPos floor, ContentsFlip.Flip flip, MemorialPlanting<Sent> planting, NameTags tags) {
        planting.standing().forEach((cell, sent) -> {
            BlockPos pos = at(floor, flip, cell, 1);
            tags.over(pos, plantOne(level, pos, sent.block()), sent.name(), TAG_STEP * ((cell.x() + 2 * cell.z()) % 3));
        });
        if (planting.rest().isEmpty()) return;
        BlockPos box = at(floor, flip, MemorialLayout.BARREL, 1);
        Clearable.tryClear(level.getBlockEntity(box));
        level.setBlock(box, Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP), QUIET);
        if (level.getBlockEntity(box) instanceof Container barrel) {
            MemorialFlowers.store(barrel, planting.rest().stream().map(Sent::block).toList());
            barrel.setChanged();
        }
    }

    private static List<Sent> sent(List<Honour> flowers) {
        List<Block> blocks = MemorialFlowers.blocks(flowers);
        return IntStream.range(0, blocks.size()).mapToObj(i -> new Sent(blocks.get(i),
            flowers.get(i).newcomer() ? "" : PlantNames.shown(flowers.get(i).name()))).toList();
    }

    /** What stands there now. */
    private static Block plantOne(ServerLevel level, BlockPos pos, Block flower) {
        BlockState state = MemorialFlowers.standing(flower);
        if (!state.canSurvive(level, pos)) state = MemorialFlowers.potted(flower);
        if (state.hasProperty(DoublePlantBlock.HALF)) {
            level.setBlock(pos.above(), state.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER), QUIET | Block.UPDATE_KNOWN_SHAPE);
            level.setBlock(pos, state.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER), QUIET | Block.UPDATE_KNOWN_SHAPE);
            return state.getBlock();
        }
        level.setBlock(pos, state, QUIET);
        return state.getBlock();
    }
}
