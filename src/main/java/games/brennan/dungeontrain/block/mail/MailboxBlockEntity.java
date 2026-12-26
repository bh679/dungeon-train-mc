package games.brennan.dungeontrain.block.mail;

import games.brennan.dungeontrain.mail.MailboxDelivery;
import games.brennan.dungeontrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.UUID;

/**
 * The mailbox's block entity. It holds no letters (the {@link games.brennan.dungeontrain.mail.MailSource}
 * does): only whose mailbox it is, the carriage block it stands in place of, the last two press times (to
 * spot a triple press), whether a burst is running, whether its bell is still to ring, and whether redstone was already on. On the server it
 * puts its block back every {@link #CHECK_TICKS} once no online player's spot points at it, so one left by
 * a crash or in a reloaded carriage never stays behind.
 */
public class MailboxBlockEntity extends BlockEntity {

    static final int CHECK_TICKS = 40;
    private static final String OWNER = "owner";
    private static final String OWNER_NAME = "owner_name";
    private static final String REPLACED = "replaced";

    private UUID owner;
    private String ownerName = "";
    private long olderPress = Long.MIN_VALUE;
    private long lastPress = Long.MIN_VALUE;
    private boolean burst;
    private boolean bellDue;
    private BlockState replaced = Blocks.AIR.defaultBlockState();
    private boolean powered;

    public MailboxBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.MAILBOX.get(), pos, state);
    }

    public void setOwner(ServerPlayer player) {
        this.owner = player.getUUID();
        this.ownerName = player.getGameProfile().getName();
        setChanged();
    }

    public UUID owner() {
        return owner;
    }

    public String ownerName() {
        return ownerName;
    }

    public boolean isOwner(ServerPlayer player) {
        return owner != null && owner.equals(player.getUUID());
    }

    /**
     * Record a press at {@code now} (milliseconds, {@code Util.getMillis}); true when it is the third of three in quick succession. A triple
     * starts the count again, so a fourth quick press is not another triple.
     */
    public boolean press(long now) {
        boolean triple = games.brennan.dungeontrain.mail.MailboxRules.isTriplePress(olderPress, lastPress, now);
        olderPress = triple ? Long.MIN_VALUE : lastPress;
        lastPress = triple ? Long.MIN_VALUE : now;
        return triple;
    }

    public boolean burst() {
        return burst;
    }

    public void setBurst(boolean on) {
        burst = on;
    }

    /** Mail came and the owner has not been in this carriage since: the bell is still to ring. Not saved. */
    public boolean bellDue() {
        return bellDue;
    }

    public void setBellDue(boolean due) {
        bellDue = due;
    }

    /** The carriage block the mailbox took the place of: what goes back when it goes. */
    public BlockState replaced() {
        return replaced;
    }

    public void setReplaced(BlockState state) {
        replaced = state == null ? Blocks.AIR.defaultBlockState() : state;
        setChanged();
    }

    public boolean powered() {
        return powered;
    }

    public void setPowered(boolean on) {
        powered = on;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, MailboxBlockEntity be) {
        if (!(level instanceof ServerLevel server) || (level.getGameTime() + pos.hashCode()) % CHECK_TICKS != 0) return;
        ServerPlayer player = be.owner == null ? null : server.getServer().getPlayerList().getPlayer(be.owner);
        if (player != null && MailboxDelivery.owns(player, server, pos)) return;
        level.setBlock(pos, be.replaced, Block.UPDATE_ALL);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (owner != null) tag.putUUID(OWNER, owner);
        tag.putString(OWNER_NAME, ownerName);
        tag.put(REPLACED, NbtUtils.writeBlockState(replaced));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        owner = tag.hasUUID(OWNER) ? tag.getUUID(OWNER) : null;
        ownerName = tag.getString(OWNER_NAME);
        replaced = tag.contains(REPLACED)
            ? NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK), tag.getCompound(REPLACED))
            : Blocks.AIR.defaultBlockState();
    }
}
