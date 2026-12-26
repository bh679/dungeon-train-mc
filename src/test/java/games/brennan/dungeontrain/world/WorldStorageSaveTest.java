package games.brennan.dungeontrain.world;

import games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu;
import games.brennan.dungeontrain.trader.consign.ConsignmentMenu;
import games.brennan.dungeontrain.tribute.TributeChestMenu;
import games.brennan.dungeontrain.tribute.stash.TributeStashMenu;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which blocks a player used are remembered, and which chunks are written for them. */
class WorldStorageSaveTest {

    private static final BlockPos POS = new BlockPos(8, 64, 8);
    private static final Set<GlobalPos> HERE = Set.of(GlobalPos.of(Level.OVERWORLD, POS));
    private static final GlobalPos CHEST = GlobalPos.of(Level.OVERWORLD, POS);
    private static final UUID PLAYER = UUID.randomUUID();

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void forget() {
        WorldStorageSave.onServerStopped(null);
    }

    @Test
    void aBlockInsideAChunkNeedsOnlyThatChunk() {
        assertEquals(Set.of(new ChunkPos(0, 0)),
            WorldStorageSave.chunksOf(List.of(new BlockPos(8, 64, 8), new BlockPos(3, 70, 9))));
    }

    @Test
    void atAnEdgeADoubleChestsOtherHalfIsCovered() {
        assertEquals(Set.of(new ChunkPos(0, 0), new ChunkPos(1, 0)),
            WorldStorageSave.chunksOf(List.of(new BlockPos(15, 64, 8))));
    }

    /** On purpose: the block and its item must reach disk together. */
    @Test
    void plainBlocksAreRemembered() throws Exception {
        for (Block block : List.of(Blocks.STONE, Blocks.OAK_PLANKS, Blocks.EMERALD_BLOCK, Blocks.NETHERITE_BLOCK)) {
            assertEquals(HERE, broken(block), "broken " + block);
            assertEquals(HERE, placed(block), "placed " + block);
        }
    }

    @Test
    void storageBlocksAreRemembered() throws Exception {
        for (Block block : List.of(Blocks.CHEST, Blocks.BARREL, Blocks.SHULKER_BOX, Blocks.HOPPER)) {
            assertEquals(HERE, broken(block), "broken " + block);
            assertEquals(HERE, placed(block), "placed " + block);
        }
    }

    // ---- open screens ----------------------------------------------------------------------------

    /** Its screen can still change it, with no click to mark it again. */
    @Test
    void aBlockWhoseScreenIsOpenIsWrittenAgainWhenItsChunkChanged() {
        AbstractContainerMenu screen = menu();
        openOn(CHEST, screen);
        save(Map.of(PLAYER, screen), Set.of());
        assertEquals(Set.of(), WorldStorageSave.tracked(), "the click is written once");

        assertEquals(Set.of(CHEST), due(Map.of(PLAYER, screen), Set.of(CHEST)), "an item was taken");
        save(Map.of(PLAYER, screen), Set.of(CHEST));
        assertEquals(Set.of(CHEST), due(Map.of(PLAYER, screen), Set.of(CHEST)), "and another");
    }

    /** The cost this was written to remove: a save for every click on another chest. */
    @Test
    void aBlockWhoseScreenIsOpenIsLeftAloneWhileNothingInItChanged() {
        AbstractContainerMenu screen = menu();
        openOn(CHEST, screen);
        save(Map.of(PLAYER, screen), Set.of());

        for (int save = 0; save < 3; save++) assertEquals(Set.of(), due(Map.of(PLAYER, screen), Set.of()), "save " + save);
    }

