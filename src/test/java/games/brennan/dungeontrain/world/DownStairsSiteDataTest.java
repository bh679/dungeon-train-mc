package games.brennan.dungeontrain.world;

import games.brennan.dungeontrain.world.DownStairsSiteData.Site;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The X span a down-stairs site records, so the cross-chunk repair skips sites that cannot reach a chunk. */
final class DownStairsSiteDataTest {

    @Test
    @DisplayName("reaches: true when the span touches the window, edges inclusive")
    void reachesEdges() {
        Site site = new Site(100, false, 80, 0L, 99, 101);
        assertTrue(site.reaches(101, 120));
        assertTrue(site.reaches(80, 99));
        assertTrue(site.reaches(100, 100));
        assertFalse(site.reaches(102, 140));
        assertFalse(site.reaches(60, 98));
    }

    @Test
    @DisplayName("span survives a save / load round trip")
    void spanRoundTrips() {
        DownStairsSiteData data = new DownStairsSiteData();
        data.record(new Site(100, true, 80, 42L, 84, 115));
        CompoundTag tag = data.save(new CompoundTag(), null);
        List<Site> loaded = DownStairsSiteData.load(tag).within(0, 200);
        assertEquals(List.of(new Site(100, true, 80, 42L, 84, 115)), loaded);
    }

    @Test
    @DisplayName("a site saved before spans existed reaches as far as the largest platform")
    void legacySiteUsesLargestReach() {
        CompoundTag entry = new CompoundTag();
        entry.putInt("x", 100);
        entry.putBoolean("side", false);
        entry.putInt("surfaceY", 80);
        entry.putLong("chunk", 7L);
        ListTag list = new ListTag();
        list.add(entry);
        CompoundTag tag = new CompoundTag();
        tag.put("sites", list);

        Site site = DownStairsSiteData.load(tag).within(100, 100).get(0);
        assertEquals(100 - DownStairsSiteData.LEGACY_REACH, site.minX());
        assertEquals(100 + DownStairsSiteData.LEGACY_REACH, site.maxX());
    }
}
