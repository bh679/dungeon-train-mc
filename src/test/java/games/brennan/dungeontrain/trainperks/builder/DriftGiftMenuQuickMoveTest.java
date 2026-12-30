package games.brennan.dungeontrain.trainperks.builder;

import games.brennan.ediblebackpacks.menu.BackpackLayout;
import games.brennan.ediblebackpacks.registry.ModAttachments;
import games.brennan.ediblebackpacks.storage.BackpackData;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Drift Gift chest with a backpack: shift-clicks go where a chest's do, and a paid gift is charged once wherever it lands. */
class DriftGiftMenuQuickMoveTest {

    private static final UUID PAYER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID SOMEONE_ELSE = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final int CHEST = 27;
    private static final int UNLOCKED = 9;
    private static final int EMERALD = DriftGiftPayout.SIXTEENTHS_PER_EMERALD;

    private FakePlayer player;
    private Inventory inventory;
    private BackpackData backpack;
    private SimpleContainer chest;
    private DriftGiftMenu menu;

    @BeforeEach
    void openChest() throws Exception {
        player = FakePlayer.create();
        inventory = new Inventory(player);
        setInventory(player, inventory);
        backpack = player.getData(ModAttachments.BACKPACK);
        backpack.setUnlocked(UNLOCKED);
        backpack.setPanelsOpen(true);
        chest = new SimpleContainer(CHEST);
        menu = new DriftGiftMenu(1, inventory, chest, 3, 1);
        DriftGiftLedger.clearAll();
    }

    @AfterEach
    void forget() {
        DriftGiftLedger.clearAll();
    }

    // ---------------- Where shift-clicks go ----------------

    @Test
    void theBackpackComesAfterTheInventory() {
        assertEquals(CHEST + 1 + 36, menu.inventoryEnd());
        assertEquals(menu.inventoryEnd() + BackpackLayout.MAX_SLOTS, menu.slots.size());
    }

    @Test
    void outOfTheChestGoesToTheInventoryFirst() {
        chest.setItem(0, new ItemStack(Items.APPLE, 5));
        shiftClick(0);
        assertPlaces(Items.APPLE, 0, 5, 0);
    }

    @Test
    void outOfTheChestOverflowsIntoTheBackpack() {
        fillInventory();
        inventory.setItem(3, new ItemStack(Items.APPLE, 62));
        chest.setItem(0, new ItemStack(Items.APPLE, 5));
        shiftClick(0);
        assertPlaces(Items.APPLE, 0, 64, 3);
    }

    @Test
    void theInventoryUnloadsIntoTheChestThenTheBackpack() {
        inventory.setItem(9, new ItemStack(Items.APPLE, 5));
        shiftClick(menu.inventoryStart());
        assertPlaces(Items.APPLE, 5, 0, 0);

        fillChest();
        inventory.setItem(9, new ItemStack(Items.APPLE, 7));
        shiftClick(menu.inventoryStart());
        assertPlaces(Items.APPLE, 0, 0, 7);
        assertTrue(menu.slots.get(menu.giftSlotIndex()).getItem().isEmpty());
    }

    @Test
    void theBackpackUnloadsIntoTheChestThenTheInventory() {
        pack(0, new ItemStack(Items.APPLE, 5));
        shiftClick(menu.inventoryEnd());
        assertPlaces(Items.APPLE, 5, 0, 0);

        fillChest();
        pack(0, new ItemStack(Items.APPLE, 7));
        shiftClick(menu.inventoryEnd());
        assertPlaces(Items.APPLE, 0, 7, 0);
        assertTrue(menu.slots.get(menu.giftSlotIndex()).getItem().isEmpty());
    }

    @Test
    void lockedAndClosedBackpacksTakeNothing() {
        fillInventory();
        chest.setItem(0, new ItemStack(Items.APPLE, 5));
        backpack.setPanelsOpen(false);
        shiftClick(0);
        assertPlaces(Items.APPLE, 5, 0, 0);

        backpack.setPanelsOpen(true);
        backpack.setUnlocked(0);
        shiftClick(0);
        assertPlaces(Items.APPLE, 5, 0, 0);
    }

