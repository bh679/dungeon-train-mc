package games.brennan.dungeontrain.train.chatplant;

import games.brennan.dungeontrain.chat.ChatSpawn;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PlantBlocksTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("every id is a vanilla block or entity, and every plant has a pot of its own or a stand-in")
    void idsExist() {
        for (ChatSpawn spawn : ChatSpawn.values()) {
            for (String id : spawn.ids()) {
                ResourceLocation key = ResourceLocation.withDefaultNamespace(id);
                if (spawn.kind() == ChatSpawn.Kind.MOB) {
                    assertTrue(BuiltInRegistries.ENTITY_TYPE.containsKey(key), id);
                    continue;
                }
                assertTrue(BuiltInRegistries.BLOCK.containsKey(key), id);
                Block block = BuiltInRegistries.BLOCK.get(key);
                if (spawn.kind() != ChatSpawn.Kind.PROP && block != Blocks.POPPY) {
                    assertNotEquals(Blocks.POTTED_POPPY, PlantBlocks.potted(block).getBlock(), id);
                }
            }
        }
    }

    @Test
    @DisplayName("the sunflower and bamboo are two tall, the candle is lit")
    void states() {
        assertEquals(2, PlantBlocks.standing(Blocks.SUNFLOWER).size());
        assertEquals(2, PlantBlocks.standing(Blocks.BAMBOO).size());
        assertTrue(PlantBlocks.standing(Blocks.CANDLE).getFirst().getValue(CandleBlock.LIT));
        assertEquals(1, PlantBlocks.standing(Blocks.POPPY).size());
    }
}
