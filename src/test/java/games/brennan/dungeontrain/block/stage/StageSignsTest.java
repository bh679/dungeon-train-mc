package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.editor.SignVariants;
import games.brennan.dungeontrain.editor.StageBlockReplacer;
import games.brennan.dungeontrain.template.StagePalette;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Stage Signs: each wood's real signs, the wall block that follows its slot, and text that survives the swap. */
final class StageSignsTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static boolean shipped(String id) {
        String[] parts = id.split(":", 2);
        return StageSignsTest.class.getClassLoader()
            .getResource("assets/" + parts[0] + "/blockstates/" + parts[1] + ".json") != null;
    }

    @Test
    @DisplayName("every wood family has all four signs")
    void everyFamilyHasItsSigns() {
        List<String> missing = new ArrayList<>();
        for (StageWoodFamily family : StageWoodFamily.values()) {
            for (String id : List.of(family.sign(), family.hangingSign(),
                family.sign().replace("_sign", "_wall_sign"),
                family.hangingSign().replace("_hanging_sign", "_wall_hanging_sign"))) {
                if (!shipped(id)) missing.add(family.id() + " -> " + id);
            }
        }
        assertTrue(missing.isEmpty(), "no such block: " + missing);
        assertEquals("minecraft:bamboo_sign", StageWoodFamily.BAMBOO_MOSAIC.sign());
        assertEquals("betterend:lucernia_hanging_sign", StageWoodFamily.BE_LUCERNIA.hangingSign());
    }

    @Test
    @DisplayName("a sign keeps the way it hangs: the target becomes its own wood's matching block")
    void mountFollowsTheState() {
        assertSame(Blocks.CHERRY_WALL_SIGN, StageSigns.mountedLike(Blocks.OAK_WALL_SIGN.defaultBlockState(), Blocks.CHERRY_SIGN));
        assertSame(Blocks.CHERRY_SIGN, StageSigns.mountedLike(Blocks.OAK_SIGN.defaultBlockState(), Blocks.CHERRY_SIGN));
        assertSame(Blocks.WARPED_WALL_HANGING_SIGN,
            StageSigns.mountedLike(Blocks.OAK_WALL_HANGING_SIGN.defaultBlockState(), Blocks.WARPED_HANGING_SIGN));
        assertSame(Blocks.STONE, StageSigns.mountedLike(Blocks.OAK_WALL_SIGN.defaultBlockState(), Blocks.STONE));
        assertSame(Blocks.STONE_STAIRS, StageSigns.mountedLike(Blocks.OAK_STAIRS.defaultBlockState(), Blocks.STONE_STAIRS));
    }

    @Test
    @DisplayName("rotation, wall facing, chains and waterlogging carry over")
    void stateCarriesOver() {
        BlockState post = Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, 5)
            .setValue(BlockStateProperties.WATERLOGGED, true);
        BlockState out = swap(post, Blocks.CHERRY_SIGN);
        assertEquals(5, out.getValue(StandingSignBlock.ROTATION));
        assertTrue(out.getValue(BlockStateProperties.WATERLOGGED));
        BlockState wall = Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.WEST);
        assertEquals(Direction.WEST, swap(wall, Blocks.CHERRY_SIGN).getValue(WallSignBlock.FACING));
        BlockState chained = Blocks.OAK_HANGING_SIGN.defaultBlockState().setValue(BlockStateProperties.ATTACHED, true);
        assertTrue(swap(chained, Blocks.CHERRY_HANGING_SIGN).getValue(BlockStateProperties.ATTACHED));
    }

    @Test
    @DisplayName("text, colour, glow and wax on both sides load into the real sign, whatever type id the tag names")
    void textCarriesOver() {
        HolderLookup.Provider registries = RegistryAccess.EMPTY;
        SignVariants.Text text = new SignVariants.Text(
            new SignVariants.Side(List.of("Mind", "the gap", "", ""), DyeColor.RED, true),
            new SignVariants.Side(List.of("", "Dining", "", ""), DyeColor.WHITE, false), true);
        CompoundTag tag = SignVariants.withText(null, text);
        tag.putString("id", "dungeontrain:stage_sign");
        SignBlockEntity real = new SignBlockEntity(BlockPos.ZERO, Blocks.CHERRY_SIGN.defaultBlockState());
        real.loadWithComponents(tag, registries);
        assertEquals(text, SignVariants.text(real.saveWithoutMetadata(registries)));
    }

    @Test
    @DisplayName("the slots read the stage's wood, and an override wins")
    void slotsReadTheWood() {
        StagePalette pal = StagePalette.DEFAULT.withWood(StageWoodFamily.WARPED);
        assertEquals("minecraft:warped_sign", target(StageSigns.SIGN, pal));
        assertEquals("minecraft:warped_hanging_sign", target(StageSigns.HANGING_SIGN, pal));
        assertEquals("minecraft:cherry_sign",
            target(StageSigns.SIGN, pal.withOverride(StageSigns.SIGN, "minecraft:cherry_sign")));
    }

    @Test
    @DisplayName("only the carriage Stage set has signs")
    void carriageSetOnly() {
        assertTrue(StagePlaceholderBlocks.names().containsAll(StagePlaceholderBlocks.SIGNS));
        assertTrue(TrackStagePlaceholderBlocks.names().stream().noneMatch(n -> n.endsWith("sign")));
    }

    @Test
    @DisplayName("blockstates, icons, sign textures and the edit screen picture are all there")
    void assetsPresent() {
        Path assets = RepoPaths.resources().resolve("assets/dungeontrain");
        for (String path : List.of("blockstates/stage_sign.json", "blockstates/stage_wall_sign.json",
            "blockstates/stage_hanging_sign.json", "blockstates/stage_wall_hanging_sign.json",
            "models/item/stage_sign_sprite.json", "models/item/stage_hanging_sign_sprite.json",
            "textures/item/stage_sign.png", "textures/item/stage_hanging_sign.png",
            "textures/entity/signs/stage.png", "textures/entity/signs/hanging/stage.png",
            "textures/gui/hanging_signs/stage.png")) {
            assertTrue(Files.exists(assets.resolve(path)), path);
        }
    }

    private static BlockState swap(BlockState state, Block target) {
        return StageBlockReplacer.transfer(state, StageSigns.mountedLike(state, target));
    }

    private static String target(String name, StagePalette palette) {
        return StagePlaceholderBlocks.placeholders().stream().filter(p -> p.name().equals(name)).findFirst()
            .map(p -> StagePlaceholderBlocks.effectiveTarget(p, palette)).orElseThrow();
    }
}
