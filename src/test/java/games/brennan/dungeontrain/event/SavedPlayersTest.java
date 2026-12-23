package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.SaveBeforeUpload.FileState;
import games.brennan.dungeontrain.event.SavedPlayers.Saved;
import games.brennan.dungeontrain.event.SavedPlayers.Screen;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who may go without a save before an upload: only those whose file holds just what they hold. */
class SavedPlayersTest {

    private static final FileState LEVEL = new FileState(FileTime.fromMillis(1), "a", 5);

    private static AbstractContainerMenu own;
    private static AbstractContainerMenu chest;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        own = new Menu();
        chest = new Menu();
    }

    private static final class Menu extends AbstractContainerMenu {
        Menu() { super(null, 0); }
        @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
        @Override public boolean stillValid(Player player) { return true; }
    }

    // ---- a player ----------------------------------------------------------------------------------

    private static CompoundTag item(String id, int count) {
        CompoundTag item = new CompoundTag();
        item.putString("id", id);
        item.putInt("count", count);
        return item;
    }

    private static CompoundTag player() {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("Pos", 1);
        tag.putFloat("Health", 20);
        ListTag inventory = new ListTag();
        inventory.add(item("minecraft:diamond", 3));
        tag.put("Inventory", inventory);
        tag.put("EnderItems", new ListTag());
        CompoundTag attached = new CompoundTag();
        attached.putInt("dungeontrain:player_run_state", 1);
        attached.putInt("dungeontrain:market", 1);
        tag.put(SavedPlayers.ATTACHMENTS, attached);
        return tag;
    }

    private static Screen closed() {
        return new Screen(own, List.of(), ItemStack.EMPTY);
    }

    private static boolean holdsAfter(Consumer<CompoundTag> change) {
        CompoundTag live = player();
        Saved saved = Saved.of(live, closed(), LEVEL);
        change.accept(live);
        return SavedPlayers.holds(saved, false, closed(), () -> live, level -> true);
    }

    // ---- may be skipped ----------------------------------------------------------------------------

    @Test
    void anAutosavedPlayerIsNotSavedAgain() {
        assertTrue(holdsAfter(live -> {}));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Pos", "Motion", "Rotation", "Health", "foodLevel", "active_effects"})
    void whatHoldsNoItemMayChange(String key) {
        assertTrue(holdsAfter(live -> live.putInt(key, 7)));
    }

    @Test
    void theRunsCountersMayChange() {
        assertTrue(holdsAfter(live -> live.getCompound(SavedPlayers.ATTACHMENTS).putInt("dungeontrain:player_run_state", 2)));
    }

    // ---- must be saved -----------------------------------------------------------------------------

    @Test
    void anItemPutInTheBuildMeansASave() {
        assertFalse(holdsAfter(live -> live.getList("Inventory", 10).clear()));
    }

    @Test
    void aSmallerStackMeansASave() {
        assertFalse(holdsAfter(live -> live.getList("Inventory", 10).getCompound(0).putInt("count", 2)));
    }

    /** They threw it to somebody else, who put it in the build: their own file would still hold it. */
    @Test
    void theOneWhoGaveTheItemAwayIsSavedToo() {
        CompoundTag giver = player(), builder = player();
        Saved giverSaved = Saved.of(giver, closed(), LEVEL), builderSaved = Saved.of(builder, closed(), LEVEL);
        giver.getList("Inventory", 10).clear(); // passed on, and through the builder's hands into the build
        assertFalse(SavedPlayers.holds(giverSaved, false, closed(), () -> giver, level -> true));
        assertTrue(SavedPlayers.holds(builderSaved, false, closed(), () -> builder, level -> true));
    }

    @Test
    void anEnderChestChangeMeansASave() {
        assertFalse(holdsAfter(live -> live.getList("EnderItems", 10).add(item("minecraft:diamond", 1))));
    }

    @Test
    void whatIsNotKnownMeansASave() {
        assertFalse(holdsAfter(live -> live.putInt("another_mods_bag", 1)));
        assertFalse(holdsAfter(live -> live.remove("EnderItems")));
        assertFalse(holdsAfter(live -> live.getCompound(SavedPlayers.ATTACHMENTS).putInt("curios:inventory", 1)));
        assertFalse(holdsAfter(live -> live.getCompound(SavedPlayers.ATTACHMENTS).putInt("dungeontrain:market", 2)));
    }

    @Test
    void aPlayerNeverSavedMeansASave() {
        assertFalse(SavedPlayers.holds(null, false, closed(), SavedPlayersTest::player, level -> true));
    }

    @Test
    void aDungeonChestWaitingMeansASave() {
        Saved saved = Saved.of(player(), closed(), LEVEL);
        assertFalse(SavedPlayers.holds(saved, true, closed(), SavedPlayersTest::player, level -> true));
    }

    @Test
    void anOwnerWhoseLevelWasNotWrittenIsSaved() {
        Saved saved = Saved.of(player(), closed(), LEVEL);
        assertFalse(SavedPlayers.holds(saved, false, closed(), SavedPlayersTest::player,
            before -> SaveBeforeUpload.written(before, LEVEL)));
        assertTrue(SavedPlayers.holds(saved, false, closed(), SavedPlayersTest::player,
            before -> SaveBeforeUpload.written(before, new FileState(FileTime.fromMillis(2), "b", 5))));
    }

    // ---- an open screen ----------------------------------------------------------------------------

    @Test
    void anOpenChestLeftAloneMayBeSkipped() {
        ItemStack inside = new ItemStack(Items.DIAMOND, 5);
        assertTrue(new Screen(chest, List.of(inside), ItemStack.EMPTY).copy()
            .matches(new Screen(chest, List.of(inside), ItemStack.EMPTY)));
    }

    @Test
    void whatWasTakenFromAnOpenChestMeansASave() {
        ItemStack inside = new ItemStack(Items.DIAMOND, 5);
        Screen open = new Screen(chest, List.of(inside), ItemStack.EMPTY);
        Screen saved = open.copy();
        inside.shrink(1);
        assertFalse(saved.matches(open));
        assertFalse(new Screen(chest, List.of(), ItemStack.EMPTY)
            .matches(new Screen(chest, List.of(), new ItemStack(Items.DIAMOND))));
    }

    @Test
    void anotherScreenMeansASave() {
        assertFalse(closed().matches(new Screen(chest, List.of(), ItemStack.EMPTY)));
    }
}
