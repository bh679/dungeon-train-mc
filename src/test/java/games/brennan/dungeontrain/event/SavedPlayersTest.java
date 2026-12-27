package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.SaveBeforeUpload.FileState;
import games.brennan.dungeontrain.event.SavedPlayers.Saved;
import games.brennan.dungeontrain.event.SavedPlayers.Screen;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    void aScreenThatIsGoneMeansASave() {
        Screen gone = new Screen(new WeakReference<>(null), List.of(), ItemStack.EMPTY);
        assertFalse(gone.matches(closed()));
        assertFalse(closed().matches(gone));
        assertFalse(gone.matches(gone));
    }

    @Test
    void anotherScreenMeansASave() {
        assertFalse(closed().matches(new Screen(chest, List.of(), ItemStack.EMPTY)));
    }

    // ---- who left ----------------------------------------------------------------------------------

    /** A player with nothing but an id, by which the game compares them. */
    private static ServerPlayer online(int id) throws ReflectiveOperationException {
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        ServerPlayer player = (ServerPlayer) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(ServerPlayer.class);
        player.setId(id);
        return player;
    }

    private static Saved savedOn(AbstractContainerMenu menu) {
        return Saved.of(player(), new Screen(menu, List.of(), ItemStack.EMPTY), LEVEL);
    }

    private static void leavesLevel(ServerPlayer player) {
        SaveBeforeUpload.onLeaveLevel(new EntityLeaveLevelEvent(player, null));
    }

    /** The game's order at a logout: the event, one more save, and out of the level. */
    @Test
    void aLoggedOutPlayerIsForgottenAndSavedOnReturn() throws Exception {
        SavedPlayers players = SaveBeforeUpload.players();
        ServerPlayer leaver = online(101), other = online(102);
        players.remember(other, savedOn(own));
        players.remember(leaver, savedOn(own)); // the save after the logout event
        assertTrue(players.isKnown(leaver));
        leavesLevel(leaver);
        assertFalse(players.isKnown(leaver));
        assertTrue(players.isKnown(other));

        ServerPlayer back = online(103);
        assertFalse(players.isKnown(back));
        assertFalse(players.isCurrent(back));
        leavesLevel(other);
    }

    /** A respawned player has their old body's id, so the two are equal: what the old one saved must be gone. */
    @Test
    void aRespawnedPlayerIsNotTakenForTheirOldBody() throws Exception {
        SavedPlayers players = SaveBeforeUpload.players();
        ServerPlayer body = online(201);
        players.remember(body, savedOn(own));
        ServerPlayer respawned = online(201);
        assertTrue(players.isKnown(respawned));
        leavesLevel(body);
        assertFalse(players.isKnown(respawned));
        assertFalse(players.isCurrent(respawned));
    }

    /** Also without being told: a menu leads back to its player, and must not keep them here. */
    @Test
    void whatIsRememberedDoesNotKeepThePlayer() throws Exception {
        SavedPlayers players = new SavedPlayers();
        WeakReference<ServerPlayer> gone = rememberOneWhoLeft(players);
        for (int i = 0; i < 50 && gone.get() != null; i++) {
            System.gc();
            Thread.sleep(20);
        }
        assertNull(gone.get());
    }

    private static WeakReference<ServerPlayer> rememberOneWhoLeft(SavedPlayers players) throws Exception {
        ServerPlayer player = online(301);
        players.remember(player, savedOn(new OwnedMenu(player)));
        return new WeakReference<>(player);
    }

    private static final class OwnedMenu extends AbstractContainerMenu {
        private final Player owner;
        OwnedMenu(Player owner) {
            super(null, 0);
            this.owner = owner;
        }
        @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
        @Override public boolean stillValid(Player player) { return player == owner; }
    }
}
