package games.brennan.dungeontrain.world;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A world played with custom content is Free Play for good, whatever is answered later. */
final class DungeonTrainWorldDataCustomContentPlayedTest {

    private static CompoundTag save(DungeonTrainWorldData data) {
        return data.save(new CompoundTag(), null);
    }

    @Test
    void theMarkSurvivesAReloadAndALaterNo() {
        DungeonTrainWorldData data = DungeonTrainWorldData.createDefault();
        data.setCustomContentChoice(CustomContentChoice.ALLOW);
        data.markCustomContentPlayed();

        DungeonTrainWorldData back = DungeonTrainWorldData.load(save(data));
        back.setCustomContentChoice(CustomContentChoice.DISABLE);
        DungeonTrainWorldData again = DungeonTrainWorldData.load(save(back));
        assertTrue(again.isCustomContentPlayed());
        assertTrue(DungeonTrainWorldData.isFreePlayFlagged(save(again)));
    }

    @Test
    void anOlderWorldThatSaidYesIsNotMarkedByLoadingAlone() {
        DungeonTrainWorldData data = DungeonTrainWorldData.createDefault();
        data.setCustomContentChoice(CustomContentChoice.ALLOW);
        CompoundTag legacy = save(data);
        legacy.remove("customContentPlayed");
        assertFalse(DungeonTrainWorldData.load(legacy).isCustomContentPlayed());
        assertFalse(DungeonTrainWorldData.isFreePlayFlagged(legacy));
    }
}
