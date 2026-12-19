package games.brennan.dungeontrain.client.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Against a stand-in that keeps the relay's rule: off always sticks, back on only with a proof. */
class SwitchSyncTest {

    private final Set<String> relay = new TreeSet<>();
    private int proofs;

    private CompletableFuture<String> answer(JsonObject body, boolean proven) {
        Set<String> want = new TreeSet<>();
        body.getAsJsonArray("off").forEach(e -> want.add(e.getAsString()));
        if (proven) relay.retainAll(want);
        relay.addAll(want);
        JsonObject out = new JsonObject();
        JsonArray off = new JsonArray();
        relay.forEach(off::add);
        out.add("off", off);
        out.addProperty("needsProof", !proven && !want.containsAll(relay));
        return CompletableFuture.completedFuture(out.toString());
    }

    private SwitchSync.Result sync(List<String> off, List<String> turnedOn, boolean canProve) {
        return SwitchSync.run("u", true, off, turnedOn, b -> answer(b, false), b -> {
            proofs++;
            return canProve ? answer(b, true) : CompletableFuture.completedFuture("");
        }).join();
    }

    @Test
    void aFreshInstallTakesOverWhatIsOffAndTurnsNothingOn() {
        relay.add("kick:stream");
        SwitchSync.Result r = sync(List.of(), List.of(), true);
        assertEquals(List.of("kick:stream"), r.relayOff());
        assertFalse(r.refused());
        assertEquals(0, proofs);
        assertEquals(Set.of("kick:stream"), relay);
    }

    @Test
    void turningOneOnLeavesTheOthersOff() {
        relay.addAll(List.of("kick:stream", "tiktok:post"));
        SwitchSync.Result r = sync(List.of("discord:post"), List.of("kick:stream"), true);
        assertEquals(Set.of("discord:post", "tiktok:post"), Set.copyOf(r.relayOff()));
        assertFalse(r.refused());
        assertEquals(Set.of("discord:post", "tiktok:post"), relay);
    }

    @Test
    void withoutAProofItStaysOffAndSaysSo() {
        relay.add("kick:stream");
        SwitchSync.Result r = sync(List.of(), List.of("kick:stream"), false);
        assertEquals(List.of("kick:stream"), r.relayOff());
        assertTrue(r.refused());
    }

    @Test
    void turningOnOneTheRelayNeverHadOffNeedsNoProof() {
        assertFalse(sync(List.of(), List.of("kick:stream"), false).refused());
        assertEquals(0, proofs);
    }

    @Test
    void noAnswerChangesNothing() {
        SwitchSync.Result r = SwitchSync.run("u", true, List.of(), List.of("kick:stream"),
            b -> CompletableFuture.completedFuture(""), b -> CompletableFuture.completedFuture("")).join();
        assertNull(r.relayOff());
        assertFalse(r.refused());
    }
}