    @Test
    void movingTheGiftSlotKeepsItsPlaceInTheMenuAndWhatItHolds() {
        int gift = menu.giftSlotIndex();
        menu.slots.get(gift).container.setItem(0, new ItemStack(Items.APPLE, 5));
        int slots = menu.slots.size();
        menu.placeGiftSlot(80, -25);
        assertEquals(slots, menu.slots.size());
        assertEquals(gift, menu.slots.get(gift).index);
        assertEquals(80, menu.slots.get(gift).x);
        assertEquals(-25, menu.slots.get(gift).y);
        shiftClick(gift);
        assertPlaces(Items.APPLE, 0, 5, 0);
    }

    // ---------------- Paid gifts ----------------

    /** Singleplayer: the game window predicts each click and shares the server's ledger, so it must not spend it. */
    @Test
    void theClientsPredictionSpendsNothing() throws Exception {
        ClientSidePlayer predicted = (ClientSidePlayer) Unsafes.UNSAFE.allocateInstance(ClientSidePlayer.class);
        DriftGiftLedger.setBalance(PAYER, 8);
        DriftGiftMenu.chargeBack(predicted, 8);
        assertEquals(8, DriftGiftLedger.balance(PAYER));
        DriftGiftMenu.chargeBack(player, 8);
        assertEquals(0, DriftGiftLedger.balance(PAYER));
    }

    @Test
    void aGiftTakenIntoTheBackpackIsChargedOnce() {
        fillInventory();
        inventory.setItem(0, new ItemStack(Items.EMERALD, 10));
        chest.setItem(0, gift(Items.APPLE, 5, PAYER, EMERALD));
        shiftClick(0);
        assertPlaces(Items.APPLE, 0, 0, 5);
        assertNull(DriftGiftTag.of(packed(0)));
        assertEquals(5, inventory.countItem(Items.EMERALD));
        DriftGiftHoldings.settleHeld(player, menu);
        assertEquals(5, inventory.countItem(Items.EMERALD));
    }

    @Test
    void aGiftSplitOverBothIsChargedForTheTotal() {
        fillInventory();
        inventory.setItem(0, new ItemStack(Items.EMERALD, 10));
        inventory.setItem(3, new ItemStack(Items.APPLE, 62));
        chest.setItem(0, gift(Items.APPLE, 5, PAYER, EMERALD));
        shiftClick(0);
        assertPlaces(Items.APPLE, 0, 64, 3);
        assertEquals(5, inventory.countItem(Items.EMERALD));
    }

    @Test
    void theInventoryPaysBeforeTheBackpack() {
        inventory.setItem(0, new ItemStack(Items.EMERALD, 2));
        pack(0, new ItemStack(Items.EMERALD, 9));
        assertEquals(11, DriftGiftMenu.emeraldsHeld(player));
        DriftGiftMenu.chargeBack(player, 5L * EMERALD);
        assertPlaces(Items.EMERALD, 0, 0, 6);
    }

    @Test
    void aGiftNobodyCanPayForStaysInTheChest() {
        pack(0, new ItemStack(Items.EMERALD, 4));
        chest.setItem(0, gift(Items.APPLE, 5, PAYER, EMERALD));
        shiftClick(0);
        assertPlaces(Items.APPLE, 5, 0, 0);
        assertPlaces(Items.EMERALD, 0, 0, 4);
    }

    @Test
    void aMarkedGiftFoundInTheBackpackIsSettled() {
        pack(0, gift(Items.APPLE, 3, PAYER, EMERALD));
        pack(1, new ItemStack(Items.EMERALD, 8));
        DriftGiftHoldings.settleHeld(player, null);
        assertPlaces(Items.APPLE, 0, 0, 3);
        assertPlaces(Items.EMERALD, 0, 0, 5);
        assertNull(DriftGiftTag.of(packed(0)));
        assertTrue(player.dropped.isEmpty());
    }

    @Test
    void aMarkedGiftThePayerCannotCoverIsDroppedStillMarked() {
        pack(0, gift(Items.APPLE, 3, PAYER, EMERALD));
        DriftGiftHoldings.settleHeld(player, null);
        assertPlaces(Items.APPLE, 0, 0, 0);
        assertEquals(1, player.dropped.size());
        assertEquals(3, player.dropped.getFirst().getCount());
        assertNotNull(DriftGiftTag.of(player.dropped.getFirst()));
    }

    @Test
    void someoneElsesGiftIsFreeAndKeepsItsMark() {
        fillInventory();
        chest.setItem(0, gift(Items.APPLE, 5, SOMEONE_ELSE, EMERALD));
        shiftClick(0);
        DriftGiftHoldings.settleHeld(player, menu);
        assertPlaces(Items.APPLE, 0, 0, 5);
        assertNotNull(DriftGiftTag.of(packed(0)));
    }

