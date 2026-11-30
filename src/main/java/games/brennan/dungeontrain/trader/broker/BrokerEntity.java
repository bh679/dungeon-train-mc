package games.brennan.dungeontrain.trader.broker;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * A consignment broker. Every broker is a different person ({@link BrokerIdentity}: name, coat, parrot,
 * browse seed) with access to the same shared trade pool, of which they show {@link BrokerBrowse#LIMIT}.
 *
 * <p>Built on the wandering trader so they keep its model, sounds and crossed-arms pose, but they stay
 * put (no wandering, no despawn, no invisibility potion), sells nothing of their own, cannot be hurt
 * except by {@code /kill} or the void, cannot be leashed, and holds nothing anyone can lose: listings,
 * offers and escrow live in the shared pool, keyed by player.</p>
 */
public class BrokerEntity extends WanderingTrader {

    private static final EntityDataAccessor<Integer> DATA_NAME =
        SynchedEntityData.defineId(BrokerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_COAT =
        SynchedEntityData.defineId(BrokerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_PARROT =
        SynchedEntityData.defineId(BrokerEntity.class, EntityDataSerializers.INT);
    /** Ticks left of the parrot's "news" bob, for everyone watching. */
    private static final EntityDataAccessor<Integer> DATA_EXCITED =
        SynchedEntityData.defineId(BrokerEntity.class, EntityDataSerializers.INT);

    private static final String TAG = "DungeonTrainBroker";
    /** Ticks between changes of what they hold in their crossed arms. */
    private static final int IDLE_ITEM_TICKS = 400;
    /** Ticks between "I keep accounts, not grudges" lines to one attacker. */
    private static final int HIT_LINE_COOLDOWN = 100;
    /** How long the parrot bobs after a news cue. */
    public static final int EXCITED_TICKS = 60;

    private long browseSeed;
    private boolean rolled;
    private long lastHitLineTick = -HIT_LINE_COOLDOWN;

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
        builder.define(DATA_PARROT, 0);
        builder.define(DATA_EXCITED, 0);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 8.0f));
        goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }

    // ---- identity ----

    /** Sets who this broker is. Called once by the carriage spawn path, before they join the level. */
    public void applyIdentity(BrokerIdentity identity) {
        entityData.set(DATA_NAME, identity.nameIndex());
        entityData.set(DATA_COAT, identity.coat());
        entityData.set(DATA_PARROT, identity.parrot());
        browseSeed = identity.browseSeed();
        rolled = true;
    }

    public BrokerIdentity identity() {
        return new BrokerIdentity(entityData.get(DATA_NAME), entityData.get(DATA_COAT),
            entityData.get(DATA_PARROT), browseSeed);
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

    /** Parrot colour, a {@code Parrot.Variant} id (0 to 4). */
    public int parrotColour() {
        return Math.floorMod(entityData.get(DATA_PARROT), BrokerIdentity.PARROT_COLOURS);
    }

    public int excitedTicks() {
        return entityData.get(DATA_EXCITED);
    }

    /** Makes the parrot bob, seen by everyone nearby. */
    public void excite() {
        entityData.set(DATA_EXCITED, EXCITED_TICKS);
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
        if ((tickCount + getId()) % IDLE_ITEM_TICKS == 0) cycleIdleItem();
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
            playSound(SoundEvents.BOOK_PAGE_TURN, 1.0f, 1.0f);
            if (!ConsignmentScreens.open(serverPlayer, this)) {
                BrokerVoice.say(serverPlayer, this, BrokerVoice.Line.NO_BUSINESS);
            }
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!level().isClientSide && isInvulnerableTo(source)
            && source.getEntity() instanceof ServerPlayer attacker
            && level().getGameTime() - lastHitLineTick >= HIT_LINE_COOLDOWN) {
            lastHitLineTick = level().getGameTime();
            playSound(SoundEvents.VILLAGER_NO, 1.0f, getVoicePitch());
            BrokerVoice.say(attacker, this, BrokerVoice.Line.HIT);
        }
        return super.hurt(source, amount);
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
        own.putInt("parrot", entityData.get(DATA_PARROT));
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
        applyIdentity(new BrokerIdentity(own.getInt("name"), own.getInt("coat"), own.getInt("parrot"),
            own.getLong("browseSeed")));
    }
}
