package games.brennan.dungeontrain.nap.party;

import games.brennan.dungeontrain.nap.NapSnapshot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A guest's saved run on its way from the host's world to their own game and back. */
class PartyRunTest {

    private static final UUID ALEX = new UUID(0, 2), ROBIN = new UUID(0, 3);
    private final NapParty.Host host = NapParty.Host.begin();

    private static NapSnapshot nap(long savedAt) {
        CompoundTag player = new CompoundTag();
        player.putInt("XpLevel", 12);
        player.putFloat("Health", 7.5f);
        ListTag inventory = new ListTag();
        for (int i = 0; i < 40; i++) inventory.add(StringTag.valueOf("item " + i));
        player.put("Inventory", inventory);
        return new NapSnapshot(UUID.randomUUID(), savedAt, "0.1.0", "", player, 100, 4, "", 1, 1, false, "hard");
    }

    private NapSnapshot signed(UUID player, NapSnapshot nap) {
        return RunSignature.sign(host.key(), player, nap, new NapParty.Guest(host.runId(), "Sam", "World 1")).orElseThrow();
    }

    /** Through the packets, as bytes. */
    private static NapSnapshot sent(NapSnapshot nap) throws IOException {
        RunParts.Incoming in = new RunParts.Incoming();
        for (byte[] part : RunParts.split(nap)) assertTrue(in.add(part));
        return in.finish();
    }

    @Test
    @DisplayName("a run comes back whole, and the address, confirmation and binding don't break its signature")
    void roundTrip() throws IOException {
        NapSnapshot nap = signed(ALEX, nap(5));
        NapSnapshot stored = nap.withParty(nap.guestOf().withAddress("10.0.0.2:5000").asConfirmed());
        NapSnapshot back = sent(sent(stored));
        assertEquals(nap.player(), back.player());
        assertEquals("10.0.0.2:5000", back.guestOf().address());
        assertTrue(back.guestOf().confirmed());
        assertTrue(RunSignature.matches(host.key(), ALEX, back));
        assertTrue(RunSignature.matches(host.key(), ALEX, back.boundTo("World 2")));
        assertEquals(GuestArrivals.Verdict.GOOD, GuestArrivals.judge(host, ALEX, back));
    }

    @Test
    @DisplayName("an edited run, someone else's run, or one from another world is refused")
    void refused() {
        NapSnapshot nap = signed(ALEX, nap(5));
        CompoundTag richer = nap.toTag();
        richer.getCompound("player").putInt("XpLevel", 99);
        assertEquals(GuestArrivals.Verdict.REFUSED, GuestArrivals.judge(host, ALEX, NapSnapshot.fromTag(richer)));
        assertEquals(GuestArrivals.Verdict.REFUSED, GuestArrivals.judge(host, ROBIN, nap));
        assertEquals(GuestArrivals.Verdict.REFUSED, GuestArrivals.judge(NapParty.Host.begin(), ALEX, nap));
        assertEquals(GuestArrivals.Verdict.REFUSED, GuestArrivals.judge(host, ALEX, nap.withParty(null)));
        assertEquals(GuestArrivals.Verdict.REFUSED, GuestArrivals.judge(host, ALEX, nap.asFreePlay()));
        assertEquals(GuestArrivals.Verdict.NONE, GuestArrivals.judge(host, ALEX, null));
    }

    @Test
    @DisplayName("a run wakes once")
    void once() {
        NapSnapshot nap = signed(ALEX, nap(5));
        NapParty.Host kept = host.holding(ALEX, HeldRun.safe(nap, "survival-hard"));
        assertNotNull(GuestArrivals.choose(kept.held().get(ALEX), null));
        NapParty.Host after = kept.woken(ALEX, nap.napId());
        assertTrue(after.held().isEmpty());
        assertEquals(GuestArrivals.Verdict.ALREADY_WOKE, GuestArrivals.judge(after, ALEX, nap));
        assertNull(GuestArrivals.choose(after.held().get(ALEX), null));
    }

    @Test
    @DisplayName("the newer of the kept copy and the one brought back wakes")
    void newer() {
        HeldRun held = HeldRun.safe(signed(ALEX, nap(5)), "survival-hard");
        NapSnapshot later = signed(ALEX, nap(6));
        assertEquals(later.napId(), GuestArrivals.choose(held, later).nap().napId());
        assertEquals(held.nap().napId(), GuestArrivals.choose(held, signed(ALEX, nap(4))).nap().napId());
    }

    @Test
    @DisplayName("the host's half survives being saved with the host's own run")
    void hostTag() {
        NapSnapshot nap = signed(ALEX, nap(5));
        NapParty.Host full = host.holding(ALEX, new HeldRun(nap, "survival-hard", true, "a fall", "Zombie"))
            .handedTo(ROBIN).woken(new UUID(0, 9), new UUID(1, 1)).withPort(25590);
        NapSnapshot read = NapSnapshot.fromTag(nap(7).withParty(full).toTag());
        NapParty.Host back = (NapParty.Host) read.party();
        assertEquals(full.runId(), back.runId());
        assertArrayEquals(full.key(), back.key());
        assertEquals(full.used(), back.used());
        assertEquals(full.away(), back.away());
        assertEquals(25590, back.port());
        HeldRun held = back.held().get(ALEX);
        assertTrue(held.deathOwed());
        assertEquals("a fall", held.cause());
        assertTrue(RunSignature.matches(back.key(), ALEX, held.nap()));
        assertNull(read.guestOf());
    }

    @Test
    @DisplayName("a save from before this has no party and still reads")
    void olderSave() {
        CompoundTag tag = nap(5).toTag();
        assertFalse(tag.contains("party"));
        assertNull(NapSnapshot.fromTag(tag).party());
        assertFalse(NapSnapshot.fromTag(tag).photoKey().isEmpty());
    }

    @Test
    @DisplayName("parts that are not a run, or too many of them, give nothing")
    void badParts() {
        RunParts.Incoming junk = new RunParts.Incoming();
        assertTrue(junk.add(new byte[] {1, 2, 3}));
        assertNull(junk.finish());
        RunParts.Incoming flood = new RunParts.Incoming();
        byte[] part = new byte[RunParts.PART_BYTES];
        int taken = 0;
        while (flood.add(part)) taken += part.length;
        assertTrue(taken <= RunParts.MAX_BYTES);
    }
}
