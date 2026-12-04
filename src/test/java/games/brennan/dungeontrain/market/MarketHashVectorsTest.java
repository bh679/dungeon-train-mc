package games.brennan.dungeontrain.market;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.provenance.ItemProvenance;
import games.brennan.dungeontrain.trader.broker.BrokerBrowse;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * The shared vectors for {@link MarketHash} ({@code market-hash-vectors.json}) and the broker's picks
 * ({@code market-pick-vectors.json}). The relay (dp-relay {@code test-fixtures/}) keeps byte-identical
 * copies and checks its own implementations against them.
 *
 * <p>Regenerate with {@code MARKET_REGEN_VECTORS=$PWD/src/test/resources ./gradlew test --tests '*MarketHashVectorsTest'}
 * (tests run in another working directory, so the variable names the resources folder), then
 * copy both files to the relay. A changed hash breaks every open v2 ask: treat it as a breaking change.</p>
 */
class MarketHashVectorsTest {

    static final String HASH_FILE = "market/market-hash-vectors.json";
    static final String PICK_FILE = "market/market-pick-vectors.json";

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrap() throws IOException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        String regen = System.getenv("MARKET_REGEN_VECTORS");
        if (regen != null && !regen.isBlank()) {
            Path root = Path.of(regen);
            Files.createDirectories(root.resolve("market"));
            Files.writeString(root.resolve(HASH_FILE), pretty(hashVectors()), StandardCharsets.UTF_8);
            Files.writeString(root.resolve(PICK_FILE), pretty(pickVectors()), StandardCharsets.UTF_8);
        }
    }

    private static String pretty(JsonElement e) {
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(e) + "\n";
    }

    // ---- the stacks ------------------------------------------------------------------------------

    static Map<String, ItemStack> stacks() {
        Map<String, ItemStack> out = new LinkedHashMap<>();
        out.put("plain diamond x64", new ItemStack(Items.DIAMOND, 64));
        out.put("plain diamond x1", new ItemStack(Items.DIAMOND, 1));
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.setDamageValue(17);
        out.put("damaged sword", sword);
        out.put("damaged sword, first holder recorded", withProvenance(sword.copy(), "Alex"));
        out.put("damaged sword, another first holder", withProvenance(sword.copy(), "Steve"));
        out.put("plain sword, first holder recorded", withProvenance(new ItemStack(Items.DIAMOND_SWORD), "Alex"));
        ItemStack named = new ItemStack(Items.EMERALD, 20);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Lucky é 中 😀 \u0000 end"));
        out.put("named emerald (accents, CJK, emoji, NUL)", named);
        ItemStack lore = new ItemStack(Items.PAPER, 3);
        lore.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("b"), Component.literal("a"))));
        out.put("paper with lore", lore);
        CompoundTag data = new CompoundTag();
        data.putFloat("zf", 0.1f);
        data.putDouble("ad", -2.5e-300);
        data.putByte("mb", (byte) -1);
        data.putShort("ms", (short) 300);
        data.putLong("ml", Long.MIN_VALUE);
        data.putByteArray("ba", new byte[] {1, -2, 3});
        data.put("ia", new IntArrayTag(new int[] {7, -8}));
        data.put("la", new LongArrayTag(new long[] {1L << 40}));
        ListTag strings = new ListTag();
        strings.add(StringTag.valueOf("z"));
        strings.add(StringTag.valueOf("a"));
        data.put("list", strings);
        data.put("empty", new ListTag());
        CompoundTag nested = new CompoundTag();
        nested.putInt("b", 2);
        nested.putInt("a", 1);
        data.put("nested", nested);
        ItemStack odd = new ItemStack(Items.STICK);
        odd.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        out.put("stick with every tag type", odd);
        out.put("stick with every tag type, first holder recorded", withProvenance(odd.copy(), "Alex"));
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
            new ItemStack(Items.DIAMOND, 64), ItemStack.EMPTY, named.copy())));
        out.put("shulker box with items", box);
        return out;
    }

    private static ItemStack withProvenance(ItemStack stack, String who) {
        CompoundTag history = new CompoundTag();
        history.putString("who", who);
        CompoundTag data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        data.put(ItemProvenance.TAG, history);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        return stack;
    }

    static JsonObject hashVectors() {
        JsonArray arr = new JsonArray();
        stacks().forEach((name, stack) -> {
            String blob = MarketWire.encode(stack, registries).orElseThrow();
            JsonObject v = new JsonObject();
            v.addProperty("name", name);
            v.addProperty("blob", blob);
            v.addProperty("hash2", MarketHash.ofBlob(blob).orElseThrow());
            arr.add(v);
        });
        JsonObject o = new JsonObject();
        o.addProperty("about", "Shared vectors: dungeon-train-mc MarketHash and dp-relay market-hash.js must agree on every hash2. Generated by MarketHashVectorsTest; keep both copies byte-identical.");
        o.add("vectors", arr);
        return o;
    }

    static JsonObject pickVectors() {
        Random rnd = new Random(42);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 60; i++) ids.add(String.format("%024x", new java.math.BigInteger(96, rnd)));
        JsonArray arr = new JsonArray();
        long[] seeds = {0L, 1L, -1L, Long.MIN_VALUE, Long.MAX_VALUE, 123456789012345L, -987654321L};
        for (long seed : seeds) {
            Set<String> own = Set.of(ids.get((int) Math.floorMod(seed, 60)), ids.get(3));
            List<String> picks = BrokerBrowse.pick(ids, Function.identity(), own::contains, seed, 20);
            JsonObject v = new JsonObject();
            v.addProperty("seed", Long.toString(seed));
            JsonArray o = new JsonArray();
            own.stream().sorted().forEach(o::add);
            v.add("own", o);
            v.addProperty("limit", 20);
            JsonArray p = new JsonArray();
            picks.forEach(p::add);
            v.add("picks", p);
            arr.add(v);
        }
        JsonObject out = new JsonObject();
        out.addProperty("about", "Shared vectors: BrokerBrowse.pick and dp-relay /market/picks must agree. Generated by MarketHashVectorsTest.");
        JsonArray idArr = new JsonArray();
        ids.forEach(idArr::add);
        out.add("ids", idArr);
        out.add("cases", arr);
        return out;
    }

    // ---- the checks ------------------------------------------------------------------------------

    static String resource(String name) throws IOException {
        try (var in = MarketHashVectorsTest.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) throw new IOException("missing test resource " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static JsonObject load(String name) throws IOException {
        return JsonParser.parseString(resource(name)).getAsJsonObject();
    }

    @Test
    void everyCommittedHashVectorStillMatches() throws IOException {
        for (JsonElement e : load(HASH_FILE).getAsJsonArray("vectors")) {
            JsonObject v = e.getAsJsonObject();
            assertEquals(v.get("hash2").getAsString(), MarketHash.ofBlob(v.get("blob").getAsString()).orElseThrow(),
                v.get("name").getAsString());
        }
    }

    @Test
    void theCommittedVectorsAreWhatTodaysStacksEncodeTo() throws IOException {
        assertEquals(pretty(hashVectors()), resource(HASH_FILE));
        assertEquals(pretty(pickVectors()), resource(PICK_FILE));
    }

    @Test
    void hashIgnoresCountAndFirstHolderButNotComponents() {
        Map<String, String> h = new LinkedHashMap<>();
        stacks().forEach((name, s) -> h.put(name, MarketHash.ofBlob(MarketWire.encode(s, registries).orElseThrow()).orElseThrow()));
        assertEquals(h.get("plain diamond x64"), h.get("plain diamond x1"));
        assertEquals(h.get("damaged sword"), h.get("damaged sword, first holder recorded"));
        assertEquals(h.get("damaged sword"), h.get("damaged sword, another first holder"));
        assertEquals(h.get("stick with every tag type"), h.get("stick with every tag type, first holder recorded"));
        assertEquals(MarketHash.ofBlob(MarketWire.encode(new ItemStack(Items.DIAMOND_SWORD), registries).orElseThrow()).orElseThrow(),
            h.get("plain sword, first holder recorded"), "an emptied custom_data and components leave no trace");
        assertNotEquals(h.get("plain diamond x64"), h.get("named emerald (accents, CJK, emoji, NUL)"));
        assertNotEquals(h.get("damaged sword"), h.get("plain sword, first holder recorded"));
        assertEquals(64, h.get("plain diamond x1").length());
    }

    @Test
    void displayRowsAndLotsCarryHash2BesideTheOldHash() {
        ItemStack sword = stacks().get("damaged sword");
        com.google.gson.JsonObject d = MarketWire.display(sword, 0, registries);
        assertEquals(MarketHash.ofBlob(MarketWire.encode(sword, registries).orElseThrow()).orElseThrow(), d.get("hash2").getAsString());
        assertEquals(MarketWire.componentHash(sword, registries), d.get("hash").getAsString(), "older relays still match on this");
        com.google.gson.JsonObject lot = MarketWire.lot(sword, 0, registries).orElseThrow();
        assertEquals(MarketHash.ofBlob(lot.get("blob").getAsString()).orElseThrow(), lot.getAsJsonObject("display").get("hash2").getAsString());
    }

    @Test
    void garbageIsUnreadableNotAThrow() {
        assertEquals(java.util.Optional.empty(), MarketHash.ofBlob("not base64!"));
        assertEquals(java.util.Optional.empty(), MarketHash.ofBlob(""));
        assertEquals(java.util.Optional.empty(), MarketHash.ofRaw(new byte[] {10, 0}));
    }
}
