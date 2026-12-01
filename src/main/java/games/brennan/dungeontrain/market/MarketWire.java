package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.provenance.ItemProvenance;
import games.brennan.dungeontrain.util.StrictBase64;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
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
 * <p>The relay never opens the blob. It shows the display row when people browse and compares display
 * rows for an exact ask, so the row's {@code hash} ({@link #componentHash}) is what makes two stacks
 * "the same item". It must come out the same in every world and every JVM, which vanilla's
 * {@code ItemStack.hashItemAndComponents} does not (it mixes in object identity hashes). The text (custom name, lore, book pages, and the same for whatever
 * is inside a shulker box or bundle) travels beside the blob so the relay can screen what strangers
 * will read.</p>
 */
public final class MarketWire {

    /** The relay's per-lot cap, in base64 characters (96 KB: any one written book, or a shulker of short ones). */
    public static final int MAX_BLOB_CHARS = 98_304;
    private static final int MAX_TEXT_CHARS = 32_768;
    private static final int MAX_DEPTH = 3;

    private MarketWire() {}

    /** The stack's NBT as gzip + base64, or empty when the stack is empty or too large for one lot. */
    public static Optional<String> encode(ItemStack stack, HolderLookup.Provider registries) {
        if (stack.isEmpty()) return Optional.empty();
        try {
            Tag tag = stack.save(registries);
            if (!(tag instanceof CompoundTag compound)) return Optional.empty();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NbtIo.writeCompressed(compound, out);
            String b64 = Base64.getEncoder().encodeToString(out.toByteArray());
            return b64.length() > MAX_BLOB_CHARS ? Optional.empty() : Optional.of(b64);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** The stack a blob holds, or empty when it can't be read (never throws). */
    public static Optional<ItemStack> decode(String b64, HolderLookup.Provider registries) {
        if (b64 == null || b64.isEmpty() || b64.length() > MAX_BLOB_CHARS) return Optional.empty();
        try {
            byte[] raw = StrictBase64.decode(b64);
            CompoundTag tag = NbtIo.readCompressed(new ByteArrayInputStream(raw), NbtAccounter.create(4L << 20));
            return ItemStack.parse(registries, tag).filter(s -> !s.isEmpty());
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** The display row the relay shows and matches on. {@code valueSixteenths} is for the UI only. */
    public static JsonObject display(ItemStack stack, int valueSixteenths, HolderLookup.Provider registries) {
        JsonObject d = new JsonObject();
        d.addProperty("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        d.addProperty("count", stack.getCount());
        d.addProperty("hash", componentHash(stack, registries));
        d.addProperty("name", clip(stack.getHoverName().getString(), 100));
        d.addProperty("summary", clip(summary(stack), 300));
        d.addProperty("value", Math.max(0, valueSixteenths));
        return d;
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
            o.add("display", display(stack, valueSixteenths, registries));
            o.addProperty("text", clip(String.join("\n", text(stack, 0)), MAX_TEXT_CHARS));
            return o;
        });
    }

    /** Every line of readable text in the stack and anything inside it. */
    static List<String> text(ItemStack stack, int depth) {
        List<String> out = new ArrayList<>();
        if (stack.isEmpty() || depth > MAX_DEPTH) return out;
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
