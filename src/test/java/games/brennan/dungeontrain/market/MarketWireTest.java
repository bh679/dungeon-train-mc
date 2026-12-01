package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketWireTest {

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static ItemStack shulkerOf(ItemStack... inside) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(inside)));
        return box;
    }

    @Test
    void aShulkerBoxTravelsWholeAsOneLot() {
        ItemStack box = shulkerOf(new ItemStack(Items.DIAMOND, 64), new ItemStack(Items.GOLD_INGOT, 3));
        String blob = MarketWire.encode(box, registries).orElseThrow();
        ItemStack back = MarketWire.decode(blob, registries).orElseThrow();
        assertTrue(ItemStack.isSameItemSameComponents(box, back));
        assertEquals(2, MarketWire.contents(back).size());
    }

    @Test
    void displayHashIgnoresCountButNotComponents() {
        ItemStack a = new ItemStack(Items.EMERALD, 20);
        ItemStack b = new ItemStack(Items.EMERALD, 5);
        ItemStack named = new ItemStack(Items.EMERALD, 20);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Lucky"));
        assertEquals(MarketWire.componentHash(a, registries), MarketWire.componentHash(b, registries));
        assertNotEquals(MarketWire.componentHash(a, registries), MarketWire.componentHash(named, registries));
        JsonObject d = MarketWire.display(a, 320, registries);
        assertEquals("minecraft:emerald", d.get("id").getAsString());
        assertEquals(20, d.get("count").getAsInt());
    }

    /**
     * Pinned literal: the hash must not depend on the JVM (vanilla's hashItemAndComponents mixes in
     * identity hashes, so an ask set in one world never matched a payment from another). If this
     * changes, every open exact-ask listing stops matching: treat it as a breaking change.
     */
    @Test
    void componentHashIsTheSameInEveryJvm() {
        assertEquals(PINNED_EMERALD_HASH, MarketWire.componentHash(new ItemStack(Items.EMERALD, 7), registries));
    }

    @Test
    void gearMatchesWhoeverFirstHeldIt() {
        ItemStack plain = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack stamped = new ItemStack(Items.DIAMOND_SWORD);
        net.minecraft.nbt.CompoundTag history = new net.minecraft.nbt.CompoundTag();
        history.putString("who", "Someone");
        net.minecraft.nbt.CompoundTag data = new net.minecraft.nbt.CompoundTag();
        data.put(games.brennan.dungeontrain.provenance.ItemProvenance.TAG, history);
        stamped.set(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(data));
        assertEquals(MarketWire.componentHash(plain, registries), MarketWire.componentHash(stamped, registries));
        ItemStack worn = new ItemStack(Items.DIAMOND_SWORD);
        worn.setDamageValue(100);
        assertNotEquals(MarketWire.componentHash(plain, registries), MarketWire.componentHash(worn, registries));
    }

    private static final String PINNED_EMERALD_HASH = "1381086560";

    @Test
    void textInsideContainersIsSentForScreening() {
        ItemStack named = new ItemStack(Items.PAPER);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("secret note"));
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(named)));
        JsonObject lot = MarketWire.lot(shulkerOf(bundle), 0, registries).orElseThrow();
        assertTrue(lot.get("text").getAsString().contains("secret note"));
        assertEquals("inside:1", lot.getAsJsonObject("display").get("summary").getAsString());
    }

    @Test
    void containerValueIncludesWhatIsInside() {
        ItemStack box = shulkerOf(new ItemStack(Items.DIAMOND, 10), new ItemStack(Items.GOLD_INGOT, 2));
        long value = MarketValue.of(box, s -> s.is(Items.DIAMOND) ? 100 : s.is(Items.GOLD_INGOT) ? 30 : 8, 0);
        assertEquals(8 + 10 * 100 + 2 * 30, value);
    }

    @Test
    void garbageBlobsDecodeToNothing() {
        assertTrue(MarketWire.decode("not-base64!!", registries).isEmpty());
        assertTrue(MarketWire.decode("QUJD", registries).isEmpty());
    }
}
