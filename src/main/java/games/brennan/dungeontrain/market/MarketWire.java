package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.provenance.ItemProvenance;
import games.brennan.dungeontrain.trader.consign.SellerText;
import games.brennan.dungeontrain.util.StrictBase64;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import games.brennan.dungeontrain.trader.consign.Untradable;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.component.WrittenBookContent;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * One item as the market carries it: an opaque blob (the stack's full NBT, gzip + base64) beside a
 * small display row and the plain text inside the item.
 *
 * <p>The relay shows the display row when people browse. An exact ask matches on {@code hash2}
 * ({@link MarketHash}), which the relay works out again from each payment's own blob, so a payer can't
 * claim to be another item; asks made before {@code hash2} still carry only the older 32-bit
 * {@code hash} ({@link #componentHash}), which the trader window also uses to find matching stacks in
 * an inventory. Both come out the same in every world and every JVM, which vanilla's
 * {@code ItemStack.hashItemAndComponents} does not (it mixes in object identity hashes). The text (custom name, lore, book pages, and the same for whatever
 * is inside a shulker box or bundle) travels beside the blob so the relay can screen what strangers
 * will read.</p>
 */
public final class MarketWire {

    /** The relay's per-lot cap, in base64 characters (96 KB: any one written book, or a shulker of short ones). */
    public static final int MAX_BLOB_CHARS = 98_304;
    private static final int MAX_TEXT_CHARS = 32_768;
    /**
     * NBT budget for reading a lot back. {@link #encode} reads every blob with it too, so it never sends one
     * {@link #decode} refuses. Half the client's network NBT quota (2 MiB): a stack past that would
     * disconnect the player holding it when the inventory syncs.
     */
    static final long MAX_READ_BYTES = 1L << 20;

    private MarketWire() {}

    /**
     * The stack's NBT as gzip + base64, or empty when the stack is empty or too large for one lot.
     * Every blob is read back with {@link #decode}'s limit first: a lot that can't be read can't be collected.
     */
    public static Optional<String> encode(ItemStack stack, HolderLookup.Provider registries) {
        if (stack.isEmpty()) return Optional.empty();
        try {
            Tag tag = stack.save(registries);
            if (!(tag instanceof CompoundTag compound)) return Optional.empty();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NbtIo.writeCompressed(compound, out);
            byte[] raw = out.toByteArray();
            String b64 = Base64.getEncoder().encodeToString(raw);
            if (b64.length() > MAX_BLOB_CHARS) return Optional.empty();
            readCompressed(raw);
            return Optional.of(b64);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** True when the market can carry {@code stack} as one lot and hand it back intact. */
    public static boolean canTravel(ItemStack stack, HolderLookup.Provider registries) {
        return encode(stack, registries).isPresent();
    }

    /** The stack a blob holds, or empty when it can't be read (never throws). */
    public static Optional<ItemStack> decode(String b64, HolderLookup.Provider registries) {
        if (b64 == null || b64.isEmpty() || b64.length() > MAX_BLOB_CHARS) return Optional.empty();
        try {
            CompoundTag tag = readCompressed(StrictBase64.decode(b64));
            return ItemStack.parse(registries, tag).filter(s -> !s.isEmpty());
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Unpack within {@link #MAX_READ_BYTES}; throws (NbtAccounterException is a RuntimeException) when over. */
    private static CompoundTag readCompressed(byte[] raw) throws IOException {
        return NbtIo.readCompressed(new ByteArrayInputStream(raw), NbtAccounter.create(MAX_READ_BYTES));
    }

    /** The display row the relay shows and matches on. {@code valueSixteenths} is for the UI only. */
    public static JsonObject display(ItemStack stack, int valueSixteenths, HolderLookup.Provider registries) {
        return display(stack, valueSixteenths, registries, encode(stack, registries));
    }

    /** {@link #display} for a stack already encoded as {@code blob} (empty: no {@code hash2}). */
    static JsonObject display(ItemStack stack, int valueSixteenths, HolderLookup.Provider registries, Optional<String> blob) {
        JsonObject d = new JsonObject();
        d.addProperty("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        d.addProperty("count", stack.getCount());
        d.addProperty("hash", componentHash(stack, registries));
        blob.flatMap(MarketHash::ofBlob).ifPresent(h -> d.addProperty("hash2", h));
        nameKey(stack).ifPresent(k -> d.addProperty("key", k));
        d.addProperty("name", clip(SellerText.plain(englishName(stack)), 100));
        d.addProperty("summary", clip(summary(stack), 300));
        d.addProperty("value", Math.max(0, valueSixteenths));
        return d;
    }

    /** What a translation key the market carries may look like (the relay checks the same). */
    public static final java.util.regex.Pattern KEY_PATTERN = java.util.regex.Pattern.compile("[a-z0-9_.-]{1,128}");

    /**
     * The translation key of the stack's name when it is the game's own name for the item, so each
     * viewer can read it in their language: no custom name (an AIN name is one), and a hover name that
     * is one key with no arguments and nothing appended. Empty otherwise: that name travels as text.
     */
    /**
     * The stack's name in English when the game's language system gave it ({@link #nameKey}, read through
     * {@link EnglishNames}), whatever language this game runs in; otherwise its hover name as is (a player's
     * custom name, or a composed one), which the relay may translate.
     */
    public static String englishName(ItemStack stack) {
        return nameKey(stack).flatMap(EnglishNames::of).orElseGet(() -> stack.getHoverName().getString());
    }

    static Optional<String> nameKey(ItemStack stack) {
        if (stack.isEmpty() || stack.has(DataComponents.CUSTOM_NAME)) return Optional.empty();
        Component name = stack.getHoverName();
        if (!name.getSiblings().isEmpty()) return Optional.empty();
        if (!(name.getContents() instanceof TranslatableContents t)) return Optional.empty();
        if (t.getArgs().length > 0 || t.getFallback() != null) return Optional.empty();
        return KEY_PATTERN.matcher(t.getKey()).matches() ? Optional.of(t.getKey()) : Optional.empty();
    }

    /**
     * What an exact ask matches on: the item and its components, not the count. The first four bytes
     * of a SHA-256 of the stack's saved NBT (count removed), printed with sorted keys, so the same item
     * hashes the same in every world, JVM and session.
     *
     * <p>Leaves out DT's cosmetic first-holder history ({@link ItemProvenance#TAG}): every piece of
     * gear carries its own, so with it no two swords would ever match. Everything that changes what
     * the item does (enchantments, damage, rolled stats) still counts.</p>
     */
    public static String componentHash(ItemStack stack, HolderLookup.Provider registries) {
        if (stack.isEmpty()) return "0";
        try {
            Tag tag = stack.copyWithCount(1).save(registries);
            if (tag instanceof CompoundTag c) {
                c.remove("count");
                dropProvenance(c);
            }
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(tag.toString().getBytes(StandardCharsets.UTF_8));
            return String.valueOf(ByteBuffer.wrap(digest, 0, 4).getInt());
        } catch (NoSuchAlgorithmException | RuntimeException e) {
            return "0";
        }
    }

    private static void dropProvenance(CompoundTag stack) {
        if (!stack.contains("components", Tag.TAG_COMPOUND)) return;
        CompoundTag comps = stack.getCompound("components");
        String key = "minecraft:custom_data";
        if (!comps.contains(key, Tag.TAG_COMPOUND)) return;
        CompoundTag data = comps.getCompound(key);
        data.remove(ItemProvenance.TAG);
        if (data.isEmpty()) comps.remove(key);
        if (comps.isEmpty()) stack.remove("components");
    }

    /** {@code {blob, display, text}} for an upload, or empty when the stack can't travel. */
    public static Optional<JsonObject> lot(ItemStack stack, int valueSixteenths, HolderLookup.Provider registries) {
        return encode(stack, registries).map(blob -> {
            JsonObject o = new JsonObject();
            o.addProperty("blob", blob);
            o.add("display", display(stack, valueSixteenths, registries, Optional.of(blob)));
            o.addProperty("text", clip(String.join("\n", text(stack, 0)), MAX_TEXT_CHARS));
            return o;
        });
    }

    /** Every line of readable text in the stack and anything inside it. */
    static List<String> text(ItemStack stack, int depth) {
        List<String> out = new ArrayList<>();
        if (stack.isEmpty() || depth > Untradable.MAX_DEPTH) return out;
        Component custom = stack.get(DataComponents.CUSTOM_NAME);
        if (custom != null) out.add(custom.getString());
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore != null) lore.lines().forEach(l -> out.add(l.getString()));
        WritableBookContent writable = stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
        if (writable != null) writable.pages().forEach(p -> out.add(p.raw()));
        WrittenBookContent written = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (written != null) {
            out.add(written.title().raw());
            written.pages().forEach(p -> out.add(p.raw().getString()));
        }
        for (ItemStack inner : contents(stack)) out.addAll(text(inner, depth + 1));
        return out;
    }

    /** What a shulker box or bundle holds (empty for anything else). */
    public static List<ItemStack> contents(ItemStack stack) {
        List<ItemStack> out = new ArrayList<>();
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        if (container != null) container.nonEmptyItems().forEach(out::add);
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) bundle.items().forEach(out::add);
        return out;
    }

    /**
     * Machine tokens, not player text (the screen localises them): {@code inside:<n>} for a container's
     * item count, {@code enchanted}.
     */
    private static String summary(ItemStack stack) {
        List<ItemStack> inner = contents(stack);
        if (!inner.isEmpty()) return "inside:" + inner.stream().mapToInt(ItemStack::getCount).sum();
        return stack.isEnchanted() ? "enchanted" : "";
    }

    private static String clip(String s, int max) {
        return s == null ? "" : s.length() <= max ? s : s.substring(0, max);
    }
}
