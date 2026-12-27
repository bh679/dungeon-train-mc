package games.brennan.dungeontrain.tribute.stash;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.advancement.GlobalPlayerStats;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestMenu;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.registry.ModMenuTypes;
import games.brennan.dungeontrain.tribute.TributeChestMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The stash screen's container, shown on the way out of a finished run: the player's Dungeon Chest, with its own
 * slots, prices and emerald bank, next to the slots of other chests that hold something it could keep. Every slot
 * is the real one. On the player's first ever run the game's own clicks, drags and shift-clicks move the items;
 * after that the screen only shows them, and nothing moves in or out here ({@link #movesItems}).
 *
 * <p>It opens on a death screen too, so unlike other menus it stays open while the player is dead.</p>
 *
 * <p>What leaves the Tribute Chest is stored before the Dungeon Chest is, as both outlive the world: a crash
 * between the two can't leave an item in each.</p>
 */
public final class TributeStashMenu extends DungeonChestMenu {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TITLE = "container.dungeontrain.dungeon_chest";

    /** Where something taken out of the Dungeon Chest goes: what is carried or in the Ender Chest is lost. */
    private static final List<StashSources.Source> PUT_BACK_ORDER = List.of(StashSources.Source.TRIBUTE_CHEST,
        StashSources.Source.OTHER_CHESTS, StashSources.Source.ENDER_CHEST, StashSources.Source.ON_YOU);

    /** The slots outside the Dungeon Chest, by the chest each is in. */
    private final List<StashSources.Source> groups;
    private final int firstStash;
    /** The player's first ever run: only then do items move here. */
    private final boolean firstRun;
    /** Server side: the chests themselves. */
    private final StashSources sources;

    private TributeStashMenu(int id, Inventory inventory, DungeonChestStore.Chest kept, String profile,
                             StashSources sources, List<StashSources.Source> groups, boolean firstRun) {
        super(ModMenuTypes.TRIBUTE_STASH.get(), id, inventory, kept, profile);
        this.firstRun = firstRun;
        this.groups = List.copyOf(groups);
        this.sources = sources;
        this.firstStash = slots.size();
        SimpleContainer standIn = sources == null ? new SimpleContainer(groups.size()) : null;
        for (int i = 0; i < groups.size(); i++) {
            Container container = sources == null ? standIn : sources.items().get(i).container();
            addSlot(new StashSlot(container, sources == null ? i : sources.items().get(i).index(), groups.get(i), 0, 0));
        }
    }

    /** Client side: which chest each slot is in rides the open packet. */
    public static TributeStashMenu fromNetwork(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        List<StashSources.Source> groups = buf.readList(b -> b.readEnum(StashSources.Source.class));
        boolean firstRun = buf.readBoolean();
        return new TributeStashMenu(id, inventory, DungeonChestStore.Chest.empty(), null, null, groups, firstRun);
    }

    /**
     * Open the stash screen for {@code player} if there is anything to ask about. False when there isn't, and
     * nothing happens. Server thread only.
     */
    public static boolean offer(ServerPlayer player, StashOffer.Room room) {
        if (!PerksGate.isOn(player) || player.isSpectator()) return false;
        String profile = DungeonChestStore.profileKey(player);
        DungeonChestStore.Chest kept = DungeonChestStore.DEFAULT.tryLoad(player.getUUID(), profile, player.registryAccess());
        if (kept == null) return false; // its file can't be read right now: shown empty, it would be stored empty
        if (!kept.spill().isEmpty()) return false; // handed over as the chest itself is opened
        StashSources found = StashSources.find(player);
        StashSources shown = found.shownIn(room, kept.items());
        // Judged on everything found, not only what fits on the screen, so room chests never crowd out what is on you.
        List<StashSources.Source> foundIn = found.items().stream().map(StashSources.Item::source).toList();
        if (!StashOffer.shouldAsk(kept.items(), kept.emeralds(), foundIn, found.stacks())) {
            found.close(player);
            return false;
        }
        List<StashSources.Source> groups = shown.items().stream().map(StashSources.Item::source).toList();
        boolean firstRun = StashOffer.isFirstEverRun(GlobalPlayerStats.totalGames(player.getUUID()), player.isDeadOrDying());
        player.openMenu(new SimpleMenuProvider(
            (id, inventory, p) -> new TributeStashMenu(id, inventory, kept, profile, shown, groups, firstRun),
            Component.translatable(TITLE)), buf -> {
                buf.writeCollection(groups, (b, g) -> b.writeEnum(g));
                buf.writeBoolean(firstRun);
            });
        LOGGER.info("[DungeonTrain] stash screen: {} is leaving with {} item(s) the Dungeon Chest could keep",
            player.getName().getString(), shown.items().size());
        return true;
    }

    /** Only on the player's first ever run: after that this screen shows the items and moves none. */
    @Override
    public boolean movesItems() {
        return firstRun;
    }

    /** The chests with slots here, as {@link StashSources.Source} ordinals, one per slot in slot order. */
    public List<Integer> groupOfEachSlot() {
        return groups.stream().map(Enum::ordinal).toList();
    }

    /** Client side: put stash slot {@code i} at ({@code x}, {@code y}); a slot's place is fixed, so it is a new one. */
    public void placeStashSlot(int i, int x, int y) {
        StashSlot old = (StashSlot) slots.get(firstStash + i);
        StashSlot moved = new StashSlot(old.container, old.getContainerSlot(), old.source, x, y);
        moved.index = old.index;
        slots.set(firstStash + i, moved);
    }

    /** Whether {@code slot} is one of those outside the Dungeon Chest. */
    public static boolean isStashSlot(Slot slot) {
        return slot instanceof StashSlot;
    }

    /** Shift-click out of the Dungeon Chest: into the chests beside it. From those there is nowhere else to go. */
    @Override
    protected void moveOutOf(int index, ItemStack stack) {
        if (index < firstStash) moveBeside(stack);
    }

    /** Into the chests beside, those that outlast the run first. */
    private void moveBeside(ItemStack stack) {
        for (StashSources.Source source : PUT_BACK_ORDER) {
            int from = groups.indexOf(source), to = groups.lastIndexOf(source) + 1;
            if (from >= 0 && !stack.isEmpty()) moveItemStackTo(stack, firstStash + from, firstStash + to, false);
        }
    }

    /** The hotbar isn't on this screen, and what is dropped here is gone with the world. */
    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (!firstRun) return;
        if (clickType == ClickType.SWAP || clickType == ClickType.THROW || slotId == SLOT_CLICKED_OUTSIDE
                && clickType != ClickType.QUICK_CRAFT) return;
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public boolean stillValid(Player player) {
        return sameProfile(player);
    }

    @Override
    protected void stageChanges(ServerPlayer player, boolean keepHeld) {
        super.stageChanges(player, keepHeld);
        storeTribute(player);
    }

    /**
     * Store the Tribute Chest if this screen changed it. Things move both ways between it and the Dungeon
     * Chest, and the Dungeon Chest is only staged here, so what left the Dungeon Chest leaves its file first:
     * whichever chest gives is on disk before the one that takes, and a crash between the two can't leave an
     * item in both. On a visit its record does that job ({@code DungeonChestCommit}). Answers whether the
     * Tribute Chest was stored.
     */
    private boolean storeTribute(ServerPlayer player) {
        TributeChestMenu tribute = sources.tribute();
        if (tribute == null || !tribute.changed()) return false;
        boolean visiting = TributeRoomVisitSessions.isVisiting(player.getUUID());
        return givingFirst(visiting,
            () -> DungeonChestStore.DEFAULT.flushRemovals(player.getUUID(), player.registryAccess()),
            tribute::storeIfChanged);
    }

    /** The Tribute Chest waits while the Dungeon Chest's file still holds what left it. Pure ordering seam. */
    static boolean givingFirst(boolean visiting, BooleanSupplier dungeonRemovals, BooleanSupplier tribute) {
        if (!visiting && !dungeonRemovals.getAsBoolean()) return false;
        return tribute.getAsBoolean();
    }

    @Override
    public void removed(Player player) {
        if (player instanceof ServerPlayer serverPlayer && sources != null) {
            putBackHeld();
            // Whatever moved between the other chests alone is saved too. Staged first, so the Dungeon Chest's
            // removals are known before the Tribute Chest is written.
            super.stageChanges(serverPlayer, false);
            boolean tributeChanged = storeTribute(serverPlayer);
            super.removed(player);
            if (tributeChanged && !serverPlayer.hasDisconnected()) MarketSave.now(serverPlayer);
            sources.close(serverPlayer);
            return;
        }
        super.removed(player);
    }

    /** Closed with something on the cursor: back in a chest, as a dead player would drop it. */
    private void putBackHeld() {
        ItemStack held = getCarried().copy();
        if (held.isEmpty()) return;
        moveBeside(held);
        if (!held.isEmpty()) moveIntoChest(held);
        setCarried(held);
    }

    /** One slot of a chest outside the Dungeon Chest. */
    private static final class StashSlot extends Slot {
        private final StashSources.Source source;

        StashSlot(Container container, int index, StashSources.Source source, int x, int y) {
            super(container, index, x, y);
            this.source = source;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            if (container instanceof Inventory && getContainerSlot() >= Inventory.INVENTORY_SIZE
                    && getContainerSlot() < Inventory.INVENTORY_SIZE + DungeonChestSlots.ARMOUR_COUNT) {
                // Worn: boots first, where the Dungeon Chest has the helmet first.
                int armour = DungeonChestSlots.ARMOUR_COUNT - 1 - (getContainerSlot() - Inventory.INVENTORY_SIZE);
                return stack.isEmpty() || DungeonChestSlots.wornIn(stack, DungeonChestSlots.equipmentSlot(armour));
            }
            return !(container instanceof ShulkerBoxBlockEntity) || stack.getItem().canFitInsideContainerItems();
        }
    }
}
