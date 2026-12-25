package games.brennan.dungeontrain.provenance;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.brennan.dungeontrain.cheat.PlayerFreePlayIntegrity;
import games.brennan.dungeontrain.client.VersionInfo;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.net.relay.RelayOutbox;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sends a newly flagged item to the relay's hacked-item registry ({@code POST /hacked-items/report}),
 * through the durable {@link RelayOutbox}. The relay recomputes the fingerprint from the fields sent and
 * refuses an item with no hack signal, so this sends the content, not just the hash.
 */
final class HackedReporter {

    static final String PATH = "/hacked-items/report";

    /** Fingerprints already queued this run: copies of one item report once. */
    private static final Set<String> SENT = ConcurrentHashMap.newKeySet();

    private HackedReporter() {}

    /** Queue the report on a running server; true when it is queued (or was already this run). */
    static boolean report(ItemStack stack, CompoundTag flag) {
        if (ServerLifecycleHooks.getCurrentServer() == null) return false;
        // The player's relay consent, and Free Play stays off the record.
        if (!DungeonTrainConfig.isWorldInfoToRelay() || !games.brennan.dungeontrain.event.UploadConsent.machine()
                || PlayerFreePlayIntegrity.isWorldFreePlay()) return false;
        String fp = flag.getString(HackedItem.KEY_FP);
        if (fp.isEmpty()) return false;
        if (!SENT.add(fp)) return true;
        RelayOutbox.get().enqueue(PATH, body(stack, flag).toString());
        return true;
    }

    static JsonObject body(ItemStack stack, CompoundTag flag) {
        HackedFingerprint.Content c = HackedFingerprint.contentOf(stack);
        JsonObject body = new JsonObject();
        body.addProperty("id", flag.getString(HackedItem.KEY_ID));
        body.addProperty("fp", flag.getString(HackedItem.KEY_FP));
        body.addProperty("itemId", c.itemId());
        body.add("enchants", levels(c.enchants()));
        body.add("stored", levels(c.stored()));
        body.addProperty("unbreakable", c.unbreakable());
        body.addProperty("reason", flag.getString(HackedItem.KEY_WHY));
        ItemProvenance.firstHolder(stack)
            .ifPresent(u -> body.addProperty("firstUuid", u.toString().replace("-", "")));
        body.addProperty("modVersion", VersionInfo.VERSION);
        return body;
    }

    private static JsonArray levels(List<HackedFingerprint.Level> levels) {
        JsonArray arr = new JsonArray();
        for (HackedFingerprint.Level l : levels) {
            JsonArray pair = new JsonArray();
            pair.add(l.id());
            pair.add(l.level());
            arr.add(pair);
        }
        return arr;
    }

    /** Test seam: forget what was queued. */
    static void forget() {
        SENT.clear();
    }
}
