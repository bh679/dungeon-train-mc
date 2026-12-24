package games.brennan.dungeontrain.hack;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.Unbreakable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class HackKeyMemoTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack withProvenance(ItemStack s, String carriage) {
        CompoundTag p = new CompoundTag();
        p.putUUID("who", new UUID(1L, 2L));
        p.putLong("day", 12L);
        p.putString("carriage", carriage);
        CustomData.update(DataComponents.CUSTOM_DATA, s, tag -> tag.put("dungeontrain_provenance", p));
        return s;
    }

    private static ItemStack flagged(String id) {
        ItemStack s = new ItemStack(Items.NETHERITE_SHOVEL);
        CompoundTag f = new CompoundTag();
        f.putString("id", id);
        CustomData.update(DataComponents.CUSTOM_DATA, s, tag -> tag.put(HackReports.FLAG_TAG, f));
        return s;
    }

    private static List<ItemStack> assorted() {
        ItemStack unbreakable = new ItemStack(Items.NETHERITE_CHESTPLATE);
        unbreakable.set(DataComponents.UNBREAKABLE, new Unbreakable(true));
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.STICK))));
        return List.of(new ItemStack(Items.STICK), new ItemStack(Items.STICK, 40), new ItemStack(Items.APPLE),
            withProvenance(new ItemStack(Items.DIAMOND_SWORD), "c_1"), withProvenance(new ItemStack(Items.DIAMOND_SWORD), "c_2"),
            unbreakable, flagged("aaaabbbbccccddddeeeeffff00001111"), box);
    }

    @Test
    @DisplayName("A remembered key is always the key worked out afresh, first time and every time after")
    void sameAsFresh() {
        HackKeyMemo memo = new HackKeyMemo();
        for (int pass = 0; pass < 3; pass++) {
            for (ItemStack s : assorted()) assertEquals(HackReports.incidentKey(s), memo.keyOf(s));
            memo.endPass();
        }
    }

    @Test
    @DisplayName("Stacks alike in item and components share one answer whatever their count; others never do")
    void oneAnswerPerContents() {
        AtomicInteger asked = new AtomicInteger();
        HackKeyMemo memo = new HackKeyMemo(s -> {
            asked.incrementAndGet();
            return HackReports.incidentKey(s);
        });
        for (ItemStack s : assorted()) memo.keyOf(s);
        assertEquals(7, asked.get(), "eight stacks, the two stick stacks alike");
        memo.endPass();
        for (ItemStack s : assorted()) memo.keyOf(s);
        assertEquals(7, asked.get(), "nothing new on the second pass");
    }

    @Test
    @DisplayName("Changing a stack already seen gives its new key, and the old answer is untouched")
    void changedStackIsAskedAgain() {
        HackKeyMemo memo = new HackKeyMemo();
        ItemStack sword = withProvenance(new ItemStack(Items.DIAMOND_SWORD), "c_1");
        String before = memo.keyOf(sword);
        memo.endPass();
        withProvenance(sword, "c_9");
        String after = memo.keyOf(sword);
        assertEquals(HackReports.incidentKey(sword), after);
        assertNotEquals(before, after);
        assertEquals(before, memo.keyOf(withProvenance(new ItemStack(Items.DIAMOND_SWORD), "c_1")));
        sword.set(DataComponents.UNBREAKABLE, new Unbreakable(true));
        assertEquals(HackReports.incidentKey(sword), memo.keyOf(sword));
    }

    @Test
    @DisplayName("Only the last finished pass is remembered")
    void keepsOnlyTheLastPass() {
        AtomicInteger asked = new AtomicInteger();
        HackKeyMemo memo = new HackKeyMemo(s -> {
            asked.incrementAndGet();
            return HackReports.incidentKey(s);
        });
        for (ItemStack s : assorted()) memo.keyOf(s);
        memo.endPass();
        assertEquals(7, memo.size());
        memo.keyOf(new ItemStack(Items.APPLE));
        memo.endPass();
        assertEquals(1, memo.size());
        memo.keyOf(new ItemStack(Items.STICK));
        assertEquals(8, asked.get(), "the stick was dropped a pass ago, so it is worked out again");
    }

    @Test
    @DisplayName("A search that remembers keys finds and marks exactly what one that does not would")
    void sameCatchesWithAndWithout() {
        String plainKey = HackReports.fingerprint(withProvenance(new ItemStack(Items.DIAMOND_SWORD), "c_2"));
        String flaggedKey = "aaaabbbbccccddddeeeeffff00001111";
        HackKeepMarks.Wanted plain = HackKeepMarks.Wanted.of(Map.of(flaggedKey, 23L),
            List.of(new HackKeepMarks.Keep(plainKey, 9)));
        assertTrue(plain.plain());
        HackKeepMarks.Wanted remembering = plain.remembering(new HackKeyMemo());
        List<ItemStack> a = assorted();
        List<ItemStack> b = assorted();
        Set<String> markedA = new HashSet<>();
        Set<String> markedB = new HashSet<>();
        for (int pass = 0; pass < 3; pass++) {
            for (int i = 0; i < a.size(); i++) {
                assertEquals(HackKeepMarks.isWanted(a.get(i), plain), HackKeepMarks.isWanted(b.get(i), remembering));
                assertEquals(HackKeepMarks.markWithInside(a.get(i), plain, markedA),
                    HackKeepMarks.markWithInside(b.get(i), remembering, markedB));
                assertTrue(ItemStack.matches(a.get(i), b.get(i)));
            }
            remembering.memo().endPass();
        }
        assertEquals(Set.of(plainKey, flaggedKey), markedA);
        assertEquals(markedA, markedB);
    }

    @Test
    @DisplayName("A marked item is not marked again, though an unmarked one just like it was is still found")
    void markedItemStaysMarkedOnce() {
        ItemStack first = new ItemStack(Items.STICK);
        HackKeepMarks.Wanted wanted = HackKeepMarks.Wanted
            .of(Map.of(), List.of(new HackKeepMarks.Keep(HackReports.fingerprint(first), 9)))
            .remembering(new HackKeyMemo());
        assertTrue(HackKeepMarks.markIfMatch(first, wanted, new HashSet<>()));
        wanted.memo().endPass();
        assertFalse(HackKeepMarks.isWanted(first, wanted));
        assertTrue(HackKeepMarks.isWanted(new ItemStack(Items.STICK), wanted));
    }

    @Test
    @DisplayName("A player gets a memo only while a keep needs every item hashed, and loses it on leaving")
    void memoOnlyWhilePlain() {
        UUID p = UUID.randomUUID();
        assertNull(HackKeepMarks.memoFor(p, false));
        HackKeyMemo memo = HackKeepMarks.memoFor(p, true);
        assertNotNull(memo);
        assertSame(memo, HackKeepMarks.memoFor(p, true));
        assertNull(HackKeepMarks.memoFor(p, false));
        assertNotSame(memo, HackKeepMarks.memoFor(p, true), "dropped once no keep needed it");
        HackKeyMemo again = HackKeepMarks.memoFor(p, true);
        HackKeepMarks.forgetStanding(p);
        assertNotSame(again, HackKeepMarks.memoFor(p, true));
        HackKeepMarks.forgetStanding(p);
    }
}
