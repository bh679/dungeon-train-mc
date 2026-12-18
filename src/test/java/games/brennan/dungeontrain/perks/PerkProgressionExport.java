package games.brennan.dungeontrain.perks;

import games.brennan.dungeonperks.perks.*;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Every perk's numbers rank by rank, for the website's Progression tab (dp-relay perks page). The values
 * come from {@link PerkStats}, the same functions the in-game details bar calls, so the table can't say
 * something the perk doesn't do. Written to {@code docs/perks/progression.json};
 * {@code PerkProgressionExportTest} fails when that file is stale, and {@code perks-tree-sync.yml}
 * pushes it to the relay on merge.
 *
 * <p>Per stat: one value per rank 0..{@link #MAX_RANK} — a number in the stat's unit, an English string
 * (a {@link PerkStats.Text}), {@code {"or":[a,b]}}, {@code {"v","u","s"}} for a number in another unit, or
 * null where the stat is hidden. Costs: what each rank
 * costs in Cosmic Perk Points ({@link PerkRankCost}) and the Advancement Point unlock rules
 * ({@link PerkUnlocks}, {@link PerkDef#unlockCostFor}).</p>
 */
final class PerkProgressionExport {

    static final int MAX_RANK = 100;
    /** Ranks of cost listed: enough for every perk at {@link #MAX_RANK} and more held elsewhere. */
    static final int COST_RANKS = 400;
    static final String OUTPUT = "docs/perks/progression.json";
    private static final String STAT_KEY = "gui.dungeontrain.perks.stat.";
    private static final Gson GSON = new Gson();

    private PerkProgressionExport() {}

    /** The whole file, deterministic for a given code + tree.json + en_us.json. */
    static String render() throws Exception {
        BuiltPerks.bootstrap();
        PerkTree tree;
        try (InputStream in = games.brennan.dungeontrain.trainperks.host.TrainPerksHost.class.getResourceAsStream("/data/dungeontrain/perks/tree.json")) {
            tree = PerkTreeLoader.parse(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        Language previous = Language.getInstance();
        Language.inject(english());
        try {
            return write(tree);
        } finally {
            Language.inject(previous);
        }
    }

    private static String write(PerkTree tree) {
        StringBuilder out = new StringBuilder();
        out.append("{\n");
        out.append("  \"schema\": 1,\n");
        out.append("  \"note\": ").append(str("Generated from PerkStats by PerkProgressionExport; do not edit. Regenerate: ./gradlew test --tests '*PerkProgressionExportTest' -PwritePerkProgression")).append(",\n");
        out.append("  \"maxRank\": ").append(MAX_RANK).append(",\n");
        out.append("  \"units\": {");
        List<String> units = new ArrayList<>();
        for (PerkStats.Unit u : PerkStats.Unit.values()) {
            String key = STAT_KEY + "unit." + u.key();
            Language lang = Language.getInstance();
            units.add(str(u.key()) + ": " + str(lang.has(key) ? lang.getOrDefault(key) : "%s"));
        }
        out.append(String.join(", ", units)).append("},\n");
        out.append("  \"orFormat\": ").append(str(Language.getInstance().getOrDefault(STAT_KEY + "or", "%1$s or %2$s"))).append(",\n");
        out.append("  \"costs\": {\n");
        out.append("    \"perkPointsPerRank\": ").append(costs()).append(",\n");
        out.append("    \"unlockCostByTier\": {");
        List<String> tiers = new ArrayList<>();
        for (int t = PerkDef.MIN_TIER; t <= PerkDef.MAX_TIER; t++) tiers.add(str(Integer.toString(t)) + ": " + PerkDef.unlockCostFor(t));
        out.append(String.join(", ", tiers)).append("},\n");
        out.append("    \"unlockStep\": ").append(PerkUnlocks.STEP).append(",\n");
        out.append("    \"spentPerStep\": ").append(PerkUnlocks.SPENT_PER_STEP).append("\n");
        out.append("  },\n");
        out.append("  \"classes\": [\n");
        List<String> classes = new ArrayList<>();
        for (PerkTree.PerkClass c : tree.classes()) {
            classes.add("    {\"id\": " + str(c.id()) + ", \"name\": " + str(c.name()) + ", \"color\": " + str(String.format("#%06x", c.colour() & 0xFFFFFF)) + "}");
        }
        out.append(String.join(",\n", classes)).append("\n  ],\n");
        out.append("  \"perks\": [\n");
        List<String> perks = new ArrayList<>();
        for (PerkTree.Perk p : tree.perks()) {
            if (p.isRoot()) continue;
            perks.add(perk(p));
        }
        out.append(String.join(",\n", perks)).append("\n  ]\n");
        out.append("}\n");
        return out.toString();
    }

    private static String costs() {
        List<String> c = new ArrayList<>(COST_RANKS);
        for (int i = 0; i < COST_RANKS; i++) c.add(Integer.toString(PerkRankCost.nextCost(i)));
        return "[" + String.join(", ", c) + "]";
    }

    private static String perk(PerkTree.Perk p) {
        boolean built = BuiltPerks.isBuilt(p.id());
        StringBuilder s = new StringBuilder();
        s.append("    {\"id\": ").append(str(p.id()))
            .append(", \"name\": ").append(str(p.name()))
            .append(", \"cls\": ").append(p.cls() == null ? "null" : str(p.cls()))
            .append(", \"tier\": ").append(p.tier())
            .append(", \"built\": ").append(built)
            .append(", \"stats\": [");
        List<String> stats = new ArrayList<>();
        if (built) for (PerkStats.Stat st : PerkStats.of(p.id())) stats.add(stat(st));
        if (!stats.isEmpty()) s.append("\n").append(String.join(",\n", stats)).append("\n    ");
        s.append("]}");
        return s.toString();
    }

    private static String stat(PerkStats.Stat st) {
        String unit = null;
        Boolean signed = null;
        List<String> values = new ArrayList<>(MAX_RANK + 1);
        List<String> labels = new ArrayList<>(MAX_RANK + 1);
        boolean labelsVary = false;
        String firstLabel = null;
        for (int r = 0; r <= MAX_RANK; r++) {
            PerkStats.Value v = st.valueAt(r);
            for (PerkStats.Num n : nums(v)) {
                if (unit == null) {
                    unit = n.unit().key();
                    signed = n.signed();
                }
            }
            values.add(value(v, unit, Boolean.TRUE.equals(signed)));
            // A hidden value's label is never shown (and can read "Luck enchantment.level.0"): leave it out.
            if (v == null) {
                labels.add("null");
                continue;
            }
            String label = Component.translatable(STAT_KEY + st.id(), st.labelArgsAt(r)).getString();
            if (firstLabel == null) firstLabel = label;
            else if (!label.equals(firstLabel)) labelsVary = true;
            labels.add(str(label));
        }
        if (firstLabel == null) firstLabel = Component.translatable(STAT_KEY + st.id(), st.labelArgsAt(MAX_RANK)).getString();
        StringBuilder s = new StringBuilder();
        s.append("      {\"id\": ").append(str(st.id()))
            .append(", \"label\": ").append(str(firstLabel))
            .append(", \"unit\": ").append(unit == null ? "null" : str(unit))
            .append(", \"signed\": ").append(Boolean.TRUE.equals(signed))
            .append(", \"stepped\": ").append(st.stepped());
        if (labelsVary) s.append(",\n       \"labels\": [").append(String.join(", ", labels)).append("]");
        s.append(",\n       \"values\": [").append(String.join(", ", values)).append("]}");
        return s.toString();
    }

    private static List<PerkStats.Num> nums(PerkStats.Value v) {
        if (v instanceof PerkStats.Num n) return List.of(n);
        if (v instanceof PerkStats.Or or) {
            List<PerkStats.Num> out = new ArrayList<>(nums(or.first()));
            out.addAll(nums(or.second()));
            return out;
        }
        return List.of();
    }

    /**
     * A value in the stat's own unit is a bare number; one in another unit (Standless Brewing's refuel
     * goes from seconds to minutes) carries it: {@code {"v": 2, "u": "minutes", "s": false}}.
     */
    private static String value(PerkStats.Value v, String unit, boolean signed) {
        if (v == null) return "null";
        if (v instanceof PerkStats.Num n) {
            if (n.unit().key().equals(unit) && n.signed() == signed) return number(n.value());
            return "{\"v\": " + number(n.value()) + ", \"u\": " + str(n.unit().key()) + ", \"s\": " + n.signed() + "}";
        }
        if (v instanceof PerkStats.Text t) return str(t.text().getString());
        if (v instanceof PerkStats.Or or) return "{\"or\": [" + value(or.first(), unit, signed) + ", " + value(or.second(), unit, signed) + "]}";
        throw new IllegalStateException("unknown stat value " + v);
    }

    /** Rounded to 4 places, whole numbers without a decimal point, so the file is stable and small. */
    static String number(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) throw new IllegalStateException("not a number: " + v);
        double r = Math.round(v * 10000.0) / 10000.0;
        if (r == Math.rint(r) && Math.abs(r) < 1e15) return Long.toString((long) r);
        return java.math.BigDecimal.valueOf(r).stripTrailingZeros().toPlainString();
    }

    private static String str(String s) {
        return GSON.toJson(s);
    }

    /** DT's en_us over vanilla's, as a {@link Language} so components resolve the way the game shows them. */
    private static Language english() throws Exception {
        Map<String, String> map = new HashMap<>();
        // Vanilla's lang is not on the unit-test classpath: its level numerals (Strength II, Luck I) by hand.
        String[] roman = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        for (int i = 0; i < roman.length; i++) map.put("enchantment.level." + (i + 1), roman[i]);
        load(map, "/assets/minecraft/lang/en_us.json");
        load(map, "/assets/dungeontrain/lang/en_us.json");
        return new Language() {
            @Override public String getOrDefault(String key, String fallback) { return map.getOrDefault(key, fallback); }
            @Override public boolean has(String key) { return map.containsKey(key); }
            @Override public boolean isDefaultRightToLeft() { return false; }
            @Override public FormattedCharSequence getVisualOrder(FormattedText text) { return FormattedCharSequence.EMPTY; }
        };
    }

    private static void load(Map<String, String> into, String resource) throws Exception {
        try (InputStream in = PerkProgressionExport.class.getResourceAsStream(resource)) {
            if (in == null) return;
            try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
                for (Map.Entry<String, JsonElement> e : o.entrySet()) into.put(e.getKey(), e.getValue().getAsString());
            }
        }
    }
}
