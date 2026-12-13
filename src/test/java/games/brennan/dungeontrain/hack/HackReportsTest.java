package games.brennan.dungeontrain.hack;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.Unbreakable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HackReportsTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("Copies of one item share a fingerprint; a different item does not")
    void copiesShareFingerprint() {
        ItemStack a = new ItemStack(Items.NETHERITE_SWORD);
        ItemStack b = a.copy();
        assertEquals(HackReports.fingerprint(a), HackReports.fingerprint(b));
        assertNotEquals(HackReports.fingerprint(a), HackReports.fingerprint(new ItemStack(Items.DIAMOND_SWORD)));
        assertTrue(HackReports.fingerprint(a).matches("[0-9a-f]{40}"));
    }

    @Test
    @DisplayName("Unbreakable and provenance holder change the fingerprint")
    void unbreakableAndProvenanceCount() {
        ItemStack plain = new ItemStack(Items.NETHERITE_CHESTPLATE);
        ItemStack unbreakable = plain.copy();
        unbreakable.set(DataComponents.UNBREAKABLE, new Unbreakable(true));
        assertNotEquals(HackReports.fingerprint(plain), HackReports.fingerprint(unbreakable));

        ItemStack held = plain.copy();
        CustomData.update(DataComponents.CUSTOM_DATA, held, tag -> {
            CompoundTag p = new CompoundTag();
            p.putUUID("who", UUID.fromString("e73b1fbb-0000-0000-0000-000000000001"));
            p.putLong("day", 20385L);
            tag.put("dungeontrain_provenance", p);
        });
        assertNotEquals(HackReports.fingerprint(plain), HackReports.fingerprint(held));
    }

    @Test
    @DisplayName("Marking an item verified does not change its fingerprint")
    void verifiedKeepsFingerprint() {
        ItemStack s = new ItemStack(Items.NETHERITE_HELMET);
        String before = HackReports.fingerprint(s);
        assertFalse(HackVerified.isVerified(s));
        HackVerified.mark(s, 42L);
        assertTrue(HackVerified.isVerified(s));
        assertEquals(before, HackReports.fingerprint(s));
    }

    @Test
    @DisplayName("Comments are trimmed and capped")
    void clip() {
        assertEquals("", HackReports.clip(null, 5));
        assertEquals("abc", HackReports.clip("  abc  ", 5));
        assertEquals("abcde", HackReports.clip("abcdefgh", 5));
    }

    private static ItemStack flagged(long at, String id) {
        ItemStack s = new ItemStack(Items.NETHERITE_SWORD);
        CustomData.update(DataComponents.CUSTOM_DATA, s, tag -> {
            CompoundTag f = new CompoundTag();
            f.putString("id", id);
            f.putLong("at", at);
            tag.put("dungeontrain_hacked", f);
        });
        return s;
    }

    @Test
    @DisplayName("A flagged item's incident key is the flag's id")
    void incidentKeyUsesFlagId() {
        ItemStack s = flagged(1000L, "abcdef0123456789abcdef0123456789");
        assertEquals("abcdef0123456789abcdef0123456789", HackReports.incidentKey(s));
        ItemStack plain = new ItemStack(Items.NETHERITE_SWORD);
        assertEquals(HackReports.fingerprint(plain), HackReports.incidentKey(plain));
    }

    @Test
    @DisplayName("An unflagged hacked item keys by the id the detection would freeze")
    void incidentKeyUsesDetectionIdBeforeFlag() {
        ItemStack s = new ItemStack(Items.NETHERITE_CHESTPLATE);
        s.set(DataComponents.UNBREAKABLE, new Unbreakable(true));
        String key = HackReports.incidentKey(s);
        assertEquals(games.brennan.dungeontrain.provenance.HackedItem.contentId(s), key);
        assertTrue(key.matches("[0-9a-f]{32}"));
    }

    @Test
    @DisplayName("Reported within the hour sets the flag's rep once; later or unflagged does not")
    void reportedInGrace() {
        long at = 1_000_000L;
        ItemStack s = flagged(at, "x");
        assertTrue(HackReports.markReportedInGrace(s, "Zantek2", at + HackReports.GRACE_MS));
        assertFalse(HackReports.markReportedInGrace(s, "Other", at + 10));
        assertEquals("Zantek2", s.get(DataComponents.CUSTOM_DATA).copyTag().getCompound("dungeontrain_hacked").getString("rep"));
        assertEquals("x", HackReports.incidentKey(s));

        assertFalse(HackReports.markReportedInGrace(flagged(at, "y"), "Late", at + HackReports.GRACE_MS + 1));
        assertFalse(HackReports.markReportedInGrace(new ItemStack(Items.NETHERITE_SWORD), "None", at));
    }

    @Test
    @DisplayName("A report carries a held item only when it is flagged, or when the server offered it on the prompt")
    void attachesOnlyFlaggedOrPrompted() {
        ItemStack plain = new ItemStack(Items.STICK);
        java.util.function.Predicate<ItemStack> never = s -> false;
        java.util.function.Predicate<ItemStack> offered = s -> true;
        assertTrue(HackReports.attached(plain, "command", offered).isEmpty());
        assertTrue(HackReports.attached(plain, "bug", offered).isEmpty());
        assertTrue(HackReports.attached(plain, "prompt", never).isEmpty(), "a client saying prompt proves nothing");
        assertTrue(HackReports.attached(plain, "prompt", null).isEmpty());
        assertSame(plain, HackReports.attached(plain, "prompt", offered));
        ItemStack flagged = new ItemStack(Items.NETHERITE_SWORD);
        CompoundTag f = new CompoundTag();
        f.putString("id", "aaaabbbbccccddddeeeeffff00001111");
        CompoundTag root = new CompoundTag();
        root.put(HackReports.FLAG_TAG, f);
        flagged.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        assertSame(flagged, HackReports.attached(flagged, "command", never));
        assertSame(flagged, HackReports.attached(flagged, "prompt", never));
        assertTrue(HackReports.attached(ItemStack.EMPTY, "prompt", offered).isEmpty());
    }

    @Test
    @DisplayName("Only DT's bug question answered Hack counts as a hack answer")
    void hackBugAnswer() {
        java.util.List<String> opts = java.util.List.of("Train Vanished", "Lag", "Hack Report", "Other", "No");
        assertTrue(HackReports.isHackBugAnswer("dungeontrain:bug_report", opts, 2));
        assertFalse(HackReports.isHackBugAnswer("dungeontrain:bug_report", opts, 3));
        assertFalse(HackReports.isHackBugAnswer("dungeontrain:bug_report", opts, 9));
        assertFalse(HackReports.isHackBugAnswer("dungeontrain:other", opts, 2));
    }

    @Test
    @DisplayName("Bug options are labelled by name; every option in bug_report.json has a slug key")
    void bugOptionKeysByName() throws Exception {
        assertEquals("discordpresence.survey.q.bug_report.opt.hack_report", BugOptionLabels.key("Hack Report"));
        assertEquals("discordpresence.survey.q.bug_report.opt.train_vanished", BugOptionLabels.key("Train Vanished"));
        assertEquals("discordpresence.survey.q.other.option.1",
            ((net.minecraft.network.chat.contents.TranslatableContents) BugOptionLabels.component("dungeontrain:other", 1, "x").getContents()).getKey());
        com.google.gson.JsonObject survey = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(
            games.brennan.dungeontrain.RepoPaths.resources().resolve("data/dungeontrain/dp_surveys/bug_report.json"))).getAsJsonObject();
        java.util.List<String> keys = new java.util.ArrayList<>();
        survey.getAsJsonArray("options").forEach(o -> keys.add(BugOptionLabels.key(o.getAsString())));
        assertTrue(keys.contains(BugOptionLabels.key(HackReports.HACK_OPTION)));
        for (java.nio.file.Path lang : java.nio.file.Files.newDirectoryStream(
                games.brennan.dungeontrain.RepoPaths.resources().resolve("assets/discordpresence/lang"), "*.json")) {
            com.google.gson.JsonObject j = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(lang)).getAsJsonObject();
            for (String k : keys) assertTrue(j.has(k), lang + " lacks " + k);
        }
    }

    @Test
    @DisplayName("An offered item skips the limits once, never twice")
    void offeredItemAnsweredOnce() {
        CompoundTag data = new CompoundTag();
        assertTrue(HackReports.firstAnswerFor(data, "a"));
        assertFalse(HackReports.firstAnswerFor(data, "a"));
        assertTrue(HackReports.firstAnswerFor(data, "b"));
        for (int i = 0; i < HackReports.MAX_PROMPTED + 10; i++) HackReports.firstAnswerFor(data, "k" + i);
        assertEquals(HackReports.MAX_PROMPTED,
            data.getList(HackReports.ANSWERED_TAG, net.minecraft.nbt.Tag.TAG_STRING).size());
    }

    @Test
    @DisplayName("The try-again line goes at most once a minute per player")
    void busyLineThrottled() {
        UUID who = UUID.randomUUID();
        assertTrue(HackReportReply.busyDue(who, 1_000L));
        assertFalse(HackReportReply.busyDue(who, 1_000L + HackReportReply.BUSY_EVERY_MS - 1));
        assertTrue(HackReportReply.busyDue(who, 1_000L + HackReportReply.BUSY_EVERY_MS));
        assertTrue(HackReportReply.busyDue(UUID.randomUUID(), 1_000L));
        assertFalse(HackReportReply.busyDue(null, 1_000L));
    }

    @Test
    @DisplayName("Prompts held for the relay are capped per player and keep each item once")
    void heldPromptsCapped() {
        java.util.UUID who = java.util.UUID.randomUUID();
        for (int i = 0; i < HackReports.MAX_HELD_PROMPTS + 5; i++) HackReports.holdPrompt(who, "k" + i);
        HackReports.holdPrompt(who, "k0");
        assertEquals(HackReports.MAX_HELD_PROMPTS, HackReports.heldPrompts(who).size());
    }

    @Test
    @DisplayName("Picked items nothing flagged are named after the comment, within the comment limit")
    void withPickedNamesThem() {
        assertEquals("[Picked, not flagged: minecraft:dirt x64]",
            HackReports.withPicked("", java.util.List.of("minecraft:dirt x64")));
        assertEquals("dupes [Picked, not flagged: a, b]", HackReports.withPicked("dupes", java.util.List.of("a", "b")));
        String long_ = "x".repeat(HackReports.MAX_COMMENT);
        assertEquals(HackReports.MAX_COMMENT, HackReports.withPicked(long_, java.util.List.of("a")).length());
    }

    @Test
    @DisplayName("A report names a language-system item in English and keeps a custom name as written")
    void itemNameEnglishOrAsWritten() {
        assertEquals("Netherite Sword", HackReports.itemJson(new ItemStack(Items.NETHERITE_SWORD), null).get("name").getAsString());
        ItemStack named = new ItemStack(Items.NETHERITE_SWORD);
        named.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("独角兽，哀悼之刃"));
        assertEquals("独角兽，哀悼之刃", HackReports.itemJson(named, null).get("name").getAsString());
    }
}
