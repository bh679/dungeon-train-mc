package games.brennan.dungeontrain.train;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeontrain.train.ContentsEntitySnapshot.RestKind;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ContentsRestFilterTest {

    @Test
    @DisplayName("mobs, vehicles and armour stands rest with a released group")
    void restsWithGroup_kinds() {
        assertTrue(ContentsEntitySnapshot.restsWithGroup(RestKind.MOB, "minecraft:cow", List.of(), false));
        assertTrue(ContentsEntitySnapshot.restsWithGroup(RestKind.VEHICLE, "minecraft:chest_minecart", null, false));
        assertTrue(ContentsEntitySnapshot.restsWithGroup(RestKind.VEHICLE, "minecraft:boat", List.of(), false));
        assertTrue(ContentsEntitySnapshot.restsWithGroup(RestKind.ARMOR_STAND, "minecraft:armor_stand", List.of(), false));
    }

    @Test
    @DisplayName("items, a ridden boat, a PlayerMob and a Death Note echo stay live")
    void restsWithGroup_exempt() {
        assertFalse(ContentsEntitySnapshot.restsWithGroup(RestKind.OTHER, "minecraft:item", List.of(), false));
        assertFalse(ContentsEntitySnapshot.restsWithGroup(RestKind.OTHER, "minecraft:item_frame", List.of(), false));
        assertFalse(ContentsEntitySnapshot.restsWithGroup(RestKind.VEHICLE, "minecraft:boat", List.of(), true));
        assertFalse(ContentsEntitySnapshot.restsWithGroup(RestKind.MOB, ContentsDespawnController.PLAYER_MOB_ID, List.of(), false));
        assertFalse(ContentsEntitySnapshot.restsWithGroup(RestKind.MOB, "minecraft:zombie",
            List.of(ContentsDespawnController.DEATH_NOTE_KEY_PREFIX + "echo"), false));
    }
}
