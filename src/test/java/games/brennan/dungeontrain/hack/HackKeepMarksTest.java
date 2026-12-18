package games.brennan.dungeontrain.hack;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HackKeepMarksTest {

    private static final String KEY = "aaaabbbbccccddddeeeeffff00001111";

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack flagged(String id) {
        ItemStack s = new ItemStack(Items.NETHERITE_SHOVEL);
        CompoundTag f = new CompoundTag();
        f.putString("id", id);
        CompoundTag root = new CompoundTag();
        root.put(HackReports.FLAG_TAG, f);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        return s;
    }

    @Test
    @DisplayName("Keeps are remembered once per fingerprint, empty ones skipped, read back in order")
    void addAndRead() {
        CompoundTag data = new CompoundTag();
        HackKeepMarks.add(data, new HackKeepMarks.Keep(KEY, 9));
        HackKeepMarks.add(data, new HackKeepMarks.Keep(KEY, 9));
        HackKeepMarks.add(data, new HackKeepMarks.Keep("", 10));
        HackKeepMarks.add(data, new HackKeepMarks.Keep("other", 11));
        assertEquals(List.of(new HackKeepMarks.Keep(KEY, 9), new HackKeepMarks.Keep("other", 11)),
            HackKeepMarks.read(data));
    }

    @Test
    @DisplayName("The list is capped, oldest dropped; remove forgets one and clears the tag when empty")
    void capAndRemove() {
        CompoundTag data = new CompoundTag();
        for (int i = 0; i < HackKeepMarks.MAX_KEEPS + 3; i++) HackKeepMarks.add(data, new HackKeepMarks.Keep("k" + i, i));
        List<HackKeepMarks.Keep> keeps = HackKeepMarks.read(data);
        assertEquals(HackKeepMarks.MAX_KEEPS, keeps.size());
        assertEquals("k3", keeps.get(0).fingerprint());
        for (HackKeepMarks.Keep k : keeps) HackKeepMarks.remove(data, k.fingerprint());
        assertFalse(data.contains(HackKeepMarks.KEEPS_TAG));
    }

    @Test
    @DisplayName("Only the kept item is marked verified, once")
    void marksOnlyTheItem() {
        HackKeepMarks.Keep keep = new HackKeepMarks.Keep(KEY, 9);
        ItemStack item = flagged(KEY);
        ItemStack other = flagged("ffffffffffffffffffffffffffffffff");
        assertTrue(HackKeepMarks.markIfMatch(item, keep));
        assertTrue(HackVerified.isVerified(item));
        assertFalse(HackKeepMarks.markIfMatch(item, keep), "already marked");
        assertFalse(HackKeepMarks.markIfMatch(other, keep));
        assertFalse(HackVerified.isVerified(other));
        assertFalse(HackKeepMarks.markIfMatch(ItemStack.EMPTY, keep));
    }

    @Test
    @DisplayName("A kept item inside a carried shulker box is marked too")
    void marksInsideBox() {
        HackKeepMarks.Keep keep = new HackKeepMarks.Keep(KEY, 9);
        ItemStack box = new ItemStack(Items.LIGHT_BLUE_SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(flagged(KEY))));
        int[] n = {0};
        HackContainerCheck.forEachInside(box, inner -> {
            if (!HackKeepMarks.markIfMatch(inner, keep)) return false;
            n[0]++;
            return true;
        }, s -> null);
        assertEquals(1, n[0]);
        ItemStack inside = box.get(DataComponents.CONTAINER).nonEmptyItems().iterator().next();
        assertTrue(HackVerified.isVerified(inside));
    }

    @Test
    @DisplayName("Standing keeps parse from the relay's answer; fallback ids and bad entries are skipped")
    void parseStanding() {
        String body = "{\"outcomes\":[],\"keeps\":[{\"incidentId\":23,\"fingerprint\":\"" + KEY + "\"},"
            + "{\"incidentId\":24,\"fingerprint\":\"" + KEY + "deadbeef\"},{\"incidentId\":0,\"fingerprint\":\"" + KEY + "\"},"
            + "{\"oops\":1},7]}";
        assertEquals(List.of(new HackKeepMarks.Keep(KEY, 23)), HackKeepMarks.parse(body));
        assertEquals(List.of(), HackKeepMarks.parse("{\"outcomes\":[]}"), "an older relay sends none");
        assertEquals(List.of(), HackKeepMarks.parse(""));
    }

    @Test
    @DisplayName("Standing keeps are replaced by each answer, lapse unless renewed, and are forgotten at logout")
    void standingLapses() {
        java.util.UUID p = java.util.UUID.randomUUID();
        HackKeepMarks.setStanding(p, List.of(new HackKeepMarks.Keep(KEY, 23)), 1_000L);
        assertEquals(java.util.Map.of(KEY, 23L), HackKeepMarks.standing(p, 999L));
        assertEquals(java.util.Map.of(), HackKeepMarks.standing(p, 1_000L), "lapsed");
        HackKeepMarks.setStanding(p, List.of(new HackKeepMarks.Keep(KEY, 23)), 5_000L);
        HackKeepMarks.setStanding(p, List.of(), 9_000L);
        assertEquals(java.util.Map.of(), HackKeepMarks.standing(p, 0L), "an empty answer clears them");
        HackKeepMarks.setStanding(p, List.of(new HackKeepMarks.Keep(KEY, 23)), 5_000L);
        HackKeepMarks.forgetStanding(p);
        assertEquals(java.util.Map.of(), HackKeepMarks.standing(p, 0L));
    }

    @Test
    @DisplayName("A standing keep marks its item and what is inside a box, once, and leaves other items alone")
    void standingMarks() {
        java.util.Map<String, Long> keeps = java.util.Map.of(KEY, 23L);
        ItemStack kept = flagged(KEY);
        assertEquals(1, HackKeepMarks.markWithInside(kept, keeps));
        assertTrue(HackVerified.isVerified(kept));
        assertEquals(0, HackKeepMarks.markWithInside(kept, keeps), "already verified");
        ItemStack other = flagged("ffffeeeeddddccccbbbbaaaa99998888");
        assertEquals(0, HackKeepMarks.markWithInside(other, keeps));
        assertFalse(HackVerified.isVerified(other));
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(flagged(KEY), flagged("ffffeeeeddddccccbbbbaaaa99998888"))));
        assertEquals(1, HackKeepMarks.markWithInside(box, keeps));
    }
}
