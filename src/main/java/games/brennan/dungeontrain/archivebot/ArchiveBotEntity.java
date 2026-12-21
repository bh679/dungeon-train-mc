package games.brennan.dungeontrain.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveBotBookEvents;
import games.brennan.dungeonperks.perks.registry.PerkItems;
import games.brennan.dungeontrain.archivebot.archive.ArchivePrintRequest;
import games.brennan.dungeontrain.archivebot.archive.ArchiveResetEvents;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.net.CloseArchivePacket;
import games.brennan.dungeontrain.net.OpenArchivePacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Archive Bot: a small robot that walks its carriage cataloguing bookshelves, lecterns, chests and
 * dropped items, and is the in-world door to the shared book archive. Never hostile, never despawns,
 * and only appears where an editor placed one (spawn egg).
 *
 * <h2>What a player can do</h2>
 * <ul>
 *   <li>Right-click empty-handed: it stops, faces them and opens its archive screen
 *       ({@link OpenArchivePacket}). It goes back to its rounds when they close the screen, walk more
 *       than {@link #READER_RANGE} blocks off, log out, or either of them dies.</li>
 *   <li>Right-click with a book: see {@link ArchiveBotBooks}. Accepted books are kept in its own
 *       inventory and dropped, marked as already filed, when it dies.</li>
 *   <li>Hit it: it runs from the attacker for a while, error face on.</li>
 * </ul>
 *
 * <p>Its synced {@link ArchiveBotState} drives the renderer's face and animations.</p>
 */
public class ArchiveBotEntity extends PathfinderMob {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final EntityDataAccessor<Byte> DATA_STATE =
        SynchedEntityData.defineId(ArchiveBotEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_HAT =
        SynchedEntityData.defineId(ArchiveBotEntity.class, EntityDataSerializers.BYTE);

    /** Saved hat id ({@link ArchiveBotHat#id()}, {@code none} included); stripped from editor-baked copies. */
    static final String HAT_TAG = "ArchiveBotHat";

    /** Saved inventory key; also stripped from editor-baked copies ({@link #stripBakedState}). */
    static final String BOOKS_TAG = "ArchiveBotBooks";
    /** Books it holds before the oldest is pushed out. */
    static final int MAX_BOOKS = 27;
    /** Blocks a reader may stand off before the bot lets them go. */
    static final double READER_RANGE = 6.0;
    /** How long it runs from an attacker. */
    static final int FLEE_TICKS = 10 * 20;
    /** How long the receiving and error faces hold after a hand-over. */
    static final int RECEIVE_TICKS = 40;
    static final int ERROR_TICKS = 40;
    /** How long it thinks over a finished scan, unless it moves first (about two loops of the face). */
    static final int THINK_TICKS = 60;
    /** Ticks the bot stands facing a player who offered it an item. */
    static final int FACE_TICKS = 60;
    /** Health a handed-over book restores: 2 hearts. */
    static final float BOOK_HEAL = 4f;
    /** Longest wait for the bot to turn before the archive opens anyway. */
    static final int OPEN_TURN_TICKS = 15;
    /** Degrees a tick the body turns toward a player it faces. */
    static final float TURN_DEGREES = 25f;
    /** How far ahead (blocks) the edge check looks, and the distance under which it no longer looks. */
    private static final double STEP_LOOKAHEAD = 0.7;
    private static final double STEP_CHECK_MIN_SQR = 0.2 * 0.2;
    /** One hand-over per player per this many ticks. */
    static final long HANDOVER_GAP_TICKS = 40;

    private final ArchiveBotMemory memory = new ArchiveBotMemory();
    private final List<ItemStack> books = new ArrayList<>();
    private final Map<UUID, Long> lastHandover = new HashMap<>();

    private boolean scanning;
    /** Ticks left of straight steering toward a point (no path, as on a moving carriage). */
    private int steerTicks;
    /** Ticks until {@link #walkTo} next asks the navigator for a path. */
    private int pathCooldown;
    private int receiveTicks;
    private int errorTicks;
    private int fleeTicks;
    /** Ticks left of thinking over the last scan; cleared the moment it moves or a player needs it. */
    private int thinkTicks;
    /** Who just offered the bot something, and how long it keeps facing them. */
    @Nullable
    private UUID giver;
    private int faceTicks;
    @Nullable
    private UUID fleeFrom;
    @Nullable
    private UUID reader;
    /** The player who clicked to open the archive: it opens once the bot has turned to face them. */
    @Nullable
    private UUID pendingOpen;
    private int pendingOpenTicks;
    /** Players who handed this bot something since they last opened it: their next opening shows a heart. */
    private final java.util.Set<UUID> giftedSinceOpen = new java.util.HashSet<>();
    /** Whether this bot's hat has been rolled or loaded; a bot rolls once in its life. */
    private boolean hatRolled;

    public ArchiveBotEntity(EntityType<? extends ArchiveBotEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
            .add(Attributes.MAX_HEALTH, 20.0)
            .add(Attributes.MOVEMENT_SPEED, 0.2);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_STATE, ArchiveBotState.IDLE.id());
        builder.define(DATA_HAT, ArchiveBotHat.NONE.byteId());
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new ArchiveBotGoals.Flee(this));
        goalSelector.addGoal(2, new ArchiveBotGoals.StayWithReader(this));
        goalSelector.addGoal(3, new ArchiveBotGoals.Scan(this));
        goalSelector.addGoal(4, new ArchiveBotGoals.Wander(this));
        goalSelector.addGoal(5, new LookAtPlayerGoal(this, Player.class, 6.0f));
        goalSelector.addGoal(6, new RandomLookAroundGoal(this));
    }

    // ---- state ----------------------------------------------------------------------------------

    /** What the bot is doing now, on either side. */
    public ArchiveBotState state() {
        return ArchiveBotState.byId(entityData.get(DATA_STATE));
    }

    private void setState(ArchiveBotState state) {
        ArchiveBotState was = state();
        if (was == state) return;
        entityData.set(DATA_STATE, state.id());
        LOGGER.debug("[DungeonTrain] ArchiveBot {} {}: {} -> {}", getId(), getName().getString(), was, state);
    }

    /** How many handed-over books the bot holds (dropped when it dies). */
    public int heldBookCount() {
        return books.size();
    }

    /** The state the timers and goals add up to, highest priority first. */
    private ArchiveBotState computeState() {
        if (errorTicks > 0 || fleeTicks > 0) return ArchiveBotState.ERROR;
        if (receiveTicks > 0) return ArchiveBotState.RECEIVING;
        if (reader != null) return ArchiveBotState.INTERACT;
        if (scanning) return ArchiveBotState.SCANNING;
        if (isWalking()) return ArchiveBotState.WALKING;
        if (thinkTicks > 0) return ArchiveBotState.THINKING;
        return ArchiveBotState.IDLE;
    }

    /**
     * Head for the world point {@code goal}; call every tick while walking. Asks the navigator for a
     * path once a second; when there is none (a moving carriage, where the world under the deck is
     * air) it steers straight at the point instead, which inside one carriage is a short, clear walk.
     */
    void walkTo(Vec3 goal, double speed) {
        if (!safeStepToward(goal)) {
            stopWalking();
            return;
        }
        if (pathCooldown <= 0) {
            pathCooldown = ArchiveBotGoals.REPATH_TICKS;
            if (getNavigation().moveTo(goal.x, goal.y, goal.z, speed)) {
                steerTicks = 0;
                return;
            }
            getNavigation().stop();
            steerTicks = ArchiveBotGoals.REPATH_TICKS;
        }
        if (steerTicks > 0) {
            steerTicks = Math.max(steerTicks, 2);
            getMoveControl().setWantedPosition(goal.x, goal.y, goal.z, speed);
        }
    }

    /**
     * On a carriage, is there floor of this carriage one step toward {@code goal}? Checked every tick
     * while walking, so the bot never walks off the train, out of an open end, or across onto the next
     * carriage: the cell ahead is read in this carriage's own frame, where anything past its edge is
     * air. A step up or down one block is fine. Off the train vanilla's own ledge rules apply.
     */
    private boolean safeStepToward(Vec3 goal) {
        if (!(level() instanceof ServerLevel level)) return true;
        ArchiveBotFrame frame = ArchiveBotFrame.of(this);
        if (!frame.onCarriage()) return true;
        Vec3 flat = new Vec3(goal.x - getX(), 0, goal.z - getZ());
        if (flat.lengthSqr() < STEP_CHECK_MIN_SQR) return true;
        Vec3 ahead = position().add(flat.normalize().scale(STEP_LOOKAHEAD));
        BlockPos cell = frame.blockAt(ahead.x, getY() + 0.01, ahead.z);
        // Anything solid in the cell (a step, carpet, slab), under it, or one further down counts as
        // floor; only a column of air means the edge.
        for (int dy = 1; dy >= -2; dy--) {
            BlockPos at = cell.offset(0, dy, 0);
            if (!ArchiveBotFrame.loaded(level, at)) return false;
            if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty()) return true;
        }
        return false;
    }

    /** Stop walking, path or steering. */
    void stopWalking() {
        getNavigation().stop();
        steerTicks = 0;
        pathCooldown = 0;
        getMoveControl().setWantedPosition(getX(), getY(), getZ(), 0);
    }

    ArchiveBotMemory memory() {
        return memory;
    }

    void setScanning(boolean scanning) {
        this.scanning = scanning;
    }

    boolean isFleeing() {
        return fleeTicks > 0;
    }

    /** Following a path or steering toward a point. */
    private boolean isWalking() {
        return !getNavigation().isDone() || steerTicks > 0;
    }

    /**
     * Think over a scan it just finished. Never holds the bot still: walking, running or a player
     * needing it ends the thinking at once ({@link #customServerAiStep}).
     */
    void startThinking() {
        thinkTicks = THINK_TICKS;
    }

    /** Busy with a player or running: the scan and wander goals stand aside. */
    boolean isBusy() {
        return fleeTicks > 0 || reader != null || receiveTicks > 0 || faceTicks > 0;
    }

    /** The player to stand still for and face: the reader, else whoever just offered an item. */
    @Nullable
    Player faceTarget() {
        Player r = reader();
        if (r != null) return r;
        if (giver == null || faceTicks <= 0 || !(level() instanceof ServerLevel level)) return null;
        return level.getServer().getPlayerList().getPlayer(giver);
    }

    /** Turn the whole body toward {@code target}, a step a tick, so the bot faces them, not just its head. */
    void turnToward(Entity target) {
        double dx = target.getX() - getX();
        double dz = target.getZ() - getZ();
        if (dx * dx + dz * dz < 1.0E-4) return;
        float yaw = ArchiveBotFacing.yawTo(dx, dz);
        float next = Mth.approachDegrees(yBodyRot, yaw, TURN_DEGREES);
        setYBodyRot(next);
        setYRot(next);
    }

    @Nullable
    LivingEntity fleeFrom() {
        if (fleeFrom == null || !(level() instanceof ServerLevel level)) return null;
        return level.getEntity(fleeFrom) instanceof LivingEntity living && living.isAlive() ? living : null;
    }

    @Nullable
    Player reader() {
        if (reader == null || !(level() instanceof ServerLevel level)) return null;
        return level.getServer().getPlayerList().getPlayer(reader);
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        memory.tick(level().getGameTime());
        if (receiveTicks > 0) receiveTicks--;
        if (steerTicks > 0) steerTicks--;
        if (pathCooldown > 0) pathCooldown--;
        if (errorTicks > 0) errorTicks--;
        if (faceTicks > 0 && (--faceTicks == 0)) giver = null;
        if (fleeTicks > 0 && (--fleeTicks == 0)) fleeFrom = null;
        checkReader();
        tryOpenPending();
        if (thinkTicks > 0) {
            thinkTicks--;
            if (isWalking() || scanning || isBusy() || errorTicks > 0) thinkTicks = 0;
        }
        setState(computeState());
    }

    // ---- the reader -----------------------------------------------------------------------------

    /** Let the reader go when they logged out, died, changed level or walked off. */
    private void checkReader() {
        if (reader == null) return;
        Player player = reader();
        if (player == null) {
            reader = null;
            return;
        }
        if (!player.isAlive() || player.level() != level()
                || player.distanceToSqr(this) > READER_RANGE * READER_RANGE) {
            releaseReader(true);
        }
    }

    /** Stop serving the reader; {@code tellClient} closes their screen. */
    private void releaseReader(boolean tellClient) {
        Player player = reader();
        reader = null;
        if (tellClient && player instanceof ServerPlayer sp) {
            PacketDistributor.sendToPlayer(sp, new CloseArchivePacket(getId()));
        }
    }

    /** The reader closed the screen ({@code ArchiveClosedPacket}). Ignored from anyone else. */
    public void readerClosed(ServerPlayer player) {
        if (player.getUUID().equals(reader)) reader = null;
    }

    // ---- interaction ----------------------------------------------------------------------------

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || player.isSpectator() || fleeTicks > 0) return InteractionResult.PASS;
        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty()) {
            if (!level().isClientSide && player instanceof ServerPlayer sp) requestOpen(sp);
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        if (!level().isClientSide) {
            giver = player.getUUID();
            faceTicks = FACE_TICKS;
        }
        // Any perk apple is an offer, never eaten here: plain Cosmic Apples pay towards a perk reset, the rest are refused.
        if (isPerkApple(held)) {
            if (level().isClientSide) return InteractionResult.SUCCESS;
            if (player instanceof ServerPlayer sp) takeApples(sp, held);
            return InteractionResult.CONSUME;
        }
        // Paper, ink, leather, plain books and Book and Quills pay towards a print or a perk reset. Only what
        // the player is asked for is taken; signed books always go the archive way and count there.
        if (!held.is(Items.WRITTEN_BOOK) && ArchivePrintRequest.isRequestable(held)) {
            if (level().isClientSide) return InteractionResult.SUCCESS;
            if (player instanceof ServerPlayer sp) {
                if (ArchiveBotBookEvents.wantsItems(sp, held)) {
                    takeItems(sp, held);
                    return InteractionResult.CONSUME;
                }
                if (!held.is(Items.WRITABLE_BOOK)) {
                    refuse();
                    return InteractionResult.CONSUME;
                }
            }
        }
        boolean bookish = held.is(Items.WRITABLE_BOOK) || held.is(Items.WRITTEN_BOOK);
        if (!bookish) return InteractionResult.PASS;
        if (!level().isClientSide && player instanceof ServerPlayer sp) handOver(sp, held);
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    private static boolean isPerkApple(ItemStack held) {
        return held.is(PerkItems.COSMIC_APPLE.get()) || held.is(PerkItems.CELESTIAL_BITE.get())
            || held.is(PerkItems.VIOLET_CORE.get());
    }

    /** Turn to face {@code player}, then open the archive for them ({@link #tryOpenPending}). */
    private void requestOpen(ServerPlayer player) {
        giver = player.getUUID();
        faceTicks = FACE_TICKS;
        pendingOpen = player.getUUID();
        pendingOpenTicks = OPEN_TURN_TICKS;
        getNavigation().stop();
        tryOpenPending();
    }

    /** Open the archive for the player who clicked once the bot faces them, or the turn has taken too long. */
    private void tryOpenPending() {
        if (pendingOpen == null || !(level() instanceof ServerLevel level)) return;
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(pendingOpen);
        if (player == null || !player.isAlive() || player.level() != level() || fleeTicks > 0
                || player.distanceToSqr(this) > READER_RANGE * READER_RANGE) {
            pendingOpen = null;
            return;
        }
        boolean faced = ArchiveBotFacing.facing(yBodyRot, player.getX() - getX(), player.getZ() - getZ(),
            ArchiveBotFacing.OPEN_TOLERANCE_DEGREES);
        if (faced || --pendingOpenTicks <= 0) {
            pendingOpen = null;
            openFor(player, true);
        }
    }

    /** Open the archive for {@code player}; {@code intro}: they opened it themselves, so it starts with the face. */
    private void openFor(ServerPlayer player, boolean intro) {
        if (reader != null && !player.getUUID().equals(reader)) releaseReader(true);
        reader = player.getUUID();
        getNavigation().stop();
        PacketDistributor.sendToPlayer(player, new OpenArchivePacket(getId(), intro, giftedSinceOpen.remove(player.getUUID())));
    }

    private void handOver(ServerPlayer player, ItemStack held) {
        if (!startHandover(player)) return;

        ArchiveBotBooks.Decision decision = ArchiveBotBooks.decide(ArchiveBotHandover.read(player, held));
        switch (decision) {
            case REFUSE_UNSIGNED -> refuse();
            // Not shared, but a perk reset can still ask for it: kept without uploading.
            case REFUSE_CANNOT_SHARE -> {
                if (ArchiveResetEvents.wants(player, held)) keep(player, held, false);
                else refuse();
            }
            case UPLOAD_AND_KEEP -> {
                ArchiveBotHandover.upload(player, held);
                keep(player, held, true);
            }
            case KEEP -> keep(player, held, false);
            case OPEN_ARCHIVE -> requestOpen(player);
        }
    }

    private void takeItems(ServerPlayer player, ItemStack held) {
        if (!startHandover(player)) return;
        if (ArchiveBotBookEvents.onRequestItems(player, this, held) > 0) received(player);
    }

    private void takeApples(ServerPlayer player, ItemStack held) {
        if (!startHandover(player)) return;
        if (held.is(PerkItems.COSMIC_APPLE.get()) && ArchiveBotBookEvents.onApples(player, this, held) > 0) received(player);
        else refuse();
    }

    /** Turn to {@code player} for a hand-over; false when their last one was only just now. */
    private boolean startHandover(ServerPlayer player) {
        long now = level().getGameTime();
        Long last = lastHandover.get(player.getUUID());
        if (last != null && now - last < HANDOVER_GAP_TICKS) return false;
        lastHandover.put(player.getUUID(), now);
        getLookControl().setLookAt(player, 30f, 30f);
        return true;
    }

    private void received(ServerPlayer player) {
        receiveTicks = RECEIVE_TICKS;
        giftedSinceOpen.add(player.getUUID());
        playSound(SoundEvents.NOTE_BLOCK_BIT.value(), 0.8f, 1.4f);
    }

    private void refuse() {
        errorTicks = ERROR_TICKS;
        playSound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.8f, 0.6f);
    }

    private void keep(ServerPlayer player, ItemStack held, boolean uploaded) {
        heal(BOOK_HEAL);
        boolean spent = onBookAccepted(player, held, uploaded);
        ItemStack book = held.split(1);
        // A book spent on a perk reset is gone: held, it would drop when the bot dies and could pay again.
        if (!spent) books.add(book);
        while (books.size() > MAX_BOOKS) books.remove(0);
        received(player);
        LOGGER.debug("[DungeonTrain] ArchiveBot: {} handed a book (uploaded={}), now holds {}",
            player.getName().getString(), uploaded, books.size());
    }

    /**
     * A book was accepted from {@code player} and is about to be taken. {@code book} is still the
     * stack in their hand. Seam for the archive UI, which classifies the book and records unlocks. Returns
     * true when the book paid towards a perk reset.
     */
    protected boolean onBookAccepted(ServerPlayer player, ItemStack book, boolean uploadedAsOwn) {
        // The archive stays closed: what the book unlocked is shown the next time the player opens it, and
        // a chime says something new is waiting. The stack is still whole here (it is split after this returns).
        ArchiveBotBookEvents.Received result = ArchiveBotBookEvents.onBookReceived(player, this, book, uploadedAsOwn);
        if (result.unlocked()) playSound(SoundEvents.NOTE_BLOCK_CHIME.value(), 0.8f, 1.2f);
        return result.paidReset();
    }

    /** True when {@code player} is the one this bot is serving (the archive screen is open for them). */
    public boolean isReader(ServerPlayer player) {
        return player.getUUID().equals(reader);
    }

    // ---- damage and death -----------------------------------------------------------------------

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide) {
            fleeTicks = FLEE_TICKS;
            pendingOpen = null;
            Entity attacker = source.getEntity();
            fleeFrom = attacker instanceof LivingEntity ? attacker.getUUID() : null;
            scanning = false;
            if (reader != null) releaseReader(true);
        }
        return hurt;
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
        if (books.isEmpty()) {
            spawnAtLocation(new ItemStack(Items.BOOK));
            return;
        }
        for (ItemStack book : books) {
            ItemStack drop = book.copy();
            games.brennan.dungeontrain.narrative.ArchivedBookTag.stamp(drop);
            spawnAtLocation(drop);
        }
        books.clear();
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide && reader != null) releaseReader(true);
        super.remove(reason);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    // ---- naming ---------------------------------------------------------------------------------

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (!level().isClientSide && !hasCustomName()) {
            UUID id = getUUID();
            setCustomName(rollName(RandomSource.create(id.getMostSignificantBits() ^ id.getLeastSignificantBits())));
            setCustomNameVisible(false);
        }
        if (!level().isClientSide && !hatRolled) {
            setHat(ArchiveBotHat.rollFor(getUUID()));
        }
    }

    /** The hat this bot wears, {@link ArchiveBotHat#NONE} for most. */
    public ArchiveBotHat hat() {
        return ArchiveBotHat.byByte(entityData.get(DATA_HAT));
    }

    private void setHat(ArchiveBotHat hat) {
        entityData.set(DATA_HAT, hat.byteId());
        hatRolled = true;
    }

    /** This bot's own name, rolled once from its UUID. */
    private static Component rollName(RandomSource random) {
        return ArchiveBotNames.roll(random);
    }

    // ---- saving ---------------------------------------------------------------------------------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (hatRolled) tag.putString(HAT_TAG, hat().id());
        if (books.isEmpty()) return;
        HolderLookup.Provider registries = registryAccess();
        ListTag list = new ListTag();
        for (ItemStack book : books) list.add(book.save(registries));
        tag.put(BOOKS_TAG, list);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains(HAT_TAG, Tag.TAG_STRING)) setHat(ArchiveBotHat.byId(tag.getString(HAT_TAG)));
        books.clear();
        HolderLookup.Provider registries = registryAccess();
        ListTag list = tag.getList(BOOKS_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && books.size() < MAX_BOOKS; i++) {
            ItemStack.parse(registries, list.getCompound(i)).ifPresent(books::add);
        }
    }

    /**
     * Clear what an editor-baked copy must not inherit: the placed bot's name (each copy rolls its
     * own), its hat (each copy rolls its own) and the books it was holding. Called by the carriage contents placer on every
     * {@code dungeontrain:archive_bot} it spawns from a template.
     */
    public static void stripBakedState(CompoundTag entityNbt) {
        entityNbt.remove("CustomName");
        entityNbt.remove("CustomNameVisible");
        entityNbt.remove(HAT_TAG);
        entityNbt.remove(BOOKS_TAG);
    }
}
