package games.brennan.dungeontrain.market;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The MARKET attachment survives what it can't read: nothing around a bad item or record is lost. */
class MarketPlayerDataCodecTest {

    private static RegistryOps<Tag> ops;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        HolderLookup.Provider registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        ops = registries.createSerializationContext(NbtOps.INSTANCE);
    }

    private static Tag encode(MarketPlayerData d) {
        return MarketPlayerData.CODEC.encodeStart(ops, d).getOrThrow();
    }

    private static MarketPlayerData decode(Tag t) {
        return MarketPlayerData.CODEC.parse(ops, t).getOrThrow();
    }

    private static MarketPlayerData sample() {
        MarketPlayerData.Escrow e = new MarketPlayerData.Escrow("idem1", "unproven:x", "offer",
            List.of(new ItemStack(Items.DIAMOND, 3), new ItemStack(Items.EMERALD, 9)), 0, "{}", 5L);
        return MarketPlayerData.EMPTY.withEscrow(e).withDelivered("unproven:x", "tok1").withStamp("a".repeat(32), 12);
    }

    @Test
    void aRoundTripKeepsEverything() {
        MarketPlayerData back = decode(encode(sample()));
        assertEquals(2, back.escrows().get(0).items().size());
        assertTrue(back.hasDelivered("tok1"));
        assertEquals(12, back.seq());
        assertEquals("a".repeat(32), back.worldId());
    }

    @Test
    void aPriceOnlyBuyKeepsItsEmeraldsAndItsCountThroughASave() {
        // An emerald price comes out of the inventory: no stacks, the emeralds held as the fee.
        MarketPlayerData.Escrow e = new MarketPlayerData.Escrow("idem2", "unproven:x", "buy", List.of(), 596,
            "{\"listingId\":\"l1\",\"paidEmeralds\":596}", 7L);
        MarketPlayerData.Escrow back = decode(encode(MarketPlayerData.EMPTY.withEscrow(e))).escrows().get(0);
        assertEquals(0, back.items().size());
        assertEquals(596, back.fee());
        assertTrue(back.readable());
        assertTrue(back.request().contains("\"paidEmeralds\":596"));
    }

    @Test
    void anItemFromAMissingModIsKeptRawAndTheRestStillReads() {
        CompoundTag root = (CompoundTag) encode(sample());
        ListTag items = root.getList("escrows", Tag.TAG_COMPOUND).getCompound(0).getList("items", Tag.TAG_COMPOUND);
        items.getCompound(1).putString("id", "removedmod:gizmo");
        MarketPlayerData back = decode(root);
        MarketPlayerData.Escrow e = back.escrows().get(0);
        assertEquals(1, e.items().size(), "the diamonds still read");
        assertEquals(1, e.unreadable().size(), "the unknown item is held, not dropped");
        assertFalse(e.readable(), "and the escrow waits instead of being sent short or refunded");
        assertTrue(back.hasDelivered("tok1"), "every delivered token survives");
        CompoundTag again = (CompoundTag) encode(back);
        ListTag written = again.getList("escrows", Tag.TAG_COMPOUND).getCompound(0).getList("items", Tag.TAG_COMPOUND);
        assertEquals(2, written.size());
        assertTrue(written.toString().contains("removedmod:gizmo"), "written back unchanged");
        // Once the mod is back, it reads again.
        written.getCompound(1).putString("id", "minecraft:emerald");
        assertTrue(decode(again).escrows().get(0).readable());
    }

    @Test
    void aRecordThatDoesNotReadIsKeptRawBesideTheOthers() {
        CompoundTag root = (CompoundTag) encode(sample());
        CompoundTag broken = new CompoundTag();
        broken.putString("kind", "list"); // no idem, no account: not an escrow this version can read
        root.getList("escrows", Tag.TAG_COMPOUND).add(broken);
        root.getList("delivered", Tag.TAG_COMPOUND).add(new CompoundTag());
        MarketPlayerData back = decode(root);
        assertEquals(1, back.escrows().size());
        assertEquals(1, back.rawEscrows().size());
        assertEquals(1, back.rawDelivered().size());
        assertFalse(back.isEmpty());
        CompoundTag again = (CompoundTag) encode(back);
        assertEquals(2, again.getList("escrows", Tag.TAG_COMPOUND).size());
        assertEquals(2, again.getList("delivered", Tag.TAG_COMPOUND).size());
    }

    @Test
    void oldDataWithoutAStampReads() {
        CompoundTag root = (CompoundTag) encode(sample());
        root.remove("worldId");
        root.remove("seq");
        MarketPlayerData back = decode(root);
        assertEquals("", back.worldId());
        assertEquals(0, back.seq());
    }
}
