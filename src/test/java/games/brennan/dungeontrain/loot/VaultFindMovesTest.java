package games.brennan.dungeontrain.loot;

import games.brennan.dungeontrain.loot.VaultFindTag.Find;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a number 1 find changed hands. */
class VaultFindMovesTest {

    private static final UUID ADA = UUID.randomUUID();
    private static final UUID GRACE = UUID.randomUUID();
    private static final long NOW = 1_000_000L;

    @Test
    void anItemThrownToSomeoneIsAGiftOnlyForAShortWhile() {
        assertEquals(VaultFindEvent.GIFT, VaultFindMoves.pickedUp(GRACE, ADA, null, false, NOW - VaultFindMoves.GIFT_MS, NOW));
        assertEquals(VaultFindEvent.PICKED, VaultFindMoves.pickedUp(GRACE, ADA, null, false, NOW - VaultFindMoves.GIFT_MS - 1, NOW));
        assertEquals(VaultFindEvent.PICKED, VaultFindMoves.pickedUp(ADA, ADA, null, false, NOW, NOW));     // their own
        assertEquals(VaultFindEvent.PICKED, VaultFindMoves.pickedUp(GRACE, null, null, false, 0, NOW));    // a vault's, a chest's
    }

    @Test
    void onlyTheKillerGetsItByKilling() {
        assertEquals(VaultFindEvent.KILLED, VaultFindMoves.pickedUp(GRACE, ADA, GRACE, false, 0, NOW));
        assertEquals(VaultFindEvent.PICKED, VaultFindMoves.pickedUp(ADA, null, GRACE, false, 0, NOW));
        assertEquals(VaultFindEvent.GIFT, VaultFindMoves.pickedUp(ADA, null, null, true, 0, NOW));         // from an echo
    }

    @Test
    void whoHasItIsForgottenOnceItLeavesThem() {
        String item = "minecraft:moves_test";
        for (VaultFindEvent kind : VaultFindEvent.values()) {
            VaultFindHolders.moved(item, ADA, kind);
            boolean stays = switch (kind) {
                case HELD, BOUGHT, DRIFT_GIFT, KILLED, GIFT, PICKED -> true;
                default -> false;
            };
            assertEquals(!stays, VaultFindHolders.isNews(item, ADA), kind.wire());
            assertTrue(VaultFindHolders.isNews(item, GRACE));
        }
        VaultFindHolders.moved(item, null, VaultFindEvent.LOST);
        assertTrue(VaultFindHolders.isNews(item, ADA));
    }

    @Test
    void aNumberOneIsFoundWhereverItIsSaved() {
        UUID claim = UUID.randomUUID();
        ListTag inner = new ListTag();
        inner.add(slot(stack("minecraft:mace", claim, 1)));
        CompoundTag box = new CompoundTag();
        box.putString("id", "minecraft:shulker_box");
        CompoundTag boxed = new CompoundTag();
        boxed.put("minecraft:container", inner);
        box.put("components", boxed);
        ListTag items = new ListTag();
        items.add(box);
        items.add(stack("minecraft:trident", UUID.randomUUID(), 2));           // not a number 1
        CompoundTag chest = new CompoundTag();
        chest.putString("id", "minecraft:chest");
        chest.put("Items", items);
        CompoundTag room = new CompoundTag();
        room.put("cells", listOf(chest));
        assertEquals(Set.of(new Find("minecraft:mace", claim)), VaultFindTag.in(room));
        assertFalse(VaultFindTag.in(room).isEmpty());
        assertEquals(Set.of(), VaultFindTag.in(new CompoundTag()));
    }

    private static ListTag listOf(CompoundTag tag) {
        ListTag out = new ListTag();
        out.add(tag);
        return out;
    }

    private static CompoundTag slot(CompoundTag stack) {
        CompoundTag out = new CompoundTag();
        out.putInt("slot", 0);
        out.put("item", stack);
        return out;
    }

    private static CompoundTag stack(String id, UUID claim, int serial) {
        CompoundTag find = new CompoundTag();
        find.putUUID(VaultFinds.TAG_CLAIM, claim);
        find.putInt(VaultFinds.TAG_SERIAL, serial);
        CompoundTag custom = new CompoundTag();
        custom.put(VaultFinds.TAG, find);
        CompoundTag components = new CompoundTag();
        components.put("minecraft:custom_data", custom);
        CompoundTag out = new CompoundTag();
        out.putString("id", id);
        out.putInt("count", 1);
        out.put("components", components);
        return out;
    }
}
