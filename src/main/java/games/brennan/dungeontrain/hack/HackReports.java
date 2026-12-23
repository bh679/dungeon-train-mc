package games.brennan.dungeontrain.hack;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.market.MarketWire;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.HackPromptPacket;
import games.brennan.dungeontrain.net.relay.RelayOutbox;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Hack reports and detections, server side: the one place a hack reaches the relay.
 *
 * <p>Three ways in, all ending at the relay's hack incident list ({@code #/hacks}), which pings Brennan:</p>
 * <ul>
 *   <li>{@link #report}: a player reported a hack ({@code /reporthack}, a "Hack" answer in {@code /bug} or on
 *       the death screen, or the chat prompt's [Report]). Always sent: the player asked for it, the same as
 *       {@code /liveappeal}.</li>
 *   <li>{@link #onDetected}: the game spotted a hacked item ({@link HackDetectionListener}, on the detection's event). The
 *       relay post is gated on network consent like other telemetry; the holder is shown the "[Report]" chat
 *       prompt ({@link #offer}) once per item, which starts their hour to report it.</li>
 * </ul>
 *
 * <p>{@link #incidentKey} names an item the same way on every path, so a detection and later reports of the
 * same piece join one incident on the relay, and the relay can tell how long after the first sighting each
 * report came (the hack policy's one-hour window).</p>
 */
public final class HackReports {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String REPORT_PATH = "/hacks/report";
    public static final String DETECT_PATH = "/hacks/detect";

    /** Report categories, as the relay stores them. */
    public static final Set<String> CATEGORIES = Set.of("item", "dupe", "player", "other");
    /** Where a report was made, as the relay stores it. */
    public static final Set<String> SOURCES = Set.of("command", "bug", "death", "prompt");

    /** Longest comment sent; the relay keeps the same. */
    public static final int MAX_COMMENT = 500;
    /** Longest item SNBT sent; a bigger stack goes without it (its fingerprint and name still go). */
    static final int MAX_SNBT = 8 * 1024;

    private HackReports() {}

    /** Most player reports the outbox holds (two full batches); detection records and other telemetry keep the rest. */
    static final int MAX_QUEUED_REPORTS = 128;
    /** Per player: reports a minute and an hour. Across all players: reports a minute. */
    static final ReportLimiter LIMITER = new ReportLimiter(3, 10, 120);

    /**
     * A player's report. {@code stack} may be empty (a report about a player, a dupe, ...). Returns whether it
     * was taken; past the {@link #LIMITER limits} it is dropped before anything is built. A report about an item
     * the server itself asked about ({@link #offer}) skips the limits once per item ({@link #exempt}): the
     * prompts the server chose to show bound it. Never throws.
     */
    public static boolean report(ServerPlayer player, String category, String comment, String source, ItemStack stack) {
        return reportMany(player, category, comment, "", "", source, List.of(stack == null ? ItemStack.EMPTY : stack)).taken();
    }

    /** Most item reports one batch sends; the rest of a bigger pick is dropped. */
    public static final int MAX_BATCH = 64;

    /**
     * What a report did: whether it was taken, how many items it reported, and how many of those were found
     * hacked inside a picked container.
     */
    public record Outcome(boolean taken, int items, int inside) {
        static final Outcome REFUSED = new Outcome(false, 0, 0);
    }

    /**
     * A player's report of several items at once (the picker). Each picked container has every item inside it
     * checked ({@link HackContainerCheck}); a hacked one is flagged where it lies. Every flagged item, picked or
     * found inside, goes to the relay as its own report (an incident is one item), all with the same comment and
     * a shared {@code batch} id. Picked items that nothing flagged go as one report without an item, naming them,
     * so a report is never silently empty. One batch counts once against the {@link #LIMITER limits}. Never throws.
     */
    public static Outcome reportMany(ServerPlayer player, String category, String comment, String found, String when,
                                     String source, List<ItemStack> picked) {
        try {
            if (player == null) return Outcome.REFUSED;
            String src = SOURCES.contains(source) ? source : "command";
            List<ItemStack> stacks = new ArrayList<>();
            if (picked != null) for (ItemStack s : picked) if (s != null && !s.isEmpty()) stacks.add(s);
            boolean exempt = false;
            reporting = true;
            for (ItemStack stack : stacks) {
                games.brennan.dungeontrain.provenance.HackSweep.flagNow(player, stack);
                exempt |= exempt(player, attached(stack, src, s -> wasPrompted(player, incidentKey(s))));
            }
            long now = System.currentTimeMillis();
            reporting = false;
            if (!exempt && !LIMITER.tryAcquire(player.getUUID(), now)) return Outcome.REFUSED;
            Batch batch = collect(player, src, stacks);
            String cat = CATEGORIES.contains(category) ? category : "other";
            String note = clip(comment, MAX_COMMENT);
            // How a hacked item was found: only on item reports, and only the answers the form offers.
            String how = "item".equals(cat) ? HackFound.how(found) : "";
            String at = HackFound.when(how, when);
            boolean summary = batch.items().isEmpty() || !batch.unflagged().isEmpty();
            int size = batch.items().size() + (summary ? 1 : 0);
            String batchId = size > 1 ? UUID.randomUUID().toString().replace("-", "").substring(0, 16) : null;
            RelayOutbox outbox = RelayOutbox.get();
            outbox.capPath(REPORT_PATH, MAX_QUEUED_REPORTS);
            // The relay drops a second report from one player with the same ts as a duplicate: one ms apart each.
            long ts = now;
            for (ItemStack carried : batch.items()) {
                outbox.enqueue(REPORT_PATH, body(player, ts++, cat, note, how, at, src, carried, batchId, size).toString(),
                    player.getUUID());
            }
            if (summary) {
                String text = batch.unflagged().isEmpty() || !"item".equals(cat) ? note : withPicked(note, batch.unflagged());
                outbox.enqueue(REPORT_PATH, body(player, ts, cat, text, how, at, src, ItemStack.EMPTY, batchId, size).toString(),
                    player.getUUID());
            }
            player.getInventory().setChanged();
            LOGGER.info("[DungeonTrain] Hack report by {} ({}, {}): {} item(s), {} found inside containers, {} not flagged",
                player.getGameProfile().getName(), cat, src, batch.items().size(), batch.inside(), batch.unflagged().size());
            return new Outcome(true, batch.items().size(), batch.inside());
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Hack report could not be queued: {}", t.toString());
            return Outcome.REFUSED;
        } finally {
            reporting = false;
        }
    }

    /**
     * True while a report checks what it carries: a hacked item it turns up is reported by the report itself,
     * so the detection's own relay record and chat prompt are skipped ({@link #onDetected}). Server thread.
     */
    private static boolean reporting;

    /** The items a batch reports, how many came from inside containers, and the picked items nothing flagged. */
    record Batch(List<ItemStack> items, int inside, List<String> unflagged) {}

    /**
     * Check what each picked stack holds and gather the items to report: each flagged item once (by
     * {@link #incidentKey}), at most {@link #MAX_BATCH}. An item reported within the grace hour gets its
     * "reported by" mark, inside containers too.
     */
    private static Batch collect(ServerPlayer player, String src, List<ItemStack> picked) {
        List<ItemStack> items = new ArrayList<>();
        List<String> unflagged = new ArrayList<>();
        Set<String> keys = new java.util.HashSet<>();
        String name = player.getGameProfile().getName();
        int inside = 0;
        reporting = true;
        for (ItemStack stack : picked) {
            List<ItemStack> found = HackContainerCheck.checkInside(stack,
                s -> {
                    games.brennan.dungeontrain.provenance.HackSweep.flagNow(player, s);
                    return true;
                },
                games.brennan.dungeontrain.provenance.HackedItem::isHacked,
                // The clock is read now: an item the walk just flagged carries a newer "at" than the report.
                s -> markReportedInGrace(s, name, System.currentTimeMillis()));
            ItemStack carried = attached(stack, src, s -> wasPrompted(player, incidentKey(s)));
            if (!carried.isEmpty()) {
                if (items.size() < MAX_BATCH && keys.add(incidentKey(carried))) {
                    items.add(carried);
                    markReportedInGrace(carried, name, System.currentTimeMillis());
                }
            } else if (found.isEmpty()) {
                unflagged.add(BuiltInRegistries.ITEM.getKey(stack.getItem()) + (stack.getCount() > 1 ? " x" + stack.getCount() : ""));
            }
            for (ItemStack f : found) {
                if (items.size() >= MAX_BATCH) break;
                if (!keys.add(incidentKey(f))) continue;
                items.add(f);
                inside++;
            }
        }
        reporting = false;
        return new Batch(items, inside, unflagged);
    }

    /** The comment with the picked items nothing flagged named after it, within {@link #MAX_COMMENT}. Pure. */
    static String withPicked(String note, List<String> unflagged) {
        String list = "[Picked, not flagged: " + String.join(", ", unflagged) + "]";
        String text = note == null || note.isBlank() ? list : note + " " + list;
        return clip(text, MAX_COMMENT);
    }

    private static JsonObject body(ServerPlayer player, long ts, String cat, String comment, String found, String when,
                                   String src, ItemStack carried,
                                   @Nullable String batchId, int batchSize) {
        JsonObject body = base(player);
        body.addProperty("ts", ts);
        body.addProperty("category", cat);
        body.addProperty("comment", comment);
        if (!found.isEmpty()) body.addProperty("found", found);
        if (!when.isEmpty()) body.addProperty("when", when);
        body.addProperty("source", src);
        JsonObject item = itemJson(carried, player.registryAccess());
        if (item != null) body.add("item", item);
        JsonObject context = HackContext.context(player);
        if (context != null) body.add("context", context);
        if (batchId != null) {
            body.addProperty("batch", batchId);
            body.addProperty("batchSize", batchSize);
        }
        return body;
    }

    /**
     * Ask {@code player} whether to report the hacked item in inventory slot {@code slot}
     * ({@link net.minecraft.world.entity.player.Inventory} index). The client prints the chat prompt.
     */
    public static void offer(ServerPlayer player, int slot) {
        if (player == null || slot < 0 || slot >= player.getInventory().getContainerSize()) return;
        if (player.getInventory().getItem(slot).isEmpty()) return;
        DungeonTrainNet.sendTo(player, new HackPromptPacket(slot));
    }

    /** {@link #offer(ServerPlayer, int)} for a stack, found by identity in the player's inventory. False: not there. */
    public static boolean offer(ServerPlayer player, ItemStack stack) {
        if (player == null || stack == null || stack.isEmpty()) return false;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i) == stack) {
                offer(player, i);
                return true;
            }
        }
        return false;
    }

    /**
     * The hacked-item detection's one call (after it flags the stack): report the detection to the relay, and
     * {@link #warn} the holder once per item (remembered in the player's persistent data). The detection only
     * calls this for fair-play holders. {@code absurd} asks the relay to @mention Brennan.
     */
    public static void onDetected(ServerPlayer player, ItemStack stack, String detail, boolean absurd) {
        if (player == null || stack == null || stack.isEmpty() || reporting) return;
        try {
            boolean warned = relayLive && warn(player, stack);
            if (!warned && !relayLive) holdPrompt(player.getUUID(), incidentKey(stack));
            sendDetection(player, stack, detail, absurd, warned);
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] Hack detection could not be handled: {}", t.toString());
        }
    }

    /**
     * The sweep found {@code stack}, flagged earlier, on {@code player}: someone handed it over, or it was flagged
     * before the relay answered. Warn them too and start their own hour. Once per player and item; never for a
     * flag from before the one-hour rule ({@link #HOUR_RULE_SINCE}) or an item Brennan has verified.
     */
    public static void onHeld(ServerPlayer player, ItemStack stack) {
        if (player == null || reporting || !relayLive || flaggedAt(stack) < HOUR_RULE_SINCE) return;
        if (HackVerified.isVerified(stack) || wasPrompted(player, incidentKey(stack))) return;
        try {
            if (warn(player, stack)) sendDetection(player, stack, "flagged earlier, now with this player", false, true);
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] Held hacked item could not be handled: {}", t.toString());
        }
    }

    /** Flags older than this never start anyone's hour: they were made before players were told about it. */
    static final long HOUR_RULE_SINCE = 1797552000000L; // 2026-12-18T00:00:00Z

    /**
     * Post one detection. {@code warned}: the holder was just told that the item goes unless they report it within
     * an hour, so the relay starts their clock (dp-relay {@code hack-auto-remove.js}).
     */
    private static void sendDetection(ServerPlayer player, ItemStack stack, String detail, boolean absurd, boolean warned) {
        if (!networkAllowed(player)) return;
        JsonObject body = base(player);
        body.addProperty("detail", clip(detail, 200));
        body.addProperty("absurd", absurd);
        if (warned) body.addProperty("autoRemove", true);
        JsonObject context = HackContext.context(player);
        if (context != null) body.add("context", context);
        JsonObject item = itemJson(stack, player.registryAccess());
        if (item == null) return;
        body.add("item", item);
        RelayOutbox.get().enqueue(DETECT_PATH, body.toString());
    }

    /**
     * Tell {@code player} about the hacked item, once per item: the report prompt when it lies in their inventory,
     * else (a shulker box, the ender chest, the cursor) the same words without the buttons, which need a slot.
     * Returns whether they were told now.
     */
    private static boolean warn(ServerPlayer player, ItemStack stack) {
        if (!firstPromptFor(player, incidentKey(stack))) return false;
        if (!offer(player, stack)) player.sendSystemMessage(plainWarning(stack.getDisplayName()));
        return true;
    }

    static Component plainWarning(Component item) {
        return Component.translatable("chat.dungeontrain.hack_report.prompt", item).withStyle(ChatFormatting.YELLOW)
            .append("\n").append(Component.translatable("chat.dungeontrain.hack_report.grace").withStyle(ChatFormatting.GRAY))
            .append(" ").append(HackPolicyLink.link());
    }

    /**
     * Whether the relay has answered {@code /hacks/outcomes} with a real reply this session. Until it has (a
     * relay without hack reports yet), a detection shows no prompt: its [Report] would lead nowhere.
     */
    private static volatile boolean relayLive;

    /** The relay takes hack reports; called by the outcomes poll on its first valid reply. */
    public static void markRelayLive() {
        relayLive = true;
    }

    public static boolean relayLive() {
        return relayLive;
    }

    /** Detections waiting for the relay to answer before their prompt shows (per player, in memory). */
    private static final Map<UUID, Set<String>> HELD_PROMPTS = new ConcurrentHashMap<>();
    static final int MAX_HELD_PROMPTS = 16;

    static void holdPrompt(UUID player, String key) {
        Set<String> keys = HELD_PROMPTS.computeIfAbsent(player, u -> ConcurrentHashMap.newKeySet());
        if (keys.size() < MAX_HELD_PROMPTS) keys.add(key);
    }

    static Set<String> heldPrompts(UUID player) {
        return HELD_PROMPTS.getOrDefault(player, Set.of());
    }

    /**
     * Once the relay has answered: show the prompts held for {@code player}, each for an item still in their
     * inventory and not yet asked about. Server thread.
     */
    public static void offerHeld(ServerPlayer player) {
        if (player == null || !relayLive) return;
        Set<String> keys = HELD_PROMPTS.remove(player.getUUID());
        if (keys == null || keys.isEmpty()) return;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || !keys.contains(incidentKey(s))) continue;
            String key = incidentKey(s);
            keys.remove(key);
            if (warn(player, s)) sendDetection(player, s, "warned once the relay answered", false, true);
        }
    }

    /** Persistent-data list of item keys this player was already prompted about. */
    static final String PROMPTED_TAG = "dungeontrain_hack_prompted";
    static final int MAX_PROMPTED = 256;

    /** Persistent-data list of offered item keys this player has reported past the limits. */
    static final String ANSWERED_TAG = "dungeontrain_hack_answered";

    /** Whether this report skips the limits: it carries an item the server offered, not yet answered. Marks it. */
    private static boolean exempt(ServerPlayer player, ItemStack carried) {
        if (carried.isEmpty()) return false;
        String key = incidentKey(carried);
        return wasPrompted(player, key) && firstAnswerFor(player.getPersistentData(), key);
    }

    /** True (and remembered) the first time {@code key} is answered past the limits. */
    static boolean firstAnswerFor(CompoundTag data, String key) {
        net.minecraft.nbt.ListTag list = data.getList(ANSWERED_TAG, net.minecraft.nbt.Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            if (list.getString(i).equals(key)) return false;
        }
        list.add(net.minecraft.nbt.StringTag.valueOf(key));
        while (list.size() > MAX_PROMPTED) list.remove(0);
        data.put(ANSWERED_TAG, list);
        return true;
    }

    /** True (and remembered) the first time {@code key} is asked about for this player. */
    static boolean firstPromptFor(ServerPlayer player, String key) {
        CompoundTag data = player.getPersistentData();
        net.minecraft.nbt.ListTag list = data.getList(PROMPTED_TAG, net.minecraft.nbt.Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            if (list.getString(i).equals(key)) return false;
        }
        list.add(net.minecraft.nbt.StringTag.valueOf(key));
        while (list.size() > MAX_PROMPTED) list.remove(0);
        data.put(PROMPTED_TAG, list);
        return true;
    }

    /** DT's bug question ({@code dp_surveys/bug_report.json}) and its "Hack" answer, matched by label. */
    public static final String BUG_REPORT_ID = "dungeontrain:bug_report";
    public static final String HACK_OPTION = "Hack Report";

    /**
     * Whether {@code score} answers DT's bug question with "Hack". Such an answer goes to Brennan as a hack
     * report: DP posts only that it was a hack ({@code SurveyManagerHackAnswerMixin} drops the comment) and the
     * bug-log upload is skipped, so no exploit detail reaches a
     * channel other players can read.
     */
    public static boolean isHackBugAnswer(String questionId, List<String> options, int score) {
        return BUG_REPORT_ID.equals(questionId) && options != null && score >= 0 && score < options.size()
            && HACK_OPTION.equalsIgnoreCase(options.get(score));
    }

    /** The hacked-item flag's compound key (item 2, {@code provenance.HackedItem}); read by name, no compile tie. */
    static final String FLAG_TAG = "dungeontrain_hacked";
    /** Reported within this long after the flag's {@code at}: the "reported by" label (hack policy's hour). */
    public static final long GRACE_MS = 60L * 60L * 1000L;

    /**
     * The key a report, a detection and an outcome use for this piece: the hacked flag's frozen {@code id}
     * when it carries one, else the id the detection would give it ({@code HackedItem.hackedId}: same 32 hex
     * the flag would freeze, for an item with an over-max enchant or unbreakable), else {@link #fingerprint}.
     */
    public static String incidentKey(ItemStack stack) {
        return hackedKey(stack).orElseGet(() -> fingerprint(stack));
    }

    /**
     * {@link #incidentKey} without its last resort: empty for an item that is neither flagged nor would be, found
     * without hashing anything.
     */
    static Optional<String> hackedKey(ItemStack stack) {
        CompoundTag flag = flag(stack);
        if (flag != null && flag.contains("id", net.minecraft.nbt.Tag.TAG_STRING) && !flag.getString("id").isEmpty()) {
            return Optional.of(flag.getString("id"));
        }
        return games.brennan.dungeontrain.provenance.HackedItem.hackedId(stack)
            .filter(id -> !id.isEmpty());
    }

    /**
     * The stack a report carries: a flagged stack, or on the prompt's path a stack the server itself offered
     * ({@code offered}: its key is in the player's prompted list). The source comes from the client, so
     * "prompt" alone proves nothing. A plain item would share its fingerprint with every copy of it, joining
     * unrelated reports into one incident and letting a "keep" outcome mark ordinary items.
     */
    static ItemStack attached(ItemStack stack, String source, Predicate<ItemStack> offered) {
        if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        if (flag(stack) != null) return stack;
        return "prompt".equals(source) && offered != null && offered.test(stack) ? stack : ItemStack.EMPTY;
    }

    /** Whether the server showed {@code player} the report prompt for {@code key} (see {@link #firstPromptFor}). */
    static boolean wasPrompted(ServerPlayer player, String key) {
        net.minecraft.nbt.ListTag list = player.getPersistentData().getList(PROMPTED_TAG, net.minecraft.nbt.Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            if (list.getString(i).equals(key)) return true;
        }
        return false;
    }

    /** When the flag says the item was first flagged (epoch ms), or 0. */
    static long flaggedAt(ItemStack stack) {
        CompoundTag flag = flag(stack);
        return flag == null ? 0L : flag.getLong("at");
    }

    /**
     * A report by {@code name} within {@link #GRACE_MS} of the flag's {@code at}: write the flag's {@code rep}
     * so its label reads "Hacked item, reported by <name>". First reporter wins. Returns whether it wrote.
     */
    static boolean markReportedInGrace(ItemStack stack, String name, long now) {
        CompoundTag flag = flag(stack);
        if (flag == null || flag.contains("rep")) return false;
        long at = flag.getLong("at");
        if (at <= 0 || now - at > GRACE_MS || now < at) return false;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            CompoundTag f = tag.getCompound(FLAG_TAG);
            f.putString("rep", name == null ? "" : name);
            tag.put(FLAG_TAG, f);
        });
        return true;
    }

    private static @Nullable CompoundTag flag(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(FLAG_TAG)) return null;
        return data.copyTag().getCompound(FLAG_TAG);
    }

    private static boolean networkAllowed(ServerPlayer player) {
        var server = player.getServer();
        if (server == null) return false;
        return server.isDedicatedServer() || NetworkConsentMirror.isGranted(player);
    }

    private static JsonObject base(ServerPlayer player) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", player.getUUID().toString().replace("-", ""));
        body.addProperty("name", player.getGameProfile().getName());
        body.addProperty("ts", System.currentTimeMillis());
        return body;
    }

    /** The item part of a body: id, display name, fingerprint and (when small enough) SNBT. Null for empty. */
    static @Nullable JsonObject itemJson(ItemStack stack, HolderLookup.Provider registries) {
        if (stack == null || stack.isEmpty()) return null;
        JsonObject item = new JsonObject();
        item.addProperty("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        // English when the game's language system named it (the relay translates a custom name instead).
        item.addProperty("name", clip(MarketWire.englishName(stack), 100));
        item.addProperty("fingerprint", incidentKey(stack));
        long flaggedAt = flaggedAt(stack);
        if (flaggedAt > 0) item.addProperty("flaggedAt", flaggedAt);
        JsonObject origin = HackContext.origin(stack);
        if (origin != null) item.add("origin", origin);
        try {
            String snbt = stack.save(registries).toString();
            if (snbt.length() <= MAX_SNBT) item.addProperty("snbt", snbt);
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] Hack report item could not be saved: {}", t.toString());
        }
        return item;
    }

    /**
     * A stable name for one piece of gear: item id, enchantments (sorted), unbreakable, and the provenance's
     * first holder, day and carriage. Copies of the same hacked item share it; a re-enchant changes it.
     * Lowercase SHA-1 hex.
     */
    public static String fingerprint(ItemStack stack) {
        return sha1(fingerprintSource(stack));
    }

    static String fingerprintSource(ItemStack stack) {
        StringBuilder sb = new StringBuilder();
        sb.append(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        ItemEnchantments ench = stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        List<String> parts = new ArrayList<>();
        for (var e : ench.entrySet()) {
            String id = e.getKey().unwrapKey().map(k -> k.location().toString()).orElse("?");
            parts.add(id + "=" + e.getIntValue());
        }
        parts.sort(null);
        sb.append('|').append(String.join(",", parts));
        sb.append('|').append(stack.has(DataComponents.UNBREAKABLE) ? 'U' : '-');
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data != null) {
            CompoundTag tag = data.copyTag();
            if (tag.contains("dungeontrain_provenance")) {
                CompoundTag p = tag.getCompound("dungeontrain_provenance");
                sb.append('|').append(p.hasUUID("who") ? p.getUUID("who").toString() : "")
                    .append('|').append(p.getLong("day"))
                    .append('|').append(p.getString("carriage"));
            }
        }
        return sb.toString();
    }

    static String sha1(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d).toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    static String clip(String s, int max) {
        if (s == null) return "";
        String t = s.strip();
        return t.length() <= max ? t : t.substring(0, max);
    }
}