    /** The game's own saver took the chunk: it looks clean, and may not be on disk yet. */
    @Test
    void aChunkWriteQueuedElsewhereIsStillWaitedFor() {
        AbstractContainerMenu screen = menu();
        openOn(CHEST, screen);
        save(Map.of(PLAYER, screen), Set.of());

        WorldStorageSave.SCREENS.chunkQueued(Level.OVERWORLD, new ChunkPos(POS));
        assertEquals(Set.of(CHEST), due(Map.of(PLAYER, screen), Set.of()), "queued, not waited for");
        save(Map.of(PLAYER, screen), Set.of());
        assertEquals(Set.of(), due(Map.of(PLAYER, screen), Set.of()), "waited for");
    }

    @Test
    void aChunkWriteQueuedSomewhereElseIsNothingToWaitFor() {
        AbstractContainerMenu screen = menu();
        openOn(CHEST, screen);
        save(Map.of(PLAYER, screen), Set.of());

        WorldStorageSave.SCREENS.chunkQueued(Level.OVERWORLD, new ChunkPos(40, 40));
        WorldStorageSave.SCREENS.chunkQueued(Level.NETHER, new ChunkPos(POS));
        assertEquals(Set.of(), due(Map.of(PLAYER, screen), Set.of()));
    }

    /** A double chest's other half may be over the chunk edge. */
    @Test
    void aQueuedWriteOfTheNeighbouringChunkCountsAtAnEdge() {
        GlobalPos edge = GlobalPos.of(Level.OVERWORLD, new BlockPos(15, 64, 8));
        AbstractContainerMenu screen = menu();
        WorldStorageSave.clicked(PLAYER, edge);
        WorldStorageSave.opened(PLAYER, screen, false);
        save(Map.of(PLAYER, screen), Set.of());

        WorldStorageSave.SCREENS.chunkQueued(Level.OVERWORLD, new ChunkPos(1, 0));
        assertEquals(Set.of(edge), due(Map.of(PLAYER, screen), Set.of()));
    }

    @Test
    void closingTheScreenWritesItsBlockOnceMoreAndStopsWatchingIt() {
        AbstractContainerMenu screen = menu();
        openOn(CHEST, screen);
        save(Map.of(PLAYER, screen), Set.of());

        WorldStorageSave.closed(PLAYER);
        assertEquals(Set.of(CHEST), WorldStorageSave.tracked(), "closed");
        assertEquals(Set.of(), WorldStorageSave.watched(PLAYER));
        save(Map.of(), Set.of(CHEST));
        assertEquals(Set.of(), due(Map.of(), Set.of(CHEST)), "changed later by something else: not this player's");
    }

    @Test
    void leavingWritesTheBlockOnceMoreAndForgetsThePlayer() throws Exception {
        AbstractContainerMenu screen = menu();
        openOn(CHEST, screen);
        save(Map.of(PLAYER, screen), Set.of());

        ServerPlayer leaving = shell(ServerPlayer.class);
        Field id = Entity.class.getDeclaredField("uuid");
        id.setAccessible(true);
        id.set(leaving, PLAYER);
        WorldStorageSave.onLogout(new PlayerEvent.PlayerLoggedOutEvent(leaving));

        assertEquals(Set.of(CHEST), WorldStorageSave.tracked());
        assertEquals(Set.of(), WorldStorageSave.watched(PLAYER));
    }

    @Test
    void aStoppedServerForgetsEverything() {
        openOn(CHEST, menu());
        WorldStorageSave.onServerStopped(null);

        assertEquals(Set.of(), WorldStorageSave.tracked());
        assertEquals(Set.of(), WorldStorageSave.watched(PLAYER));
        assertTrue(WorldStorageSave.SCREENS.isEmpty());
    }

    /** However long the block took to answer: a lagging server, or a screen opened from afar. */
    @Test
    void aScreenThatOpensLongAfterTheClickIsStillWatched() {
        WorldStorageSave.clicked(PLAYER, CHEST);
        save(Map.of(), Set.of());
        AbstractContainerMenu screen = menu(new SimpleContainer(27));
        WorldStorageSave.opened(PLAYER, screen, false);
        save(Map.of(PLAYER, screen), Set.of());

        assertEquals(Set.of(CHEST), WorldStorageSave.watched(PLAYER));
        assertEquals(Set.of(CHEST), due(Map.of(PLAYER, screen), Set.of(CHEST)), "an item was taken");
        save(Map.of(PLAYER, screen), Set.of(CHEST));
        assertEquals(Set.of(CHEST), due(Map.of(PLAYER, screen), Set.of(CHEST)), "and another");
        assertEquals(Set.of(), due(Map.of(PLAYER, screen), Set.of()), "nothing taken, nothing written");
    }

