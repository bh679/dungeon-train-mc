package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What a room being put back leaves out, on tags as the game writes them. */
final class TributeRestoreItemsTest {

    private static CompoundTag tag(String snbt) {
        try {
            return TagParser.parseTag(snbt);
        } catch (Exception e) {
            throw new IllegalArgumentException(snbt, e);
        }
    }

    /** A room of one block holding {@code blockEntity}, and {@code entities}. */
    private static CompoundTag room(String blockEntity, String... entities) {
        return tag("{v:2,cells:[{p:[0,0,0],s:{Name:\"minecraft:chest\"},b:" + blockEntity + "}],ents:[" + String.join(",", entities) + "]}");
    }

    private static CompoundTag chest(String... items) {
        return room("{id:\"minecraft:chest\",Items:[" + String.join(",", items) + "]}");
    }

    private static String slot(int slot, String stack) {
        return "{Slot:" + slot + "b," + stack + "}";
    }

    private static Tag has(String... stacks) {
        return tag("{Items:[" + String.join(",", Arrays.stream(stacks).map(s -> "{" + s + "}").toList()) + "]}");
    }

    private static void check(CompoundTag expected, int leftOut, CompoundTag room, Tag... holdings) {
        CompoundTag before = room.copy();
        TributeRestoreItems.Result got = TributeRestoreItems.leaveOut(room, List.of(holdings));
        assertEquals(expected, got.snapshot());
        assertEquals(leftOut, got.leftOut());
        assertEquals(before, room, "the copy itself is not changed");
    }

    private static final String DIAMONDS = "id:\"minecraft:diamond\",count:";
    private static final String SWORD = "id:\"minecraft:diamond_sword\",count:1,components:{\"minecraft:enchantments\":{levels:{\"minecraft:sharpness\":5}}";

    private static String box(String contents) {
        return "id:\"minecraft:shulker_box\",count:1" + (contents.isEmpty() ? "" : ",components:{\"minecraft:container\":[" + contents + "]}");
    }

    private static String in(int slot, String stack) {
        return "{slot:" + slot + ",item:{" + stack + "}}";
    }

    @Test
    @DisplayName("nothing held: the room comes back whole")
    void nothingHeld() {
        CompoundTag room = chest(slot(0, DIAMONDS + 64));
        check(room, 0, room, new CompoundTag(), has("id:\"minecraft:dirt\",count:64"));
    }

    @Test
    @DisplayName("count for count, across stacks and chests")
    void countForCount() {
        check(chest(slot(1, DIAMONDS + 24)), 40, chest(slot(1, DIAMONDS + 64)), has(DIAMONDS + 30), has(DIAMONDS + 10));
        check(chest(slot(0, DIAMONDS + 28)), 100, chest(slot(0, DIAMONDS + 64), slot(5, DIAMONDS + 64)), has(DIAMONDS + 100));
        check(chest(), 64, chest(slot(0, DIAMONDS + 64)), has(DIAMONDS + 99));
    }

    @Test
    @DisplayName("gear matches however worn, and not once enchanted differently")
    void gear() {
        String worn = SWORD + ",\"minecraft:damage\":300,\"minecraft:repair_cost\":3}";
        check(chest(), 1, chest(slot(0, SWORD + "}")), has(worn));
        String other = SWORD.replace(":5}", ":4}") + "}";
        CompoundTag room = chest(slot(0, SWORD + "}"));
        check(room, 0, room, has(other));
    }

    @Test
    @DisplayName("a box emptied into a chest matches, item by item and box by box")
    void boxesByContents() {
        String full = box(in(0, DIAMONDS + 64) + "," + in(1, SWORD + "}"));
        check(chest(), 66, chest(slot(0, full)), has(DIAMONDS + 64, SWORD + "}", box("")));
        check(chest(slot(0, box(in(1, SWORD + "}")))), 64, chest(slot(0, full)), has(DIAMONDS + 64, box("")));
        check(chest(slot(0, box(""))), 65, chest(slot(0, full)), has(DIAMONDS + 64, SWORD + "}"));
        check(chest(), 66, chest(slot(0, full)), has(full));
    }

    @Test
    @DisplayName("loose in the room, held in a box: the same item")
    void heldInABox() {
        check(chest(), 64, chest(slot(0, DIAMONDS + 64)), has(box(in(3, DIAMONDS + 64))));
    }

    @Test
    @DisplayName("a bundle, a lectern, a frame and a stand give up their item and stay")
    void otherHolders() {
        String bundle = "id:\"minecraft:bundle\",count:1";
        check(chest(slot(0, bundle)), 5, chest(slot(0, bundle + ",components:{\"minecraft:bundle_contents\":[{" + DIAMONDS + "5}]}")), has(DIAMONDS + 5));
        String book = "id:\"minecraft:writable_book\",count:1";
        check(room("{id:\"minecraft:lectern\",Page:0}"), 1, room("{id:\"minecraft:lectern\",Page:0,Book:{" + book + "}}"), has(book));
        check(room("{id:\"minecraft:chest\"}", "{p:[1d],e:{id:\"minecraft:item_frame\"}}"), 1,
            room("{id:\"minecraft:chest\"}", "{p:[1d],e:{id:\"minecraft:item_frame\",Item:{" + DIAMONDS + "1}}}"), has(DIAMONDS + 1));
        String boots = "id:\"minecraft:iron_boots\",count:1", hat = "id:\"minecraft:iron_helmet\",count:1";
        check(room("{id:\"minecraft:chest\"}", "{e:{id:\"minecraft:armor_stand\",ArmorItems:[{},{},{},{" + hat + "}]}}"), 1,
            room("{id:\"minecraft:chest\"}", "{e:{id:\"minecraft:armor_stand\",ArmorItems:[{" + boots + "},{},{},{" + hat + "}]}}"), has(boots));
    }

    @Test
    @DisplayName("what a villager trades is not theirs, and blocks are never touched")
    void notItems() {
        CompoundTag room = room("{id:\"minecraft:chest\"}",
            "{e:{id:\"minecraft:villager\",Offers:{Recipes:[{buy:{" + DIAMONDS + "1},sell:{" + DIAMONDS + "2}}]}}}");
        check(room, 0, room, has(DIAMONDS + 64, "id:\"minecraft:chest\",count:64"));
    }

    @Test
    @DisplayName("holdings are read from every shape a chest is saved in")
    void holdingShapes() {
        CompoundTag room = chest(slot(0, DIAMONDS + 10));
        check(chest(slot(0, DIAMONDS + 1)), 9, room, tag("{inventory:[{Slot:3b," + DIAMONDS + "4}],backpack:{Items:[{" + DIAMONDS + "3}]}}"),
            tag("{x:[{Slot:1b," + DIAMONDS + "2}]}").getList("x", Tag.TAG_COMPOUND), new ListTag());
    }
}
