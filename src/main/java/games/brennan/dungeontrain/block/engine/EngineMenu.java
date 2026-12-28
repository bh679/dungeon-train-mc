package games.brennan.dungeontrain.block.engine;

import games.brennan.dungeontrain.registry.ModMenuTypes;
import games.brennan.dungeontrain.train.engine.DriftEngine;
import games.brennan.ediblebackpacks.menu.BackpackSlotAppender;
import games.brennan.ediblebackpacks.menu.WorkstationQuickMove;
import games.brennan.ediblebackpacks.mixin.AbstractContainerMenuAccessor;
import games.brennan.dungeontrain.train.visits.LogbookEntry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * The Drifting Engine Block screen's container: the input slot over the player inventory, plus the
 * banked coal and the whole carriage's coal (every engine in it) synced as menu data, so the gauge and
 * the "more worlds" line read them without a packet of their own. The input takes coal or charcoal only, up to what the banked coal leaves of
 * {@link DriftEngine#MAX_COAL}, and gives it back on request. The screen draws the faded coal an empty input shows.
 * Edible Backpacks' slots come last, as at a furnace; it draws their panels on any menu that has them.
 *
 * <p>The drifting carriage the engine stands in rides the open-screen packet ({@link #writeExtra} /
 * {@link #fromNetwork}): whether there is one, and its name id; then who placed the engine, and whether
 * that is the player opening it; then the carriage's Logbook. Read once, when the screen opens.</p>
 */
public class EngineMenu extends AbstractContainerMenu {

    /**
     * How far the two lines under the title (the carriage id, then who placed the engine) push everything
     * below them down the screen. Both are always reserved, so the layout never shifts.
     */
    public static final int CARRIAGE_LINE_H = 20;
    /** The longest player name the screen shows: Minecraft's own limit. */
    public static final int MAX_NAME_LENGTH = 16;
    /** Where the coal slot sits on the screen texture. */
    public static final int COAL_X = 13, COAL_Y = 20 + CARRIAGE_LINE_H;
    /** Slot numbers: the coal slot, then the player's 27 + 9 ({@code [INV_START, INV_END)}), then the backpack. */
    static final int COAL = 0, INV_START = 1, INV_END = 37;

    private final Container engine;
    private final ContainerData data;
    private final boolean inCarriage;
    private final String carriageId;
    private final String placedBy;
    private final boolean placedByYou;
    private final List<LogbookEntry> logbook;

    /** Client side: rebuilt from {@link #writeExtra}'s data, with a stand-in container filled by the slot sync. */
    public static EngineMenu fromNetwork(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        boolean inCarriage = buf.readBoolean();
        String carriageId = buf.readUtf(64);
        String placedBy = buf.readUtf(MAX_NAME_LENGTH);
        boolean placedByYou = buf.readBoolean();
        List<LogbookEntry> logbook = LogbookEntry.readAll(buf);
        return new EngineMenu(id, inventory, new SimpleContainer(1), new SimpleContainerData(2), inCarriage, carriageId,
                placedBy, placedByYou, logbook);
    }

    /**
     * The open-screen data {@link #fromNetwork} reads: whether the engine is in a drifting carriage, its name
     * id, who placed the engine ({@code ""} when unknown) and whether that is the player opening it, and who has
     * been aboard, oldest first.
     */
    public static void writeExtra(RegistryFriendlyByteBuf buf, boolean inCarriage, String carriageId,
                                  String placedBy, boolean placedByYou, List<LogbookEntry> logbook) {
        buf.writeBoolean(inCarriage);
        buf.writeUtf(carriageId == null ? "" : carriageId, 64);
        String name = clampName(placedBy);
        buf.writeUtf(name, MAX_NAME_LENGTH);
        buf.writeBoolean(placedByYou && !name.isEmpty());
        LogbookEntry.writeAll(buf, logbook);
    }

    /**
     * A placer name as the screen may show it: a Minecraft player name (letters, digits, underscore, at
     * most {@value #MAX_NAME_LENGTH}), or {@code ""}. The name reaches this world in a blob another world
     * wrote, so anything else is dropped rather than shown.
     */
    public static String clampName(String name) {
        if (name == null || name.isEmpty() || name.length() > MAX_NAME_LENGTH) return "";
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
            if (!ok) return "";
        }
        return name;
    }

    public EngineMenu(int id, Inventory inventory, Container engine, ContainerData data,
                      boolean inCarriage, String carriageId, String placedBy, boolean placedByYou,
                      List<LogbookEntry> logbook) {
        super(ModMenuTypes.ENGINE_BLOCK.get(), id);
        checkContainerSize(engine, 1);
        checkContainerDataCount(data, 2);
        this.engine = engine;
        this.data = data;
        this.inCarriage = inCarriage;
        this.carriageId = carriageId == null ? "" : carriageId;
        this.placedBy = clampName(placedBy);
        this.placedByYou = placedByYou && !this.placedBy.isEmpty();
        this.logbook = List.copyOf(logbook);
        engine.startOpen(inventory.player);
        addSlot(new Slot(engine, 0, COAL_X, COAL_Y) {
            // A full engine (banked coal at the cap) takes nothing: without the room check, a shift-click
            // "moves" 0 coal, reports success, and vanilla's quick-move loop spins forever.
            @Override public boolean mayPlace(ItemStack stack) {
                return EngineBlockEntity.isFuel(stack) && getMaxStackSize() > 0;
            }
            @Override public int getMaxStackSize() { return Math.max(0, DriftEngine.MAX_COAL - banked()); }
            @Override public int getMaxStackSize(ItemStack stack) { return getMaxStackSize(); }
        });
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, 84 + CARRIAGE_LINE_H + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col, 8 + col * 18, 142 + CARRIAGE_LINE_H));
        BackpackSlotAppender.append((AbstractContainerMenuAccessor) this, inventory.player);
        addDataSlots(data);
    }

    /** Whether this screen is open on {@code engine}. Server side: the client's stand-in container never matches. */
    public boolean isFor(Container engine) {
        return this.engine == engine;
    }

    /** True when the engine stands in a drifting carriage (or dimensional room); its fuel only matters then. */
    public boolean inCarriage() {
        return inCarriage;
    }

    /** The drifting carriage's name id, {@code ""} when it has none or there is no carriage. */
    public String carriageId() {
        return carriageId;
    }

    /** Who placed the engine, {@code ""} when unknown. */
    public String placedBy() {
        return placedBy;
    }

    /** Whether the player looking at the screen is the one who placed the engine. */
    public boolean placedByYou() {
        return placedByYou;
    }

    /** Who has been aboard the carriage, oldest first. Client side: the server's own menu carries none. */
    public List<LogbookEntry> logbook() {
        return logbook;
    }

    /** Every way a player moves coal by hand comes through here, so this is where their visit gets the credit. */
    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (player instanceof ServerPlayer feeder) {
            EngineFuelTracker.asFeeder(feeder, () -> super.clicked(slotId, button, clickType, player));
        } else {
            super.clicked(slotId, button, clickType, player);
        }
    }

    /** Coal the engine arrived with, as last synced: shown, never taken out. */
    public int banked() {
        return data.get(0);
    }

    /** Coal put in during this world: the input slot. */
    public int input() {
        ItemStack stack = slots.get(0).getItem();
        return EngineBlockEntity.isFuel(stack) ? stack.getCount() : 0;
    }

    /** This engine's fuel: banked plus input. */
    public int coal() {
        return banked() + input();
    }

    /**
     * Coal in every engine of this carriage together, as last synced: the worlds it can still reach. Never
     * less than this engine's own, which the slot shows a tick before the sync catches up.
     */
    public int carriageCoal() {
        return Math.max(data.get(1), coal());
    }

    /**
     * Coal goes into the engine from the inventory or the backpack, and what the engine has no room for stays
     * where it was. Everything else moves as at a furnace: the backpack into the inventory, and whatever the
     * inventory can't take into the backpack.
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        // Empty ends vanilla's quick-move loop, which would otherwise come back and move the rest elsewhere.
        if (index != COAL && fuelEngine(slot)) return ItemStack.EMPTY;
        ItemStack moved = index == COAL
                ? takeCoal(slot)
                : WorkstationQuickMove.fromBackpack(slots, this::moveItemStackTo, index, INV_START, INV_END, null);
        if (moved != null && !moved.isEmpty()) return moved;
        ItemStack overflow = WorkstationQuickMove.overflowIntoBackpack(slots, this::moveItemStackTo, index, -1, INV_END);
        return overflow == null ? ItemStack.EMPTY : overflow;
    }

    /** Puts what fits of {@code slot}'s coal into the engine; whether any went in. */
    private boolean fuelEngine(Slot slot) {
        ItemStack stack = slot.getItem();
        if (!EngineBlockEntity.isFuel(stack)) return false;
        int before = stack.getCount();
        moveItemStackTo(stack, COAL, COAL + 1, false);
        if (stack.getCount() == before) return false;
        settle(slot, stack);
        return true;
    }

    /** Takes the engine's coal back into the inventory; what was there, or empty when nothing moved. */
    private ItemStack takeCoal(Slot slot) {
        ItemStack stack = slot.getItem();
        ItemStack before = stack.copy();
        moveItemStackTo(stack, INV_START, INV_END, true);
        // Nothing actually moved: say so, or vanilla's quick-move loop calls us again forever.
        if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        settle(slot, stack);
        return before;
    }

    private static void settle(Slot slot, ItemStack left) {
        if (left.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        return engine.stillValid(player);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        engine.stopOpen(player);
    }
}
