package games.brennan.dungeontrain.hack;

import games.brennan.dungeontrain.hack.HackRemovals.Order;
import games.brennan.dungeontrain.hack.HackRemovals.Removed;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class HackRemovalsTest {

    private static final String KEY = "aaaabbbbccccddddeeeeffff00001111";
    private static final String OTHER = "ffffffffffffffffffffffffffffffff";
    private static final List<Order> ORDERS = List.of(new Order(76, KEY));
    private static final Function<ItemStack, String> COPY = s -> "copy of " + s.getItem();
    private static final Function<ItemStack, IItemHandler> NO_HANDLER = s -> null;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack flagged(String id) {
        ItemStack s = new ItemStack(Items.DIAMOND_BOOTS);
        CompoundTag f = new CompoundTag();
        f.putString("id", id);
        CompoundTag root = new CompoundTag();
        root.put(HackReports.FLAG_TAG, f);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        return s;
    }

    private static ItemStack box(ItemStack... items) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(items)));
        return box;
    }

    private static ItemStack bundle(ItemStack... items) {
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(items)));
        return bundle;
    }

    private static List<ItemStack> inBox(ItemStack box) {
        return box.get(DataComponents.CONTAINER).stream().toList();
    }

    private static List<Removed> remove(ItemStack stack) {
        return HackRemovals.removeFrom(stack, ORDERS, COPY, NO_HANDLER);
    }

    @Test
    @DisplayName("A loose ordered item is deleted, and its copy, count and order come back")
    void loose() {
        ItemStack boots = flagged(KEY);
        List<Removed> gone = remove(boots);
        assertTrue(boots.isEmpty());
        assertEquals(1, gone.size());
        assertEquals(ORDERS.get(0), gone.get(0).order());
        assertEquals(1, gone.get(0).count());
        assertEquals("copy of minecraft:diamond_boots", gone.get(0).snbt());
    }

    @Test
    @DisplayName("Another hacked item, a verified one and a plain one all stay")
    void othersStay() {
        ItemStack other = flagged(OTHER);
        ItemStack verified = flagged(KEY);
        HackVerified.mark(verified, 76);
        ItemStack plain = new ItemStack(Items.DIAMOND_BOOTS);
        for (ItemStack s : List.of(other, verified, plain)) {
            assertTrue(remove(s).isEmpty());
            assertFalse(s.isEmpty());
        }
    }

    @Test
    @DisplayName("An item with no copy to keep is never deleted")
    void noCopyNoDelete() {
        ItemStack boots = flagged(KEY);
        assertTrue(HackRemovals.removeFrom(boots, ORDERS, s -> null, NO_HANDLER).isEmpty());
        assertFalse(boots.isEmpty());
    }

    @Test
    @DisplayName("In a shulker box only the ordered item goes; the rest keeps its slot")
    void insideBox() {
        ItemStack box = box(new ItemStack(Items.DIRT, 64), flagged(KEY), flagged(OTHER), new ItemStack(Items.APPLE, 3));
        assertEquals(1, remove(box).size());
        List<ItemStack> left = inBox(box);
        assertEquals(64, left.get(0).getCount());
        assertTrue(left.get(1).isEmpty());
        assertEquals(OTHER, HackReports.incidentKey(left.get(2)));
        assertEquals(3, left.get(3).getCount());
        assertTrue(remove(box).isEmpty(), "nothing left to remove");
    }

    @Test
    @DisplayName("A bundle keeps its other items and no emptied entry, so it still saves")
    void insideBundle() {
        ItemStack bundle = bundle(new ItemStack(Items.APPLE), flagged(KEY));
        ItemStack box = box(bundle);
        assertEquals(1, remove(box).size());
        BundleContents left = inBox(box).get(0).get(DataComponents.BUNDLE_CONTENTS);
        assertEquals(1, left.size());
        assertTrue(left.getItemUnsafe(0).is(Items.APPLE));
    }

    @Test
    @DisplayName("Two copies in one box are two removals")
    void twoCopies() {
        assertEquals(2, remove(box(flagged(KEY), flagged(KEY))).size());
    }

    @Test
    @DisplayName("A backpack is emptied of it, also inside a shulker box")
    void insideBackpack() {
        // Items held under a key the walk does not know, reached only through the handler.
        ItemStackHandler pack = new ItemStackHandler(2);
        pack.setStackInSlot(0, flagged(KEY));
        pack.setStackInSlot(1, new ItemStack(Items.APPLE));
        ItemStack bag = new ItemStack(Items.LEATHER);
        Function<ItemStack, IItemHandler> handlers = s -> s.is(Items.LEATHER) ? pack : null;
        assertEquals(1, HackRemovals.removeFrom(box(bag), ORDERS, COPY, handlers).size());
        assertTrue(pack.getStackInSlot(0).isEmpty());
        assertTrue(pack.getStackInSlot(1).is(Items.APPLE));
    }

    @Test
    @DisplayName("What a backpack in a shulker box loses is written back into the box")
    void nestedBackpackWrittenBack() {
        // This handler keeps its items on the stack, so a box that isn't rewritten would still hold the item.
        Function<ItemStack, IItemHandler> handlers = s -> s.is(Items.LEATHER) ? new TagHandler(s) : null;
        ItemStack bag = new ItemStack(Items.LEATHER);
        CustomData.update(DataComponents.CUSTOM_DATA, bag, t -> t.putBoolean("holds", true));
        ItemStack box = box(bag);
        assertEquals(1, HackRemovals.removeFrom(box, ORDERS, COPY, handlers).size());
        assertFalse(inBox(box).get(0).get(DataComponents.CUSTOM_DATA).copyTag().getBoolean("holds"));
        assertTrue(HackRemovals.removeFrom(box, ORDERS, COPY, handlers).isEmpty());
    }

    /** One slot, holding the ordered item while the stack says so. */
    private static final class TagHandler extends ItemStackHandler {
        private final ItemStack bag;

        TagHandler(ItemStack bag) {
            super(1);
            boolean holds = bag.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getBoolean("holds");
            if (holds) stacks.set(0, flagged(KEY));
            this.bag = bag;
        }

        @Override
        protected void onContentsChanged(int slot) {
            CustomData.update(DataComponents.CUSTOM_DATA, bag, t -> t.putBoolean("holds", !stacks.get(0).isEmpty()));
        }
    }

    @Test
    @DisplayName("A container that can't be written keeps the item, and nothing is claimed")
    void readOnlyContainer() {
        IItemHandler readOnly = new IItemHandler() {
            @Override public int getSlots() { return 1; }
            @Override public ItemStack getStackInSlot(int slot) { return flagged(KEY); }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return stack; }
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) { return ItemStack.EMPTY; }
            @Override public int getSlotLimit(int slot) { return 64; }
            @Override public boolean isItemValid(int slot, ItemStack stack) { return false; }
        };
        ItemStack bag = new ItemStack(Items.LEATHER);
        assertTrue(HackRemovals.removeFrom(bag, ORDERS, COPY, s -> s.is(Items.LEATHER) ? readOnly : null).isEmpty());
    }

    @Test
    @DisplayName("Looking finds a loose, boxed or bundled ordered item, changes nothing, and nothing is left after the removal")
    void lookingFindsWithoutChanging() {
        for (ItemStack stack : List.of(flagged(KEY), box(new ItemStack(Items.DIRT), flagged(KEY)),
                bundle(flagged(KEY)), box(bundle(new ItemStack(Items.APPLE), flagged(KEY))))) {
            ItemStack before = stack.copy();
            assertTrue(looks(stack));
            assertTrue(ItemStack.matches(before, stack));
            assertEquals(1, remove(stack).size());
            assertFalse(looks(stack));
        }
    }

    @Test
    @DisplayName("Looking reaches into a backpack and leaves it as it was")
    void lookingInBackpack() {
        ItemStackHandler pack = new ItemStackHandler(1);
        pack.setStackInSlot(0, flagged(KEY));
        Function<ItemStack, IItemHandler> handlers = s -> s.is(Items.LEATHER) ? pack : null;
        assertTrue(HackRemovals.hasOrdered(new ItemStack(Items.LEATHER), ORDERS, COPY, handlers));
        assertFalse(pack.getStackInSlot(0).isEmpty());
    }

    @Test
    @DisplayName("Looking passes over other hacked, verified and plain items, and one with no copy to keep")
    void lookingPassesOthers() {
        ItemStack verified = flagged(KEY);
        HackVerified.mark(verified, 76);
        for (ItemStack s : List.of(flagged(OTHER), verified, new ItemStack(Items.DIAMOND_BOOTS), ItemStack.EMPTY)) {
            assertFalse(looks(s));
        }
        assertFalse(looks(box(flagged(OTHER), verified, new ItemStack(Items.APPLE))));
        assertFalse(HackRemovals.hasOrdered(flagged(KEY), ORDERS, s -> null, NO_HANDLER));
    }

    private static boolean looks(ItemStack stack) {
        return HackRemovals.hasOrdered(stack, ORDERS, COPY, NO_HANDLER);
    }

    @Test
    @DisplayName("Orders stand until replaced, forgotten or lapsed")
    void ordersStandAndLapse() {
        UUID id = UUID.randomUUID();
        HackRemovals.set(id, ORDERS, 1000);
        assertEquals(ORDERS, HackRemovals.standing(id, 999));
        assertTrue(HackRemovals.standing(id, 1000).isEmpty());
        HackRemovals.set(id, List.of(), 5000);
        assertTrue(HackRemovals.standing(id, 1).isEmpty(), "an empty answer ends them");
        HackRemovals.set(id, ORDERS, 5000);
        HackRemovals.forget(id);
        assertTrue(HackRemovals.standing(id, 1).isEmpty());
    }

    @Test
    @DisplayName("The relay's answer: good orders kept, bad ones and unflagged fingerprints skipped")
    void parse() {
        assertEquals(ORDERS, HackRemovals.parse("{\"outcomes\":[],\"removals\":[null,{\"incidentId\":0,\"fingerprint\":\"" + KEY
            + "\"},{\"incidentId\":5},{\"incidentId\":6,\"fingerprint\":\"" + KEY + "deadbeef\"},{\"incidentId\":76,\"fingerprint\":\""
            + KEY + "\"}]}"));
        assertTrue(HackRemovals.parse("{\"outcomes\":[]}").isEmpty(), "an older relay");
        assertTrue(HackRemovals.parse("").isEmpty());
    }

    @Test
    @DisplayName("An order says whether the one-hour rule made it, and its chat line never claims a review")
    void autoOrders() {
        List<Order> orders = HackRemovals.parse("{\"outcomes\":[],\"removals\":[{\"incidentId\":1,\"fingerprint\":\"" + KEY
            + "\"},{\"incidentId\":2,\"fingerprint\":\"" + OTHER + "\",\"auto\":true}]}");
        assertEquals(List.of(new Order(1, KEY, false), new Order(2, OTHER, true)), orders);
        assertEquals("chat.dungeontrain.hack_report.removed", orders.get(0).messageKey());
        assertEquals("chat.dungeontrain.hack_report.removed_unreported", orders.get(1).messageKey());
    }
}
