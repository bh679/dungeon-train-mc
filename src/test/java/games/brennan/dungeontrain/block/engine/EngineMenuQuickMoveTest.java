package games.brennan.dungeontrain.block.engine;

import games.brennan.ediblebackpacks.menu.BackpackLayout;
import games.brennan.ediblebackpacks.registry.ModAttachments;
import games.brennan.ediblebackpacks.storage.BackpackData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shift-clicks on the real engine screen container: coal reaches the engine from a backpack, and nothing is lost. */
class EngineMenuQuickMoveTest {

    private static final int UNLOCKED = 9;

    private Inventory inventory;
    private BackpackData backpack;
    private SimpleContainer engine;
    private SimpleContainerData data;
    private EngineMenu menu;
    private ServerPlayer player;

    @BeforeEach
    void openScreen() throws Exception {
        player = playerWithoutAWorld();
        inventory = new Inventory(player);
        backpack = player.getData(ModAttachments.BACKPACK);
        backpack.setUnlocked(UNLOCKED);
        backpack.setPanelsOpen(true);
        engine = new SimpleContainer(1);
        data = new SimpleContainerData(2);
        menu = new EngineMenu(1, inventory, engine, data, true, "", "", false, java.util.List.of());
    }

    @Test
    void theBackpackComesAfterTheInventory() {
        assertEquals(EngineMenu.INV_END + BackpackLayout.MAX_SLOTS, menu.slots.size());
    }

    @Test
    void backpackCoalFuelsTheEngine() {
        pack(0, new ItemStack(Items.COAL, 5));
        shiftClick(EngineMenu.INV_END);
        assertCoal(5, 0, 0);
    }

    @Test
    void charcoalCounts() {
        pack(0, new ItemStack(Items.CHARCOAL, 5));
        shiftClick(EngineMenu.INV_END);
        assertEquals(5, engine.getItem(0).getCount());
    }

    @Test
    void coalTheEngineHasNoRoomForStaysPut() {
        pack(0, new ItemStack(Items.COAL, 20));
        shiftClick(EngineMenu.INV_END);
        assertCoal(12, 0, 8);

        engine.clearContent();
        backpack.items().setStackInSlot(0, ItemStack.EMPTY);
        inventory.setItem(9, new ItemStack(Items.COAL, 20));
        shiftClick(EngineMenu.INV_START);
        assertCoal(12, 8, 0);
    }

    @Test
    void bankedCoalTakesUpRoom() {
        data.set(0, 10);
        pack(0, new ItemStack(Items.COAL, 5));
        shiftClick(EngineMenu.INV_END);
        assertCoal(2, 0, 3);
    }

    @Test
    void aFullEngineSwapsCoalBetweenBackpackAndInventory() {
        data.set(0, 12);
        pack(0, new ItemStack(Items.COAL, 5));
        shiftClick(EngineMenu.INV_END);
        assertCoal(0, 5, 0);
        shiftClick(EngineMenu.INV_START);
        assertCoal(0, 0, 5);
    }

    @Test
    void coalComesOutToTheInventoryFirst() {
        engine.setItem(0, new ItemStack(Items.COAL, 5));
        shiftClick(EngineMenu.COAL);
        assertCoal(0, 5, 0);
    }

    @Test
    void coalComesOutToTheBackpackWhenTheInventoryIsFull() {
        fillInventory();
        engine.setItem(0, new ItemStack(Items.COAL, 5));
        shiftClick(EngineMenu.COAL);
        assertCoal(0, 0, 5);
    }

    @Test
    void coalSplitsOverTheInventoryAndTheBackpack() {
        fillInventory();
        inventory.setItem(3, new ItemStack(Items.COAL, 62));
        engine.setItem(0, new ItemStack(Items.COAL, 5));
        shiftClick(EngineMenu.COAL);
        assertCoal(0, 64, 3);
    }

    @Test
    void withNoRoomAnywhereNothingMoves() {
        fillInventory();
        for (int i = 0; i < UNLOCKED; i++) pack(i, new ItemStack(Items.STONE, 64));
        engine.setItem(0, new ItemStack(Items.COAL, 5));
        shiftClick(EngineMenu.COAL);
        assertCoal(5, 0, 0);
    }

    @Test
    void lockedAndClosedBackpacksTakeNothing() {
        fillInventory();
        engine.setItem(0, new ItemStack(Items.COAL, 5));
        backpack.setPanelsOpen(false);
        shiftClick(EngineMenu.COAL);
        assertCoal(5, 0, 0);

        backpack.setPanelsOpen(true);
        backpack.setUnlocked(0);
        shiftClick(EngineMenu.COAL);
        assertCoal(5, 0, 0);
    }

    @Test
    void otherItemsNeverEnterTheEngine() {
        pack(0, new ItemStack(Items.STONE, 7));
        shiftClick(EngineMenu.INV_END);
        assertTrue(engine.isEmpty());
        assertEquals(7, inInventory(Items.STONE));
        shiftClick(EngineMenu.INV_START);
        assertTrue(engine.isEmpty());
        assertEquals(7, inBackpack(Items.STONE));
    }

    /** No level to join in a unit test. The Zombified pack lock reads the effects, so those are filled in. */
    @SuppressWarnings("removal")
    private static ServerPlayer playerWithoutAWorld() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) field.get(null);
        ServerPlayer player = (ServerPlayer) unsafe.allocateInstance(ServerPlayer.class);
        Field effects = LivingEntity.class.getDeclaredField("activeEffects");
        unsafe.putObject(player, unsafe.objectFieldOffset(effects), new HashMap<>());
        return player;
    }

    /** Vanilla's own shift-click loop (AbstractContainerMenu#doClick), with a limit so a freeze fails the test. */
    private void shiftClick(int index) {
        assertTrue(menu.slots.get(index).mayPickup(player));
        ItemStack moved = menu.quickMoveStack(player, index);
        for (int i = 0; !moved.isEmpty() && ItemStack.isSameItem(menu.slots.get(index).getItem(), moved); i++) {
            assertTrue(i < 100, "shift-click never ends");
            moved = menu.quickMoveStack(player, index);
        }
    }

    private void pack(int slot, ItemStack stack) {
        backpack.items().setStackInSlot(slot, stack);
    }

    private void fillInventory() {
        for (int i = 0; i < 36; i++) inventory.setItem(i, new ItemStack(Items.STONE, 64));
    }

    private void assertCoal(int inEngine, int inInventory, int inBackpack) {
        assertEquals(inEngine, engine.getItem(0).getCount(), "engine");
        assertEquals(inInventory, inInventory(Items.COAL), "inventory");
        assertEquals(inBackpack, inBackpack(Items.COAL), "backpack");
    }

    private int inInventory(Item item) {
        return inventory.countItem(item);
    }

    private int inBackpack(Item item) {
        int n = 0;
        for (int i = 0; i < backpack.items().getSlots(); i++) {
            ItemStack stack = backpack.items().getStackInSlot(i);
            if (stack.is(item)) n += stack.getCount();
        }
        return n;
    }
}
