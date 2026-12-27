package games.brennan.dungeontrain.echo;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.cheat.OffRecordWorld;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Each time a player kills the same local echo, it drops one stack less the next time, never fewer than one.
 *
 * <p>A local echo is one past life from this install's own death log. It can come back any number of times,
 * so its gear used to be a full payout every time. Which stacks are held back is random at every death, and
 * a held-back stack goes with the echo. Kills are counted per echo in {@link EchoKillLedger}.</p>
 *
 * <p>Only what the echo entered the world with is counted, the gear the train gives it included. Anything it
 * is given or picks up afterwards always drops. Echoes sent by the relay are untouched.</p>
 *
 * <p>Server thread only.</p>
 */
public final class LocalEchoDrops {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Never fewer than this many stacks. */
    static final int MIN_DROPS = 1;

    /** Persistent-data compound: {@code full} (stacks the life had), {@code own} (signature to stacks at entry). */
    static final String TAG = "dungeontrain_echo_drops";
    private static final String TAG_FULL = "full";
    private static final String TAG_OWN = "own";

    /** What each echo dying this tick holds back, by entity id. Identity sets: two equal stacks differ. */
    private static final Map<UUID, Set<ItemStack>> HELD_BACK = new HashMap<>();
    /** Mobs a player killed this tick. */
    private static final Set<UUID> PLAYER_KILLS = new HashSet<>();
    private static EchoKillLedger ledger;

    private LocalEchoDrops() {}

    // ---------------- marking at spawn ----------------

    /** {@code mob} came back as a local echo, holding what its past life held. */
    public static void mark(LivingEntity mob, Iterable<ItemStack> pack) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(TAG_FULL, droppable(mob, pack).size());
        mob.getPersistentData().put(TAG, tag);
    }

    /** A marked echo enters the world with its train gear on: from here on, new items are not its own. */
    public static void onEnterWorld(LivingEntity mob, Iterable<ItemStack> pack) {
        if (!mob.getPersistentData().contains(TAG)) return;
        CompoundTag tag = mob.getPersistentData().getCompound(TAG);
        if (tag.contains(TAG_OWN)) return;   // reloaded
        CompoundTag own = new CompoundTag();
        signatures(droppable(mob, pack)).forEach(own::putInt);
        tag.put(TAG_OWN, own);
    }

    // ---------------- at death ----------------

    /** {@code mob} died; {@code killer} is who gets the credit, or null. Before its drops. */
    public static void onDeath(LivingEntity mob, Entity killer) {
        if (!mob.getPersistentData().contains(TAG)) return;
        // A pet's kill is its owner's, which only vanilla's credit knows.
        if (killer instanceof ServerPlayer || mob.getKillCredit() instanceof ServerPlayer) {
            PLAYER_KILLS.add(mob.getUUID());
        }
    }

    /** True when the dying {@code mob} takes {@code stack} with it. No-throw: on a fault everything drops. */
    public static boolean holdsBack(LivingEntity mob, Iterable<ItemStack> pack, ItemStack stack) {
        try {
            if (!mob.getPersistentData().contains(TAG)) return false;
            Set<ItemStack> held = HELD_BACK.get(mob.getUUID());
            if (held == null) {
                held = settle(mob, pack);
                HELD_BACK.put(mob.getUUID(), held);
            }
            return held.contains(stack);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] local echo drops failed; dropping everything: {}", t.toString());
            HELD_BACK.put(mob.getUUID(), Set.of());
            return false;
        }
    }

    /** Asked for the first stack of a death, while the echo still holds everything. */
    private static Set<ItemStack> settle(LivingEntity mob, Iterable<ItemStack> pack) {
        String key = EchoMending.keyOf(mob).orElse(null);
        if (key == null || !(mob.level() instanceof ServerLevel level)) return Set.of();
        CompoundTag tag = mob.getPersistentData().getCompound(TAG);
        CompoundTag ownTag = tag.getCompound(TAG_OWN);
        Map<String, Integer> own = ownTag.getAllKeys().stream().collect(Collectors.toMap(s -> s, ownTag::getInt));
        List<ItemStack> mine = ownAmong(own, droppable(mob, pack));
        int kills = ledger().kills(key);
        Set<ItemStack> held = pickHeldBack(mine, allowed(tag.getInt(TAG_FULL), mine.size(), kills), mob.getRandom());
        // Lost to the void: nobody got anything, so it is not a payout.
        boolean counts = PLAYER_KILLS.contains(mob.getUUID()) && mob.getY() >= level.getMinBuildHeight();
        if (counts && !mine.isEmpty()) ledger().addKill(key);
        LOGGER.info("[DungeonTrain] Local echo dropped {} of its {} stack(s) (killed {} time(s) before, counted: {}).",
            mine.size() - held.size(), mine.size(), kills, counts);
        return held;
    }

    /**
     * How many of its {@code has} stacks an echo drops after {@code kills} kills. Counted down from
     * {@code full}, the same at every return, so lucky train gear can't raise it again.
     */
    static int allowed(int full, int has, int kills) {
        if (kills <= 0) return has;
        return Math.min(has, Math.max(MIN_DROPS, full - kills));
    }

    /** All but {@code allowed} of {@code stacks}, at random. */
    static Set<ItemStack> pickHeldBack(List<ItemStack> stacks, int allowed, RandomSource random) {
        Set<ItemStack> held = Collections.newSetFromMap(new IdentityHashMap<>());
        List<ItemStack> left = new ArrayList<>(stacks);
        while (left.size() > allowed) held.add(left.remove(random.nextInt(left.size())));
        return held;
    }

    /** Those of {@code stacks} on the {@code own} list; more of a kind than it lists were given to the echo. */
    static List<ItemStack> ownAmong(Map<String, Integer> own, List<ItemStack> stacks) {
        Map<String, Integer> left = new HashMap<>(own);
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack stack : stacks) {
            String signature = EchoMending.signature(stack);
            int have = left.getOrDefault(signature, 0);
            if (have <= 0) continue;
            left.put(signature, have - 1);
            out.add(stack);
        }
        return out;
    }

    static Map<String, Integer> signatures(List<ItemStack> stacks) {
        Map<String, Integer> out = new HashMap<>();
        stacks.forEach(stack -> out.merge(EchoMending.signature(stack), 1, Integer::sum));
        return out;
    }

    /** Everything {@code mob} wears and carries that could drop at all. */
    private static List<ItemStack> droppable(LivingEntity mob, Iterable<ItemStack> pack) {
        List<ItemStack> out = new ArrayList<>();
        for (EquipmentSlot slot : EquipmentSlot.values()) out.add(mob.getItemBySlot(slot));
        pack.forEach(out::add);
        out.removeIf(stack -> stack.isEmpty()
            || EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP)
            || HackedEchoItems.key(stack).isPresent() || HackedEchoItems.holdsFlagged(stack));
        return out;
    }

    // ---------------- lifecycle ----------------

    /** End of the tick: every death in it has dropped its loot. */
    public static void tick() {
        HELD_BACK.clear();
        PLAYER_KILLS.clear();
    }

    /** The next world may play under another profile, so it reads its own ledger. */
    public static void clearAll() {
        tick();
        ledger = null;
    }

    private static EchoKillLedger ledger() {
        if (ledger == null) ledger = EchoKillLedger.ofInstall(OffRecordWorld.profile());
        return ledger;
    }
}
