package games.brennan.dungeontrain.echo;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.provenance.HackedItem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Which items an echo carries are flagged as hacked, and whether that echo came from the relay.
 *
 * <p>The rule (2026-12-08): a flagged item may leave an echo once, the first time an echo carrying it
 * is killed, and only an echo spawned from a relay record can be that echo. Every other copy is worn
 * and never dropped, gifted, traded or taken from the menu. The relay keeps the ledger (lease +
 * one-time release, dp-relay {@code hacked-echo-leases.js}); this class supplies its key per item and
 * remembers, on the mob, which relay record and lease player a relay echo spawned under.</p>
 *
 * <p>The item key comes from the hacked-item flag ({@link HackedItem}): its content fingerprint,
 * identical on every copy of the item, else its flag id (a crafted item made from a hacked one carries
 * no signal of its own). Only flagged, uncleared items count: the flag already leaves out what a perk
 * grants, so a raw over-max enchant is never gated here. {@link #installKeyFunction} replaces it in
 * tests.</p>
 */
public final class HackedEchoItems {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Persistent-data compound on a relay echo: {@code record} (int) + {@code lease} (bare uuid). */
    static final String TAG = "dungeontrain_echo_relay";
    private static final String TAG_RECORD = "record";
    private static final String TAG_LEASE = "lease";

    /** The flag's key: recognise old copies from the registry first, then fingerprint, else flag id. */
    static final Function<ItemStack, Optional<String>> FLAG_KEY = stack -> {
        HackedItem.recognise(stack);
        if (!HackedItem.isHacked(stack) || HackedItem.isCleared(stack)) {
            return Optional.empty();
        }
        return HackedItem.fingerprint(stack).or(() -> HackedItem.hackedId(stack));
    };
    private static volatile Function<ItemStack, Optional<String>> keyFunction = FLAG_KEY;
    private static volatile boolean warnedFault;
    private static volatile boolean seamInstalled;

    private HackedEchoItems() {}

    /** Replace the item-key function (tests). {@code null} restores the hacked-item flag's key. */
    public static void installKeyFunction(Function<ItemStack, Optional<String>> fn) {
        keyFunction = fn == null ? FLAG_KEY : fn;
    }

    /** PlayerMob's item-release seam is installed (playermob 0.145.0+); else {@link HackedEchoDropFallback} acts. */
    public static boolean seamInstalled() {
        return seamInstalled;
    }

    /** Called once the seam bridge installed. */
    public static void markSeamInstalled() {
        seamInstalled = true;
    }

    /** The ledger key of {@code stack} when it is a flagged item, else empty. Never throws. */
    public static Optional<String> key(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Optional.empty();
        }
        try {
            Optional<String> k = keyFunction.apply(stack);
            return k == null ? Optional.empty() : k.filter(s -> !s.isBlank());
        } catch (Throwable t) {
            if (!warnedFault) {
                warnedFault = true;
                LOGGER.warn("[DungeonTrain] hacked-item key lookup failed; treating the item as unflagged", t);
            }
            return Optional.empty();
        }
    }

    /**
     * True when {@code stack} is a container (shulker box, bundle) holding a flagged item, one level
     * deep. Such a stack is never released: its inner item has no ledger claim of its own, so the
     * container stays on the echo and goes with it at death. Never throws.
     */
    public static boolean holdsFlagged(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            net.minecraft.world.item.component.ItemContainerContents box =
                stack.get(net.minecraft.core.component.DataComponents.CONTAINER);
            if (box != null) {
                for (ItemStack inner : box.nonEmptyItems()) {
                    if (key(inner).isPresent()) return true;
                }
            }
            net.minecraft.world.item.component.BundleContents bundle =
                stack.get(net.minecraft.core.component.DataComponents.BUNDLE_CONTENTS);
            if (bundle != null) {
                for (ItemStack inner : bundle.items()) {
                    if (key(inner).isPresent()) return true;
                }
            }
        } catch (Throwable t) {
            return false;
        }
        return false;
    }

    /** Every distinct flagged-item key {@code mob} carries: equipment, then {@code backpack}. */
    public static List<String> keysCarried(LivingEntity mob, Iterable<ItemStack> backpack) {
        List<String> keys = new ArrayList<>();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            key(mob.getItemBySlot(slot)).filter(k -> !keys.contains(k)).ifPresent(keys::add);
        }
        if (backpack != null) {
            for (ItemStack stack : backpack) {
                key(stack).filter(k -> !keys.contains(k)).ifPresent(keys::add);
            }
        }
        return keys;
    }

    /** The relay record and lease player a relay echo spawned under. */
    public record RelayEcho(int recordId, UUID leaseUuid) {}

    /** Mark {@code mob} as a relay echo of {@code recordId}, spawned for {@code leaseUuid}. Survives save/load. */
    public static void tagRelayEcho(Entity mob, int recordId, UUID leaseUuid) {
        if (mob == null || recordId <= 0 || leaseUuid == null) {
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.putInt(TAG_RECORD, recordId);
        tag.putString(TAG_LEASE, leaseUuid.toString());
        mob.getPersistentData().put(TAG, tag);
    }

    /** The relay echo tag on {@code mob}, or empty for a local echo, a natural PlayerMob, or no tag. */
    public static Optional<RelayEcho> relayEcho(Entity mob) {
        if (mob == null || !mob.getPersistentData().contains(TAG)) {
            return Optional.empty();
        }
        CompoundTag tag = mob.getPersistentData().getCompound(TAG);
        int record = tag.getInt(TAG_RECORD);
        try {
            UUID lease = UUID.fromString(tag.getString(TAG_LEASE));
            return record > 0 ? Optional.of(new RelayEcho(record, lease)) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** What the release gate does with one item. Mirrors PlayerMob's decisions without depending on it. */
    public enum Verdict { ALLOW, KEEP, CLAIM }

    /**
     * The whole rule, pure: an unflagged item goes as usual; a flagged one never leaves a living echo;
     * at death only a relay echo may try the one-time claim (a local echo's copy goes with it).
     */
    public static Verdict verdict(boolean flagged, boolean death, boolean relayEcho) {
        if (!flagged) {
            return Verdict.ALLOW;
        }
        if (!death) {
            return Verdict.KEEP;
        }
        return relayEcho ? Verdict.CLAIM : Verdict.KEEP;
    }
}