    /** Two chests clicked in one tick: the first screen closes to make room for the second. */
    @Test
    void aScreenThatReplacesAnotherIsWatched() {
        GlobalPos next = GlobalPos.of(Level.OVERWORLD, new BlockPos(40, 64, 8));
        openOn(CHEST, menu());
        WorldStorageSave.clicked(PLAYER, next);
        WorldStorageSave.closed(PLAYER);
        AbstractContainerMenu second = menu();
        WorldStorageSave.opened(PLAYER, second, false);
        assertEquals(Set.of(CHEST, next), WorldStorageSave.tracked());
        save(Map.of(PLAYER, second), Set.of());

        assertEquals(Set.of(next), WorldStorageSave.watched(PLAYER));
        assertEquals(Set.of(next), due(Map.of(PLAYER, second), Set.of(CHEST, next)));
    }

    /** A machine's second page: its first screen closes, the second opens, with one click for both. */
    @Test
    void aSecondScreenOfTheSameBlockIsWatched() {
        openOn(CHEST, menu());
        WorldStorageSave.closed(PLAYER);
        WorldStorageSave.opened(PLAYER, menu(), false);
        assertEquals(Set.of(CHEST), WorldStorageSave.watched(PLAYER));
    }

    @Test
    void aScreenOverABlocksOwnSlotsIsWatchedWithNoClick() throws Exception {
        AbstractContainerMenu screen = menu(shell(Inventory.class), chestAt(POS));
        WorldStorageSave.opened(PLAYER, screen, false);
        assertEquals(Set.of(CHEST), WorldStorageSave.watched(PLAYER));
        assertEquals(Set.of(CHEST), due(Map.of(PLAYER, screen), Set.of(CHEST)));
    }

    /** Its slots say which block it is, so an older click elsewhere is no part of it. */
    @Test
    void aScreenOverABlocksOwnSlotsLeavesAnOldClickAlone() throws Exception {
        WorldStorageSave.clicked(PLAYER, GlobalPos.of(Level.OVERWORLD, new BlockPos(40, 64, 8)));
        WorldStorageSave.opened(PLAYER, menu(chestAt(POS)), false);
        assertEquals(Set.of(CHEST), WorldStorageSave.watched(PLAYER));
    }

    @Test
    void bothHalvesOfADoubleChestAreWatched() throws Exception {
        BlockPos other = POS.east();
        WorldStorageSave.opened(PLAYER, menu(new CompoundContainer(chestAt(POS), chestAt(other))), false);
        assertEquals(Set.of(CHEST, GlobalPos.of(Level.OVERWORLD, other)), WorldStorageSave.watched(PLAYER));
    }

    @Test
    void aSlotInSomethingUnknownBringsTheLastClickAlong() throws Exception {
        GlobalPos clicked = GlobalPos.of(Level.OVERWORLD, new BlockPos(40, 64, 8));
        WorldStorageSave.clicked(PLAYER, clicked);
        WorldStorageSave.opened(PLAYER, menu(chestAt(POS), new SimpleContainer(9)), false);
        assertEquals(Set.of(CHEST, clicked), WorldStorageSave.watched(PLAYER));
    }

    @Test
    void whoLeavesIsForgottenClickAndAll() {
        WorldStorageSave.clicked(PLAYER, CHEST);
        assertEquals(Set.of(CHEST), WorldStorageSave.SCREENS.left(PLAYER));
        WorldStorageSave.opened(PLAYER, menu(), false);
        assertEquals(Set.of(), WorldStorageSave.watched(PLAYER));
    }

