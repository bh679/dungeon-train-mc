package games.brennan.dungeontrain.trader.broker;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.monster.Evoker;
import net.minecraft.world.entity.monster.Illusioner;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.monster.Vindicator;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * A Riding Trader (consignment broker). Every one is a different person ({@link BrokerIdentity}: name,
 * coat, browse seed) with access to the same shared trade pool, of which they show {@link BrokerBrowse#LIMIT}.
 *
 * <p>Built on the wandering trader so they keep its model, sounds and crossed-arms pose. Like one, they
 * can be hurt and killed, and run from zombies and illagers and when hurt; otherwise they stay put (no
 * wandering, no despawn, no invisibility potion). They sell nothing of their own, cannot be leashed, and
 * hold nothing anyone can lose: listings, offers and escrow live in the shared pool, keyed by player.</p>
 *
 * <p>They wear an Edible Backpack on their back and swing it to the front while someone is trading
 * with them ({@link PackSwing}): the server keeps how long it stays open, each client eases the swing.</p>
 */
public class BrokerEntity extends WanderingTrader {

    private static final EntityDataAccessor<Integer> DATA_NAME =
        SynchedEntityData.defineId(BrokerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_COAT =
        SynchedEntityData.defineId(BrokerEntity.class, EntityDataSerializers.INT);
    /** Ticks the pack stays at the front; 0 swings it back. */
    private static final EntityDataAccessor<Integer> DATA_PACK_OPEN =
        SynchedEntityData.defineId(BrokerEntity.class, EntityDataSerializers.INT);
    /** Ticks left of the pack's "news" hop, for everyone watching. */
    private static final EntityDataAccessor<Integer> DATA_EXCITED =
        SynchedEntityData.defineId(BrokerEntity.class, EntityDataSerializers.INT);

    private static final String TAG = "DungeonTrainBroker";
    /** Ticks between changes of what they hold in their crossed arms. */
    private static final int IDLE_ITEM_TICKS = 400;
    /** How long the pack hops after a news cue. */
    public static final int EXCITED_TICKS = 60;
    /** How long a right-click holds the pack at the front when no trade screen is open. */
    public static final int TALK_PACK_TICKS = 100;
    /** Stays open until {@link #closePack} (the trade screen closing). */
    public static final int PACK_OPEN_UNTIL_CLOSED = Integer.MAX_VALUE;

    /** Client only: swing progress this tick and last tick, 0 = back, 1 = front. */
    private float packSwing;
    private float packSwingO;

    private long browseSeed;
    private boolean rolled;
    /** Server: the player whose waiting item they hold up, or null (then they turn over their idle items). */
    @Nullable
    private UUID heldFor;

    public BrokerEntity(EntityType<? extends WanderingTrader> type, Level level) {
        super(type, level);
        setDespawnDelay(0);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            setDropChance(slot, 0f);
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_NAME, 0);
        builder.define(DATA_COAT, 0);
        builder.define(DATA_PACK_OPEN, 0);
        builder.define(DATA_EXCITED, 0);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        // Runs from the same threats as a wandering trader, and panics when hurt. Otherwise he stays put.
        goalSelector.addGoal(1, new AvoidEntityGoal<>(this, Zombie.class, 8.0f, 0.5, 0.5));
        goalSelector.addGoal(1, new AvoidEntityGoal<>(this, Evoker.class, 12.0f, 0.5, 0.5));
        goalSelector.addGoal(1, new AvoidEntityGoal<>(this, Vindicator.class, 8.0f, 0.5, 0.5));
        goalSelector.addGoal(1, new AvoidEntityGoal<>(this, Vex.class, 8.0f, 0.5, 0.5));
        goalSelector.addGoal(1, new AvoidEntityGoal<>(this, Pillager.class, 15.0f, 0.5, 0.5));
        goalSelector.addGoal(1, new AvoidEntityGoal<>(this, Illusioner.class, 12.0f, 0.5, 0.5));
        goalSelector.addGoal(1, new AvoidEntityGoal<>(this, Zoglin.class, 10.0f, 0.5, 0.5));
        goalSelector.addGoal(1, new PanicGoal(this, 0.5));
        goalSelector.addGoal(2, new LookAtPlayerGoal(this, Player.class, 8.0f));
        goalSelector.addGoal(3, new RandomLookAroundGoal(this));
    }

    // ---- identity ----

    /** Sets who this broker is. Called once by the carriage spawn path, before they join the level. */
    public void applyIdentity(BrokerIdentity identity) {
        entityData.set(DATA_NAME, identity.nameIndex());
        entityData.set(DATA_COAT, identity.coat());
        browseSeed = identity.browseSeed();
        rolled = true;
    }

    public BrokerIdentity identity() {
        return new BrokerIdentity(entityData.get(DATA_NAME), entityData.get(DATA_COAT), browseSeed);
    }

    public String brokerName() {
        return identity().name();
    }

    /** Seed for {@link BrokerBrowse#pick}: which of the shared listings this broker shows. Server only. */
    public long browseSeed() {
        return browseSeed;
    }

    public BrokerIdentity.Coat coat() {
        return BrokerIdentity.Coat.byIndex(entityData.get(DATA_COAT));
    }

    public int excitedTicks() {
        return entityData.get(DATA_EXCITED);
    }

    /** Makes the pack hop on their back, seen by everyone nearby. */
    public void excite() {
        entityData.set(DATA_EXCITED, EXCITED_TICKS);
    }

    // ---- the Edible Backpack ----

    /** Swings the pack to the front for {@code ticks} ({@link #PACK_OPEN_UNTIL_CLOSED} to hold it). */
    public void openPack(int ticks) {
        entityData.set(DATA_PACK_OPEN, Math.max(entityData.get(DATA_PACK_OPEN), Math.max(0, ticks)));
    }

    /** Swings the pack back onto their back. */
    public void closePack() {
        entityData.set(DATA_PACK_OPEN, 0);
    }

    public boolean isPackOpen() {
        return entityData.get(DATA_PACK_OPEN) > 0;
    }

    /** Client: eased-in swing progress for this frame, 0 = on the back, 1 = at the front. */
    public float packSwing(float partialTick) {
        return packSwingO + (packSwing - packSwingO) * partialTick;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            packSwingO = packSwing;
            packSwing = PackSwing.step(packSwing, isPackOpen());
        }
    }

    /** Always their own name: name tags are refused ({@link BrokerEvents}). */
    @Override
    public Component getName() {
        return Component.literal(brokerName());
    }

    @Override
    public boolean shouldShowName() {
        return true;
    }

    // ---- behaviour ----

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide) return;
        if (!rolled) applyIdentity(BrokerIdentity.fromUuid(getUUID()));
        int excited = entityData.get(DATA_EXCITED);
        if (excited > 0) entityData.set(DATA_EXCITED, excited - 1);
        int open = entityData.get(DATA_PACK_OPEN);
        if (open > 0 && open != PACK_OPEN_UNTIL_CLOSED) entityData.set(DATA_PACK_OPEN, open - 1);
        if (heldFor == null && (tickCount + getId()) % IDLE_ITEM_TICKS == 0) cycleIdleItem();
    }

    // ---- holding up what's waiting ----

    /**
     * Server: hold up {@code stack} (a display copy, never dropped: drop chances are 0) for {@code player},
     * the item waiting for them at the market. Replaces the idle book and emerald until {@link #release}.
     */
    public void holdFor(UUID player, ItemStack stack) {
        if (stack.isEmpty()) {
            release();
            return;
        }
        heldFor = player;
        if (!ItemStack.isSameItemSameComponents(getMainHandItem(), stack) || getMainHandItem().getCount() != stack.getCount()) {
            setItemSlot(EquipmentSlot.MAINHAND, stack.copy());
        }
    }

    /** Server: stop holding up anyone's item; the idle book and emerald come back. Safe to call any time. */
    public void release() {
        if (heldFor == null) return;
        heldFor = null;
        setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
    }

    /** Server: whose waiting item they hold up, or null. */
    @Nullable
    public UUID heldFor() {
        return heldFor;
    }

    /** Book and quill, an emerald, nothing: what they turn over in their crossed arms. */
    private void cycleIdleItem() {
        ItemStack held = getMainHandItem();
        ItemStack next;
        if (held.isEmpty()) next = new ItemStack(Items.WRITABLE_BOOK);
        else if (held.is(Items.WRITABLE_BOOK)) next = new ItemStack(Items.EMERALD);
        else next = ItemStack.EMPTY;
        setItemSlot(EquipmentSlot.MAINHAND, next);
    }

    @Override
    protected void updateTrades() {
        // A broker sells nothing of their own; the shared pool is shown by the consignment screen.
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer) {
            playSound(SoundEvents.BUNDLE_DROP_CONTENTS, 0.8f, 1.1f);
            if (!ConsignmentScreens.open(serverPlayer, this)) {
                openPack(TALK_PACK_TICKS);
            }
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    public void thunderHit(ServerLevel level, LightningBolt lightning) {
        // Lightning leaves them as they are.
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    /** Older and deeper than a wandering trader. */
    @Override
    public float getVoicePitch() {
        return super.getVoicePitch() * 0.85f;
    }

    // ---- save ----

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        CompoundTag own = new CompoundTag();
        own.putInt("name", entityData.get(DATA_NAME));
        own.putInt("coat", entityData.get(DATA_COAT));
        own.putLong("browseSeed", browseSeed);
        own.putBoolean("rolled", rolled);
        tag.put(TAG, own);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setDespawnDelay(0);
        if (!tag.contains(TAG)) return;
        CompoundTag own = tag.getCompound(TAG);
        if (!own.getBoolean("rolled")) return;
        applyIdentity(new BrokerIdentity(own.getInt("name"), own.getInt("coat"), own.getLong("browseSeed")));
    }
}
