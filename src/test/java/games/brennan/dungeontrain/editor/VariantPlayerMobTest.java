package games.brennan.dungeontrain.editor;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VariantPlayerMobTest {

    private static CompoundTag savedStandIn() {
        CompoundTag saved = new CompoundTag();
        saved.putString("id", VariantPlayerMob.ID);
        saved.putIntArray("UUID", new int[] {1, 2, 3, 4});
        saved.put("Pos", new ListTag());
        saved.put("Motion", new ListTag());
        saved.put("Rotation", new ListTag());
        saved.putBoolean("NoAI", true);
        saved.putBoolean("Silent", true);
        saved.putBoolean("Invulnerable", true);
        saved.putBoolean("PersistenceRequired", true);
        saved.put("Feelings", new ListTag());
        ListTag tags = new ListTag();
        tags.add(StringTag.valueOf(FrozenMobs.TAG));
        tags.add(StringTag.valueOf(VariantPlayerMob.EDIT_TAG));
        saved.put("Tags", tags);
        saved.putString("CustomName", "\"Librarian\"");
        saved.putInt("SkinIndex", 4);
        saved.putInt("Reading", 9);
        saved.putBoolean("ClosesDoors", true);
        return saved;
    }

    @Test
    void onlyThePlayerMobIdIsAPlayerMobRow() {
        assertTrue(VariantPlayerMob.isPlayerMob("playermob:player_mob"));
        assertFalse(VariantPlayerMob.isPlayerMob("minecraft:zombie"));
        assertFalse(VariantPlayerMob.isPlayerMob((String) null));
    }

    @Test
    void cleaningDropsWhatBelongsToTheStandIn() {
        CompoundTag row = VariantPlayerMob.cleanForRow(savedStandIn());
        for (String key : new String[] {"id", "UUID", "Pos", "Motion", "Rotation", "NoAI", "Silent",
                "Invulnerable", "PersistenceRequired", "Feelings", "Tags"}) {
            assertFalse(row.contains(key), key + " must not reach the row");
        }
    }

    @Test
    void cleaningKeepsTheMobTheAuthorDesigned() {
        CompoundTag row = VariantPlayerMob.cleanForRow(savedStandIn());
        assertEquals("\"Librarian\"", row.getString("CustomName"));
        assertEquals(4, row.getInt("SkinIndex"));
        assertEquals(9, row.getInt("Reading"));
        assertTrue(row.getBoolean("ClosesDoors"));
    }

    @Test
    void cleaningKeepsTheAuthorsOwnTags() {
        CompoundTag saved = savedStandIn();
        saved.getList("Tags", Tag.TAG_STRING).add(StringTag.valueOf("guard"));
        CompoundTag row = VariantPlayerMob.cleanForRow(saved);
        ListTag tags = row.getList("Tags", Tag.TAG_STRING);
        assertEquals(1, tags.size());
        assertEquals("guard", tags.getString(0));
    }

    @Test
    void cleaningLeavesTheSavedDataUntouched() {
        CompoundTag saved = savedStandIn();
        CompoundTag before = saved.copy();
        VariantPlayerMob.cleanForRow(saved);
        assertEquals(before, saved);
    }

    @Test
    void aCleanedRowIsNeverMistakenForAStandIn() {
        CompoundTag saved = savedStandIn();
        assertTrue(VariantPlayerMob.isEditStandIn(saved));
        assertFalse(VariantPlayerMob.isEditStandIn(VariantPlayerMob.cleanForRow(saved)));
        assertFalse(VariantPlayerMob.isEditStandIn(null));
    }

    @Test
    void theNameIsReadOnlyFromNamedRows() {
        assertEquals("\"Librarian\"", VariantPlayerMob.customNameJson(savedStandIn()));
        assertNull(VariantPlayerMob.customNameJson(new CompoundTag()));
        assertNull(VariantPlayerMob.customNameJson(null));
    }
}