    /** It may have had a screen all the same, so it goes along once. */
    @Test
    void aClickNoScreenAnsweredIsWrittenOnceAtTheNextClose() {
        WorldStorageSave.clicked(PLAYER, CHEST);
        save(Map.of(), Set.of());

        WorldStorageSave.closed(PLAYER);
        assertEquals(Set.of(CHEST), WorldStorageSave.tracked(), "first close");
        save(Map.of(), Set.of());
        WorldStorageSave.closed(PLAYER);
        assertEquals(Set.of(), WorldStorageSave.tracked(), "second close");
    }

    /** The block of a kept chest holds nothing: the click is written once and that is all. */
    @Test
    void aKeptChestsScreenIsNotTiedToItsBlock() {
        WorldStorageSave.clicked(PLAYER, CHEST);
        AbstractContainerMenu kept = menu();
        WorldStorageSave.opened(PLAYER, kept, true);
        save(Map.of(PLAYER, kept), Set.of());

        assertEquals(Set.of(), WorldStorageSave.watched(PLAYER));
        assertEquals(Set.of(), due(Map.of(PLAYER, kept), Set.of(CHEST)));
        WorldStorageSave.closed(PLAYER);
        assertEquals(Set.of(), WorldStorageSave.tracked(), "nor at its close");
    }

    /** No close was heard, yet another screen is up (or the player is gone): written once, then dropped. */
    @Test
    void aTieWhoseScreenWentWithoutAWordIsDueOnceAndDropped() {
        openOn(CHEST, menu());
        save(Map.of(PLAYER, menu()), Set.of());

        assertEquals(Set.of(), WorldStorageSave.watched(PLAYER));
        assertEquals(Set.of(), due(Map.of(), Set.of(CHEST)));
    }

    @Test
    void onlyTheChangedBlockOfTwoOpenScreensIsDue() {
        UUID second = UUID.randomUUID();
        GlobalPos theirs = GlobalPos.of(Level.OVERWORLD, new BlockPos(40, 64, 8));
        AbstractContainerMenu one = menu(), two = menu();
        openOn(CHEST, one);
        WorldStorageSave.clicked(second, theirs);
        WorldStorageSave.opened(second, two, false);
        Map<UUID, AbstractContainerMenu> showing = Map.of(PLAYER, one, second, two);
        save(showing, Set.of());

        assertEquals(Set.of(theirs), due(showing, Set.of(theirs)));
    }

    @Test
    void whichScreensKeepTheirItemsOutsideTheWorld() throws Exception {
        SimpleContainer inventory = new SimpleContainer(36), chest = new SimpleContainer(27), backpack = new SimpleContainer(9);
        PlayerEnderChestContainer ender = new PlayerEnderChestContainer();

        assertTrue(WorldStorageSave.keepsItemsElsewhere(shell(DungeonChestMenu.class), ender), "Dungeon Chest");
        assertTrue(WorldStorageSave.keepsItemsElsewhere(shell(TributeStashMenu.class), ender), "stash");
        assertTrue(WorldStorageSave.keepsItemsElsewhere(shell(TributeChestMenu.class), ender), "Tribute Chest");
        assertTrue(WorldStorageSave.keepsItemsElsewhere(shell(MerchantMenu.class), ender), "villager");
        assertTrue(WorldStorageSave.keepsItemsElsewhere(shell(ConsignmentMenu.class), ender), "broker");
        assertTrue(WorldStorageSave.keepsItemsElsewhere(menu(ender, inventory), ender), "Ender Chest");
        assertTrue(WorldStorageSave.keepsItemsElsewhere(menu(ender, inventory, backpack), ender), "Ender Chest, with a mod's slots");
        assertFalse(WorldStorageSave.keepsItemsElsewhere(menu(chest, inventory), ender), "a chest");
        assertFalse(WorldStorageSave.keepsItemsElsewhere(menu(chest, inventory, backpack), ender), "a chest, with a mod's slots");
        assertFalse(WorldStorageSave.keepsItemsElsewhere(menu(), ender), "a screen with no slots");
    }

