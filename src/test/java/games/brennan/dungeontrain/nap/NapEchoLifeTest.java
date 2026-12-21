package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.compat.EchoLifeCarry;
import games.brennan.dungeontrain.data.InstallKey;
import games.brennan.playermob.entity.DispositionTraits;
import games.brennan.playermob.player.PlayerLifeRecord.Signal;
import games.brennan.playermob.player.PlayerLifeStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The echo of a life that napped is made from the whole life: PlayerMob's record of it goes with the nap.
 * Uses PlayerMob's own store, so a change to its saved format fails here.
 */
class NapEchoLifeTest {

    private static final String SLOT = NapSlot.key(false, Difficulty.HARD);
    private static final long NAPPED_AT = 50_000L;
    private final UUID player = UUID.randomUUID();
    private final UUID guest = UUID.randomUUID();
    private final UUID wolf = UUID.randomUUID();
    @TempDir Path root;

    @BeforeEach
    void setUp() {
        InstallKey.useDirectoryForTests(root);
    }

    @AfterEach
    void tearDown() {
        InstallKey.resetForTests();
    }

    private static CompoundTag saved(PlayerLifeStore store) {
        return store.save(new CompoundTag(), null);
    }

    private static CompoundTag traits(PlayerLifeStore store, UUID id) {
        DispositionTraits traits = store.current(id).toTraits();
        CompoundTag tag = new CompoundTag();
        traits.save(tag);
        return tag;
    }

    /** A cruel life with every kind of record in it, and a wolf last seen at 40,000 ticks. */
    private PlayerLifeStore livedLife() {
        PlayerLifeStore store = new PlayerLifeStore();
        store.credit(player, Signal.ATTACK, 30f);
        store.credit(player, Signal.KILL, 0f);
        store.creditReflex(player, r -> r.withActions(200, 20f).withArrow(true, true));
        store.creditReading(player, r -> r.withOpened(1).withSession(90));
        store.creditWriting(player, w -> w.withWritten().withSigned());
        store.creditShopping(player, s -> s.withTrade(UUID.randomUUID(), 5, 3, 0));
        store.credit(guest, Signal.GIFT, 2f);
        CompoundTag tag = saved(store);
        CompoundTag pet = new CompoundTag();
        pet.putUUID("Pet", wolf);
        pet.put("Snapshot", new CompoundTag());
        pet.putLong("LastSeen", 40_000L);
        ListTag ledger = new ListTag();
        ledger.add(pet);
        CompoundTag entry = new CompoundTag();
        entry.putUUID("UUID", player);
        entry.put("Ledger", ledger);
        tag.getList("Pets", 10).add(entry);
        return PlayerLifeStore.load(tag, null);
    }

    private static PlayerLifeStore wake(PlayerLifeStore world, UUID owner, NapSnapshot nap) {
        return PlayerLifeStore.load(EchoLifeCarry.merge(saved(world), owner, nap.echoLife()), null);
    }

    private NapSnapshot nap(PlayerLifeStore store) {
        return NapTestFiles.napAt("World 1796281000000", 1_000L)
            .withEchoLife(EchoLifeCarry.export(saved(store), player, NAPPED_AT));
    }

    @Test
    void theWholeLifeComesThroughTheNapFile() throws IOException {
        PlayerLifeStore before = livedLife();
        NapStore naps = new NapStore(root);
        naps.save(player, SLOT, nap(before));
        PlayerLifeStore after = wake(new PlayerLifeStore(), player, naps.load(player, SLOT).orElseThrow());

        CompoundTag expected = traits(before, player);
        assertEquals(9, expected.getInt("FightFlight"), "the life was a violent one, not the default 5");
        assertEquals(expected, traits(after, player));
        assertEquals(before.current(player).reading().chanceScore(), after.current(player).reading().chanceScore());
        assertEquals(1, after.current(player).writing().signed());
        assertEquals(1, after.shopping(player).trades());
        assertTrue(after.pets(player).get(wolf).alive());
    }

    @Test
    void conductAfterWakingAddsToIt() {
        PlayerLifeStore woken = wake(new PlayerLifeStore(), player, nap(livedLife()));
        woken.credit(player, Signal.KILL, 0f);
        PlayerLifeStore again = wake(new PlayerLifeStore(), player, nap(woken));
        again.credit(player, Signal.ATTACK, 5f);
        assertEquals(2, again.current(player).kills());
        assertEquals(35f, again.current(player).damageDealt());
        again.resetCurrent(player);
        assertTrue(again.current(player).isEmpty() && again.pets(player).isEmpty() && again.shopping(player).isEmpty(),
            "a life that ends still leaves nothing behind");
    }

    @Test
    void aPetSeenAfterWakingIsMoreRecent() {
        PlayerLifeStore woken = wake(new PlayerLifeStore(), player, nap(livedLife()));
        assertEquals(40_000L - NAPPED_AT, woken.pets(player).get(wolf).lastSeen());
    }

    @Test
    void otherPlayersAreLeftAlone() {
        PlayerLifeStore before = livedLife();
        NapSnapshot nap = nap(before);
        assertTrue(wake(new PlayerLifeStore(), player, nap).current(guest).isEmpty(), "not taken along");
        assertEquals(2f, before.current(guest).kindness(), "still in the world left behind");

        PlayerLifeStore world = new PlayerLifeStore();
        world.credit(guest, Signal.GIFT, 7f);
        assertEquals(7f, wake(world, player, nap).current(guest).kindness());
    }

    @Test
    void wakingTwiceCountsOnce() {
        NapSnapshot nap = nap(livedLife());
        PlayerLifeStore twice = wake(wake(new PlayerLifeStore(), player, nap), player, nap);
        assertEquals(1, twice.current(player).kills());
        assertEquals(1, twice.pets(player).size());
    }

    @Test
    void everyCopyOfANapKeepsIt() {
        NapSnapshot nap = nap(livedLife());
        assertFalse(nap.echoLife().isEmpty());
        assertEquals(nap.echoLife(), nap.asFreePlay().withX(5).withPIdx(3).withPlace(null).withMarket(null)
            .boundTo("World 1796281368024").echoLife());
        assertEquals(nap.echoLife(), nap.forTest().echoLife());
    }

    @Test
    void restoredFromItsBackup() throws IOException {
        NapSnapshot nap = nap(livedLife());
        NapStore store = new NapStore(root);
        store.save(player, SLOT, nap);
        byte[] file = Files.readAllBytes(store.fileFor(player, SLOT));
        NapStore other = new NapStore(Files.createDirectories(root.resolve("other")));
        NapRestore.Outcome o = NapRestore.prepare(other, player, SLOT, nap.napId(), false, file, NapRestore.sha256(file), l -> false);
        assertEquals(nap.echoLife(), o.prepared().nap().echoLife());
    }

    @Test
    void anOlderNapHasNone() {
        NapSnapshot old = NapTestFiles.napAt("World 1796281000000", 1_000L);
        assertFalse(old.toTag().contains("echoLife"));
        assertTrue(NapSnapshot.fromTag(old.toTag()).echoLife().isEmpty());
        assertTrue(EchoLifeCarry.export(new CompoundTag(), player, 5).isEmpty());
    }
}
