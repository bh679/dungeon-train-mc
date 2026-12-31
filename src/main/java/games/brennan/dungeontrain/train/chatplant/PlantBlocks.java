package games.brennan.dungeontrain.train.chatplant;

import games.brennan.dungeontrain.chat.ChatSpawn;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.PinkPetalsBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BambooLeaves;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.List;
import java.util.Map;

/** The blocks something sent by the chat stands as, in the ground or in a pot. */
final class PlantBlocks {

    /** Vanilla has no pot for these, so the closest plant stands in. */
    private static final Map<Block, Block> POT_STAND_IN = Map.of(Blocks.SUNFLOWER, Blocks.DANDELION,
        Blocks.PINK_PETALS, Blocks.PINK_TULIP, Blocks.SHORT_GRASS, Blocks.FERN);

    private PlantBlocks() {}

    static Block pick(ChatSpawn spawn, RandomSource random) {
        List<String> ids = spawn.ids();
        return BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(ids.get(random.nextInt(ids.size()))));
    }

    /** {@code block} as it stands, from the bottom up. */
    static List<BlockState> standing(Block block) {
        BlockState state = block.defaultBlockState();
        if (state.hasProperty(DoublePlantBlock.HALF)) {
            return List.of(state.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER), state.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER));
        }
        if (block == Blocks.BAMBOO) {
            BlockState grown = state.setValue(BambooStalkBlock.STAGE, BambooStalkBlock.STAGE_DONE_GROWING);
            return List.of(grown, grown.setValue(BambooStalkBlock.LEAVES, BambooLeaves.LARGE));
        }
        if (state.hasProperty(PinkPetalsBlock.AMOUNT)) return List.of(state.setValue(PinkPetalsBlock.AMOUNT, PinkPetalsBlock.MAX_FLOWERS));
        if (state.hasProperty(CandleBlock.LIT) && block instanceof CandleBlock) return List.of(state.setValue(CandleBlock.LIT, true));
        return List.of(state);
    }

    static BlockState potted(Block plant) {
        Block inPot = POT_STAND_IN.getOrDefault(plant, plant);
        return ((FlowerPotBlock) Blocks.FLOWER_POT).getFullPotsView()
            .getOrDefault(BuiltInRegistries.BLOCK.getKey(inPot), () -> Blocks.POTTED_POPPY).get().defaultBlockState();
    }

    /** A tree would burst the carriage and mushrooms would spread through it, so these are held as they are. */
    static boolean grows(Block block) {
        return block instanceof SaplingBlock || block instanceof MushroomBlock;
    }
}
