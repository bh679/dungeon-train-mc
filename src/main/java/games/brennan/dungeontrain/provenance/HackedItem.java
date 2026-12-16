package games.brennan.dungeontrain.provenance;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.cheat.PlayerFreePlayIntegrity;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * The permanent mark on an item known to be hacked, carried in the stack's own data so it goes wherever
 * the item goes: echoes, drifting carriages, trades, ender chests, shulkers, bundles. Shown under Shift
 * ({@code client.ProvenanceTooltip}); it changes nothing in play.
 *
 * <p>Stored as {@code custom_data.dungeontrain_hacked}, its own key (the market drops provenance, and
 * provenance is for gear only): {@code id} (frozen content id, see {@link HackedFingerprint}), {@code fp}
 * (fingerprint, when the item carries a signal), {@code why} (internal reason, never shown), {@code at}
 * (epoch ms first flagged), {@code from} (the hacked input a different item was made from), {@code rep}
 * (who reported it, written by the reporting code), {@code sent} (reported to the relay registry).
 * <b>The names and types of {@code id}, {@code at} and {@code rep} are read by other code by string:
 * keep them.</b></p>
 *
 * <p>Nothing in play removes it: vanilla carries custom data through copies, splits, anvils, the
 * grindstone and smithing, and {@code mixin.HackedTaint*} carry it into crafted results. It comes off only by
 * an admin clear on the relay ({@link HackedRegistry}) or when the item itself stopped counting
 * ({@link #clearOutdated}). Every method is no-throw.</p>
 */
public final class HackedItem {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** {@code CUSTOM_DATA} key of the flag. */
    public static final String TAG = "dungeontrain_hacked";
    /** The reporting code's verified mark ({@code long}, an incident id), read here by name only. */
    public static final String VERIFIED_TAG = "dungeontrain_hack_verified";

    static final String KEY_ID = "id";
    static final String KEY_FP = "fp";
    static final String KEY_WHY = "why";
    static final String KEY_AT = "at";
    static final String KEY_FROM = "from";
    static final String KEY_REP = "rep";
    static final String KEY_SENT = "sent";

    public static final String WHY_TAINTED = "tainted";
    public static final String WHY_REGISTRY = "registry";

    /** What the label shows. */
    public record Label(Optional<String> reportedBy, boolean verified) {}

    private HackedItem() {}

    /**
     * Mark {@code stack} as hacked, for {@code reason} (an internal code). Keeps the id of an item already
     * marked. Reports an item carrying a signal to the relay registry once.
     *
     * @return the item's id, or {@code null} when the stack is empty or an admin cleared it
     */
    public static String markHacked(ItemStack stack, String reason) {
        return markHacked(stack, reason, null);
    }

    /**
     * {@link #markHacked(ItemStack, String)}, told who the item was found on. When the item records no first
     * holder, {@code finder} takes that place in its id, so the same item found on two players is two items.
     */
    public static String markHacked(ItemStack stack, String reason, UUID finder) {
        try {
            if (stack == null || stack.isEmpty() || isCleared(stack)) return null;
            CompoundTag tag = read(stack);
            if (tag == null) {
                tag = fresh(stack, reason == null ? "manual" : reason, finder);
                write(stack, tag);
            }
            reportOnce(stack, tag);
            return tag.getString(KEY_ID);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] hacked mark failed: {}", t.toString());
            return null;
        }
    }

    /** True when the item carries the flag and an admin has not cleared it. */
    public static boolean isHacked(ItemStack stack) {
        try {
            return stack != null && read(stack) != null && !isCleared(stack);
        } catch (Throwable t) {
            return false;
        }
    }

    /** True when an admin cleared this item's id or fingerprint. Pure. */
    public static boolean isCleared(ItemStack stack) {
        try {
            if (stack == null || stack.isEmpty()) return false;
            CompoundTag tag = read(stack);
            String id = tag != null ? tag.getString(KEY_ID) : null;
            String fp = tag != null && tag.contains(KEY_FP) ? tag.getString(KEY_FP)
                : HackedFingerprint.fingerprint(stack).orElse(null);
            return HackedRegistry.cleared(id, fp);
        } catch (Throwable t) {
            return false;
        }
    }

    /** True when an enchant is above its max (vanilla table for minecraft ids) or the item is unbreakable. Pure. */
    public static boolean hasSignal(ItemStack stack) {
        try {
            return stack != null && HackedFingerprint.hasSignal(stack);
        } catch (Throwable t) {
            return false;
        }
    }

    /** The fingerprint, for a stack carrying a signal. Pure; its inputs never change. */
    public static Optional<String> fingerprint(ItemStack stack) {
        try {
            return stack == null ? Optional.empty() : HackedFingerprint.fingerprint(stack);
        } catch (Throwable t) {
            return Optional.empty();
        }
    }

    /** The content id this stack would get if flagged now with no player around (see {@link #markHacked(ItemStack, String, UUID)}). Pure. */
    public static String contentId(ItemStack stack) {
        try {
            return HackedFingerprint.contentId(stack, ItemProvenance.firstHolder(stack));
        } catch (Throwable t) {
            return "";
        }
    }

    /** The stored id when flagged, else the content id when the stack carries a signal. Pure. */
    public static Optional<String> hackedId(ItemStack stack) {
        try {
            if (stack == null || stack.isEmpty()) return Optional.empty();
            CompoundTag tag = read(stack);
            if (tag != null) return Optional.of(tag.getString(KEY_ID));
            return HackedFingerprint.hasSignal(stack) ? Optional.of(contentId(stack)) : Optional.empty();
        } catch (Throwable t) {
            return Optional.empty();
        }
    }

    /**
     * Bring {@code stack} in line with the relay registry: flag an unflagged copy whose fingerprint is
     * registered (same id as the registry's), strip the flag from a cleared or {@link #clearOutdated outdated} one. Skipped in a Free Play
     * world.
     *
     * @return the item's id when it is (now) flagged
     */
    public static Optional<String> recognise(ItemStack stack) {
        try {
            if (stack == null || stack.isEmpty() || PlayerFreePlayIntegrity.isWorldFreePlay()) return Optional.empty();
            CompoundTag tag = read(stack);
            if (tag != null) {
                if (isCleared(stack)) {
                    strip(stack);
                    return Optional.empty();
                }
                if (clearOutdated(stack)) return Optional.empty();
                return Optional.of(tag.getString(KEY_ID));
            }
            if (!HackedFingerprint.hasStrongSignal(stack)) return Optional.empty();
            Optional<String> fp = HackedFingerprint.fingerprint(stack);
            if (fp.isEmpty()) return Optional.empty();
            Optional<String> id = HackedRegistry.idFor(fp.get());
            if (id.isEmpty()) return Optional.empty();
            CompoundTag flag = new CompoundTag();
            flag.putString(KEY_ID, id.get());
            flag.putString(KEY_FP, fp.get());
            flag.putString(KEY_WHY, WHY_REGISTRY);
            flag.putLong(KEY_AT, System.currentTimeMillis());
            flag.putBoolean(KEY_SENT, true);
            write(stack, flag);
            return id;
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] hacked recognise failed: {}", t.toString());
            return Optional.empty();
        }
    }

    /**
     * {@link #recognise(ItemStack)} for an item {@code finder} has in hand or in view. An unflagged one with no
     * recorded holder is left to {@link HackSweep}, which flags it as the finder's own and opens its case: taking
     * the registry's id here would join separate players in one case, without a word.
     */
    static Optional<String> recognise(ItemStack stack, UUID finder) {
        if (finder != null && read(stack) == null && ItemProvenance.firstHolder(stack).isEmpty()) return Optional.empty();
        return recognise(stack);
    }

    /**
     * Take the flag off an item that was only ever flagged for being out of the game and no longer counts as
     * that ({@link HackCheck#PLACED_BY_DT}). True when it came off.
     */
    public static boolean clearOutdated(ItemStack stack) {
        try {
            CompoundTag tag = read(stack);
            if (tag == null || !outdated(tag.getString(KEY_WHY), BuiltInRegistries.ITEM.getKey(stack.getItem()),
                    () -> HackCheck.verdict(stack).isEmpty())) return false;
            strip(stack);
            return true;
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] outdated hacked mark check failed: {}", t.toString());
            return false;
        }
    }

    /** The rule of {@link #clearOutdated}; {@code otherwiseClean} is asked last. Pure. */
    static boolean outdated(String why, ResourceLocation id, BooleanSupplier otherwiseClean) {
        return HackRule.Reason.DISABLED_ITEM.code().equals(why) && id != null
            && HackCheck.PLACED_BY_DT.contains(id.toString()) && otherwiseClean.getAsBoolean();
    }

    /** Note who reported a flagged item; does nothing to an unflagged one or one already reported. */
    public static boolean markReported(ItemStack stack, String name) {
        try {
            CompoundTag tag = read(stack);
            if (tag == null || tag.contains(KEY_REP) || name == null || name.isBlank()) return false;
            tag.putString(KEY_REP, name);
            write(stack, tag);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Carry the flag from crafting inputs into {@code output}: the same item as a hacked input takes that
     * input's flag whole (same id), and its verified mark; a different item gets its own id, made from
     * that input. Does nothing when {@code output} is already flagged or no input is hacked.
     */
    public static void taint(ItemStack output, Iterable<ItemStack> inputs) {
        try {
            if (output == null || output.isEmpty() || read(output) != null) return;
            for (ItemStack input : inputs) {
                if (input == null || input.isEmpty() || !isHacked(input)) continue;
                CompoundTag source = read(input);
                if (output.getItem() == input.getItem()) {
                    write(output, source.copy());
                    copyVerified(input, output);
                } else {
                    // No holder yet: two hacked inputs make two items, however alike the results are.
                    String from = source.getString(KEY_ID);
                    CompoundTag flag = fresh(output, WHY_TAINTED, UUID.nameUUIDFromBytes(from.getBytes(StandardCharsets.UTF_8)));
                    flag.putString(KEY_FROM, from);
                    write(output, flag);
                }
                return;
            }
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] hacked taint failed: {}", t.toString());
        }
    }

    /** What the Shift line shows, when the item is flagged. Side-neutral. */
    public static Optional<Label> label(ItemStack stack) {
        try {
            if (stack == null || stack.isEmpty()) return Optional.empty();
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            if (data == null || !data.contains(TAG)) return Optional.empty();
            CompoundTag root = data.copyTag();
            CompoundTag tag = root.getCompound(TAG);
            Optional<String> rep = tag.contains(KEY_REP) ? Optional.of(tag.getString(KEY_REP)) : Optional.empty();
            return Optional.of(new Label(rep, root.contains(VERIFIED_TAG)));
        } catch (Throwable t) {
            return Optional.empty();
        }
    }

    /** The flag compound, read-only copy; empty when unflagged. For debug and tests. */
    public static Optional<CompoundTag> flag(ItemStack stack) {
        return Optional.ofNullable(read(stack));
    }

    /**
     * A new flag. With no recorded holder the id is made with {@code finder} (or what stands in for one); otherwise it is the registry's when
     * this fingerprint is already registered, so copies of one item share it.
     */
    private static CompoundTag fresh(ItemStack stack, String why, UUID finder) {
        CompoundTag tag = new CompoundTag();
        Optional<String> fp = HackedFingerprint.fingerprint(stack);
        boolean findersOwn = finder != null && ItemProvenance.firstHolder(stack).isEmpty();
        tag.putString(KEY_ID, findersOwn ? HackedFingerprint.contentId(stack, Optional.of(finder))
            : fp.flatMap(HackedRegistry::idFor).orElseGet(() -> contentId(stack)));
        fp.ifPresent(f -> tag.putString(KEY_FP, f));
        tag.putString(KEY_WHY, why);
        tag.putLong(KEY_AT, System.currentTimeMillis());
        return tag;
    }

    private static void reportOnce(ItemStack stack, CompoundTag tag) {
        if (tag.getBoolean(KEY_SENT) || !tag.contains(KEY_FP)) return;
        if (HackedReporter.report(stack, tag)) {
            tag.putBoolean(KEY_SENT, true);
            write(stack, tag);
        }
    }

    /** Remove the flag and the verified mark: only for an admin clear. */
    private static void strip(ItemStack stack) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            root.remove(TAG);
            root.remove(VERIFIED_TAG);
        });
    }

    private static void copyVerified(ItemStack from, ItemStack to) {
        CustomData data = from.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(VERIFIED_TAG)) return;
        long incident = data.copyTag().getLong(VERIFIED_TAG);
        CustomData.update(DataComponents.CUSTOM_DATA, to, root -> root.putLong(VERIFIED_TAG, incident));
    }

    private static CompoundTag read(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(TAG)) return null;
        CompoundTag tag = data.copyTag().getCompound(TAG);
        return tag.contains(KEY_ID) ? tag : null;
    }

    private static void write(ItemStack stack, CompoundTag tag) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> root.put(TAG, tag));
    }
}