    private static void openOn(GlobalPos pos, AbstractContainerMenu screen) {
        WorldStorageSave.clicked(PLAYER, pos);
        WorldStorageSave.opened(PLAYER, screen, false);
    }

    private static Set<GlobalPos> due(Map<UUID, AbstractContainerMenu> showing, Set<GlobalPos> changed) {
        return WorldStorageSave.due(showing::get, changed::contains);
    }

    /** A save that went through, as {@code now} runs it. */
    private static void save(Map<UUID, AbstractContainerMenu> showing, Set<GlobalPos> changed) {
        WorldStorageSave.written(due(showing, changed));
    }

    private static ChestBlockEntity chestAt(BlockPos pos) throws Exception {
        ChestBlockEntity chest = new ChestBlockEntity(pos, Blocks.CHEST.defaultBlockState());
        chest.setLevel(OneBlockLevel.make(Blocks.CHEST));
        return chest;
    }

    /** A screen with one slot of each of {@code containers}. */
    private static AbstractContainerMenu menu(Container... containers) {
        return new AbstractContainerMenu(null, 0) {
            {
                for (Container container : containers) addSlot(new Slot(container, 0, 0, 0));
            }

            @Override
            public ItemStack quickMoveStack(Player player, int index) {
                return ItemStack.EMPTY;
            }

            @Override
            public boolean stillValid(Player player) {
                return true;
            }
        };
    }

    @Test
    void onlyAChunkThatHadSomethingToWriteCanFail() {
        assertTrue(WorldStorageSave.failed(true, false), "had changes, not written");
        assertFalse(WorldStorageSave.failed(false, false), "nothing to write");
        assertFalse(WorldStorageSave.failed(true, true), "written");
    }

    /** As the game does it: the break event comes before the block goes. */
    private static Set<GlobalPos> broken(Block block) throws Exception {
        WorldStorageSave.onServerStopped(null);
        OneBlockLevel level = OneBlockLevel.make(block);
        WorldStorageSave.onBroken(new BlockEvent.BreakEvent(level, POS, level.state, shell(ServerPlayer.class)));
        return WorldStorageSave.tracked();
    }

    /** As the game does it: the snapshot is of what was there, the event comes once the block is. */
    private static Set<GlobalPos> placed(Block block) throws Exception {
        WorldStorageSave.onServerStopped(null);
        OneBlockLevel level = OneBlockLevel.make(Blocks.AIR);
        BlockSnapshot before = BlockSnapshot.create(Level.OVERWORLD, level, POS);
        level.set(block);
        WorldStorageSave.onPlaced(new BlockEvent.EntityPlaceEvent(before, Blocks.STONE.defaultBlockState(), shell(ServerPlayer.class)));
        return WorldStorageSave.tracked();
    }

    private static <T> T shell(Class<T> type) throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return type.cast(((sun.misc.Unsafe) f.get(null)).allocateInstance(type));
    }

    /** A server level that is one block, made without running a constructor. */
    private static final class OneBlockLevel extends ServerLevel {
        private BlockState state;
        private BlockEntity entity;

        private OneBlockLevel() {
            super(null, null, null, null, null, null, null, false, 0L, null, false, null);
        }

        static OneBlockLevel make(Block block) throws Exception {
            OneBlockLevel level = shell(OneBlockLevel.class);
            Field dimension = Level.class.getDeclaredField("dimension");
            dimension.setAccessible(true);
            dimension.set(level, Level.OVERWORLD);
            level.set(block);
            return level;
        }

        void set(Block block) {
            state = block.defaultBlockState();
            entity = block instanceof EntityBlock maker ? maker.newBlockEntity(POS, state) : null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return state;
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return entity;
        }
    }
}
