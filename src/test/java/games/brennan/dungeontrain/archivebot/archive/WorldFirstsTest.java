package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.loot.VaultFindFate;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldFirstsTest {

    private static final String ADA = "a".repeat(32);
    private static final String BOB = "b".repeat(32);
    private static final String CY = "c".repeat(32);

    private static final List<WorldFirsts.Adv> ALL = List.of(
        new WorldFirsts.Adv("dungeontrain:a", "key.a", false),
        new WorldFirsts.Adv("dungeontrain:b", "key.b", false),
        new WorldFirsts.Adv("dungeontrain:c", "key.c", true),
        new WorldFirsts.Adv("dungeontrain:d", "key.d", true),
        new WorldFirsts.Adv("dungeontrain:e", "key.e", false));

    private static final List<WorldFirsts.First> FIRSTS = List.of(
        new WorldFirsts.First("dungeontrain:a", ADA, "Ada", 100L),
        new WorldFirsts.First("dungeontrain:b", BOB, "Bob", 200L),
        new WorldFirsts.First("dungeontrain:c", ADA, "Ada2", 300L),
        new WorldFirsts.First("dungeontrain:gone", CY, "Cy", 400L));

    @Test
    void playersRankByFirstsHeldWithTheirNewestName() {
        ArchiveState.Board b = WorldFirsts.players(ALL, FIRSTS, BOB, 100);
        assertEquals(List.of("1 Ada2 2", "2 Bob 1"),
            b.top().stream().map(r -> r.place() + " " + r.name() + " " + r.score()).toList());
        assertTrue(b.top().get(1).you());
        assertEquals(2, b.yourRank());
        assertEquals("1", b.yourScore());
        assertEquals(2, b.count());
        assertEquals(5, b.total());
    }

    @Test
    void equalCountsShareAPlaceAndAFirstForARemovedAdvancementDoesNotCount() {
        List<WorldFirsts.First> firsts = List.of(
            new WorldFirsts.First("dungeontrain:a", ADA, "Ada", 1L),
            new WorldFirsts.First("dungeontrain:b", BOB, "Bob", 2L),
            new WorldFirsts.First("dungeontrain:gone", CY, "Cy", 3L));
        ArchiveState.Board b = WorldFirsts.players(ALL, firsts, "", 100);
        assertEquals(List.of(1, 1), b.top().stream().map(ArchiveState.Row::place).toList());
        assertEquals(0, b.yourRank());
        assertEquals(3, b.count());
    }

    @Test
    void aHiddenAdvancementKeepsItsNameFromAReaderWhoHasNotEarnedIt() {
        ArchiveState.Board b = WorldFirsts.advancements(ALL, FIRSTS, Set.of("dungeontrain:d"), ADA, 100);
        // Claimed, newest first; then the unclaimed by id.
        assertEquals(List.of("", "key.b", "key.a", "key.d", "key.e"), b.top().stream().map(ArchiveState.Row::name).toList());
        assertEquals(List.of("Ada2", "Bob", "Ada", "", ""), b.top().stream().map(ArchiveState.Row::score).toList());
        assertEquals(List.of("300", "200", "100", "", ""), b.top().stream().map(ArchiveState.Row::extra).toList());
        assertEquals(List.of(true, false, true, false, false), b.top().stream().map(ArchiveState.Row::you).toList());
        assertEquals(2, b.yourRank());
        assertEquals(2, b.count());
        assertEquals(5, b.total());
    }

    @Test
    void aHiddenAdvancementShowsOnceEarnedAndNoMaskedTitleIsSent() {
        ArchiveState.Board earned = WorldFirsts.advancements(ALL, FIRSTS, Set.of("dungeontrain:c"), "", 100);
        assertEquals("key.c", earned.top().get(0).name());
        ArchiveState.Board none = WorldFirsts.advancements(ALL, FIRSTS, Set.of(), "", 100);
        assertFalse(none.top().stream().anyMatch(r -> r.name().equals("key.c") || r.name().equals("key.d")));
    }

    @Test
    void itemsNameTheFinderAndTheHolder() {
        List<WorldFirsts.ItemFirst> items = List.of(
            new WorldFirsts.ItemFirst("minecraft:mace", ADA, "Ada", BOB, "Bob"),
            new WorldFirsts.ItemFirst("minecraft:trident", BOB, "Bob", BOB, "Bob"),
            new WorldFirsts.ItemFirst("minecraft:heavy_core", CY, "Cy", CY, "Cy"));
        ArchiveState.Board b = WorldFirsts.items(items, List.of(), id -> "item." + id, BOB, 2);
        assertEquals(2, b.top().size());
        ArchiveState.Row mace = b.top().get(0);
        assertEquals(List.of("item.minecraft:mace", "Ada", "Bob"), List.of(mace.name(), mace.score(), mace.extra()));
        assertTrue(mace.you());
        assertEquals(2, b.yourRank());
        assertEquals(3, b.count());
    }

    @Test
    void aRareItemNobodyFoundIsARowWithNoNameAfterTheFoundOnes() {
        List<WorldFirsts.ItemFirst> items = List.of(new WorldFirsts.ItemFirst("minecraft:mace", ADA, "Ada", BOB, "Bob"));
        List<String> rare = List.of("minecraft:fox_spawn_egg", "minecraft:mace", "minecraft:trident");
        ArchiveState.Board b = WorldFirsts.items(items, rare, id -> "item." + id, "", 100);
        assertEquals(List.of("item.minecraft:mace", "", ""), b.top().stream().map(ArchiveState.Row::name).toList());
        assertEquals(1, b.count());
        assertEquals(3, b.total());
        // Nothing about an unfound item is sent: no name, finder or holder.
        assertTrue(b.top().subList(1, 3).stream().allMatch(r -> r.score().isEmpty() && r.extra().isEmpty() && !r.you()));
        assertFalse(b.toString().contains("fox") || b.toString().contains("trident"));
    }

    @Test
    void anItemsListRunsFromNumberOneAndMarksTheReadersFinds() {
        List<WorldFirsts.ItemFind> finds = WorldFirsts.parseFinds(
            "{\"ok\":true,\"finds\":[{\"serial\":2,\"uuid\":\"" + BOB + "\",\"name\":\"Bob\",\"vault\":\"green\",\"ts\":9},"
                + "{\"serial\":1,\"uuid\":\"" + ADA + "\",\"name\":\"Ada\",\"vault\":\"ominous\",\"ts\":5},{\"serial\":0}]}").orElseThrow();
        String id = WorldFirsts.ITEM_PREFIX + "item.minecraft.mace";
        ArchiveState.Board b = WorldFirsts.itemFinds(id, "item.minecraft.mace", finds, BOB, 100);
        assertTrue(WorldFirsts.isItemBoard(b.id()) && WorldFirsts.isFirstsBoard(b.id()));
        assertFalse(WorldFirsts.isItemBoard(WorldFirsts.ITEM_PREFIX));
        assertEquals(List.of(1, 2), b.top().stream().map(ArchiveState.Row::place).toList());
        ArchiveState.Row second = b.top().get(1);
        assertEquals(List.of("Bob", "green", "9"), List.of(second.name(), second.score(), second.extra()));
        assertTrue(second.you());
        assertFalse(b.top().get(0).you());
        assertEquals(2, b.count());
        assertTrue(WorldFirsts.parseFinds("{\"ok\":false}").isEmpty());
    }

    @Test
    void theRelaysAnswersAreReadAndABadOneIsNoAnswer() {
        String dashed = "069a79f4-44e9-4726-a5be-fca90e38aaf5";
        List<WorldFirsts.First> firsts = WorldFirsts.parseFirsts(
            "{\"ok\":true,\"firsts\":[{\"id\":\"dungeontrain:a\",\"uuid\":\"" + dashed + "\",\"name\":\"Ada\",\"ts\":5,\"source\":\"claim\"},{\"uuid\":\"x\"},7]}")
            .orElseThrow();
        assertEquals(List.of(new WorldFirsts.First("dungeontrain:a", "069a79f444e94726a5befca90e38aaf5", "Ada", 5L)), firsts);
        List<WorldFirsts.ItemFirst> items = WorldFirsts.parseItems(
            "{\"ok\":true,\"firsts\":[{\"itemId\":\"minecraft:mace\",\"foundUuid\":\"" + ADA + "\",\"foundBy\":\"Ada\",\"heldUuid\":\"" + BOB + "\",\"heldBy\":\"Bob\",\"heldTs\":9}]}")
            .orElseThrow();
        assertEquals(List.of(new WorldFirsts.ItemFirst("minecraft:mace", ADA, "Ada", BOB, "Bob")), items);
        assertTrue(WorldFirsts.parseFirsts("{\"ok\":false}").isEmpty());
        assertTrue(WorldFirsts.parseFirsts("not json").isEmpty());
        assertTrue(WorldFirsts.parseItems("{\"error\":\"not_found\"}").isEmpty());
    }

    @Test
    void aDestroyedItemSaysHowItWentAndByWhomAndIsNoLongerHeld() {
        List<WorldFirsts.ItemFirst> items = WorldFirsts.parseItems(
            "{\"ok\":true,\"firsts\":[{\"itemId\":\"minecraft:mace\",\"foundUuid\":\"" + ADA + "\",\"foundBy\":\"Ada\",\"heldUuid\":\"" + BOB
                + "\",\"heldBy\":\"Bob\",\"fate\":\"burned\",\"fateUuid\":\"" + CY + "\",\"fateBy\":\"Cy\",\"fateTs\":9},"
                + "{\"itemId\":\"minecraft:trident\",\"foundUuid\":\"" + ADA + "\",\"foundBy\":\"Ada\",\"heldUuid\":\"" + BOB + "\",\"heldBy\":\"Bob\"}]}")
            .orElseThrow();
        ArchiveState.Board b = WorldFirsts.items(items, List.of(), id -> id, BOB, 100);
        ArchiveState.Row gone = b.top().get(0);
        assertEquals("burned", VaultFindFate.wireOf(gone.place()));
        assertEquals("Cy", gone.extra());
        assertFalse(gone.you());                       // Bob was its last holder, but holds it no more
        ArchiveState.Row kept = b.top().get(1);
        assertEquals(VaultFindFate.NONE, kept.place());
        assertEquals("Bob", kept.extra());
        assertTrue(kept.you());
        assertEquals(1, b.yourRank());
        assertEquals(2, b.count());                    // a destroyed item was still found
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        b.write(buf);
        assertEquals(b, ArchiveState.Board.read(buf));
    }

    @Test
    void aBoardKeepsItsThirdColumnAndItsCountAcrossTheWire() {
        ArchiveState.Board b = WorldFirsts.advancements(ALL, FIRSTS, Set.of(), ADA, 100);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        b.write(buf);
        assertEquals(b, ArchiveState.Board.read(buf));
    }

    @Test
    void theBooksAreReadAgainOnlyWhenDue() {
        assertTrue(WorldFirstsPool.due(1_000L, 0L, 0L));
        assertFalse(WorldFirstsPool.due(10_000L, 0L, 1_000L));                       // a failed try, too soon
        assertTrue(WorldFirstsPool.due(1_000L + WorldFirstsPool.RETRY_MS, 0L, 1_000L));
        assertFalse(WorldFirstsPool.due(100_000L, 50_000L, 50_000L));                // fresh
        assertTrue(WorldFirstsPool.due(50_000L + WorldFirstsPool.TTL_MS, 50_000L, 50_000L));
    }
}