    @Test
    void giftedEmeraldsNeverPayForThemselves() {
        pack(0, gift(Items.EMERALD, 8, PAYER, EMERALD / 2));
        assertEquals(0, DriftGiftMenu.emeraldsHeld(player));
        pack(1, new ItemStack(Items.EMERALD, 6));
        DriftGiftHoldings.settleHeld(player, null);
        assertEquals(8, packed(0).getCount());
        assertEquals(2, packed(1).getCount());
        assertTrue(player.dropped.isEmpty());
    }

    // ---------------- Helpers ----------------

    private static ItemStack gift(Item item, int count, UUID payer, int perItem) {
        ItemStack stack = new ItemStack(item, count);
        DriftGiftTag.apply(stack, DriftGiftTag.of(payer, perItem));
        return stack;
    }

    /** Vanilla's own shift-click loop (AbstractContainerMenu#doClick), with a limit so a freeze fails the test. */
    private void shiftClick(int index) {
        if (!menu.slots.get(index).mayPickup(player)) return;
        ItemStack moved = menu.quickMoveStack(player, index);
        for (int i = 0; !moved.isEmpty() && ItemStack.isSameItem(menu.slots.get(index).getItem(), moved); i++) {
            assertTrue(i < 100, "shift-click never ends");
            moved = menu.quickMoveStack(player, index);
        }
    }

    private void pack(int slot, ItemStack stack) {
        backpack.items().setStackInSlot(slot, stack);
    }

    private ItemStack packed(int slot) {
        return backpack.items().getStackInSlot(slot);
    }

    private void fillInventory() {
        for (int i = 0; i < 36; i++) inventory.setItem(i, new ItemStack(Items.STONE, 64));
    }

    private void fillChest() {
        for (int i = 0; i < CHEST; i++) chest.setItem(i, new ItemStack(Items.STONE, 64));
    }

    private void assertPlaces(Item item, int inChest, int inInventory, int inBackpack) {
        assertEquals(inChest, chest.countItem(item), "chest");
        assertEquals(inInventory, inventory.countItem(item), "inventory");
        int n = 0;
        for (int i = 0; i < backpack.items().getSlots(); i++) if (packed(i).is(item)) n += packed(i).getCount();
        assertEquals(inBackpack, n, "backpack");
    }

    private static void setInventory(Player player, Inventory inventory) throws Exception {
        Unsafes.put(player, Player.class, "inventory", inventory);
    }

    /** A server player with no world or connection: messages go nowhere and drops are kept in a list. */
    private static final class ClientSidePlayer extends Player {

        private ClientSidePlayer(Level level, GameProfile profile) {
            super(level, BlockPos.ZERO, 0, profile);
        }

        @Override
        public UUID getUUID() {
            return PAYER;
        }

        @Override
        public boolean isSpectator() {
            return false;
        }

        @Override
        public boolean isCreative() {
            return false;
        }
    }

    private static final class FakePlayer extends ServerPlayer {

        private List<ItemStack> dropped;

        private FakePlayer(MinecraftServer server, ServerLevel level, GameProfile profile, ClientInformation info) {
            super(server, level, profile, info);
        }

        static FakePlayer create() throws Exception {
            FakePlayer player = (FakePlayer) Unsafes.UNSAFE.allocateInstance(FakePlayer.class);
            // The Zombified pack lock reads the effects.
            Unsafes.put(player, LivingEntity.class, "activeEffects", new HashMap<>());
            player.dropped = new ArrayList<>();
            return player;
        }

        @Override
        public UUID getUUID() {
            return PAYER;
        }

        @Override
        public void displayClientMessage(Component message, boolean actionBar) {}

        @Override
        public ItemEntity drop(ItemStack stack, boolean traceItem) {
            dropped.add(stack);
            return null;
        }
    }

    @SuppressWarnings("removal")
    private static final class Unsafes {

        static final sun.misc.Unsafe UNSAFE = get();

        private static sun.misc.Unsafe get() {
            try {
                Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
                field.setAccessible(true);
                return (sun.misc.Unsafe) field.get(null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        static void put(Object target, Class<?> owner, String name, Object value) throws Exception {
            UNSAFE.putObject(target, UNSAFE.objectFieldOffset(owner.getDeclaredField(name)), value);
        }
    }
}
