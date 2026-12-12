package games.brennan.dungeontrain.archivebot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.playermob.skin.PlayerMobSkin;
import games.brennan.playermob.skin.PlayerMobSkinRegistry;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Rolls the personal name every Archive Bot arrives with (shown on hover, like a villager's; a real name
 * tag overrides it). Pure: no level, registry or config access, so it is unit tested directly.
 *
 * <p>The entity calls {@link #roll(RandomSource)} once, server side, when it is first added to a level
 * without a custom name, with a {@link RandomSource} seeded from its UUID, and saves the result as its
 * vanilla {@code CustomName}. The name therefore never re-rolls.</p>
 *
 * <p>Six patterns, tuned by ear with Brennan (2026-12-12):</p>
 * <ul>
 *   <li>Arch + vowel + (coda) + ending, 35%: Archibald, Archiley</li>
 *   <li>letter + (letter) + MO, ALL CAPS, 27%: KMO, TKMO, KERMO</li>
 *   <li>Archive + (coda) + ending, 18%: Archivus, Archivebot</li>
 *   <li>Read / Scan + vowel + (coda) + ending, and Cata + (coda) + ending, 20% together: Readivon,
 *       Scanilton, Catalina</li>
 * </ul>
 * <p>1 bot in 50 instead borrows a name from the PlayerMob skin pool, the names PlayerMobs wear.</p>
 * <p>Each pattern sometimes takes one rarer extra vowel + coda before its ending. Rolls that read badly,
 * or that hit the blocklist, are re-rolled.</p>
 */
public final class ArchiveBotNames {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Used only if every re-roll is rejected, which the tables make practically impossible. */
    static final String FALLBACK = "Archie";
    static final int MAX_ATTEMPTS = 30;
    /** 1 bot in this many borrows a name from the PlayerMob name pool instead (Brennan, 2026-12-12). */
    static final int PLAYER_MOB_NAME_ONE_IN = 50;
    /** The archive screen's nameplate fits 20 characters. */
    static final int MAX_NAME_LENGTH = 20;

    record Weighted(String value, int weight) {
    }

    enum Kind {
        ARCH, ARCHIVE, MO, READ, SCAN, CATA
    }

    record KindWeight(Kind kind, int weight, double extraSyllableChance) {
    }

    /** Out of 300: Arch 35%, Archive 18%, MO 27%, Read/Scan/Cata 6.67% each. */
    static final List<KindWeight> PATTERNS = List.of(
            new KindWeight(Kind.ARCH, 105, 0.10),
            new KindWeight(Kind.ARCHIVE, 54, 0.15),
            new KindWeight(Kind.MO, 81, 0.20),
            new KindWeight(Kind.READ, 20, 0.10),
            new KindWeight(Kind.SCAN, 20, 0.10),
            new KindWeight(Kind.CATA, 20, 0.10));

    static final List<Weighted> VOWELS = List.of(
            w("a", 10), w("e", 10), w("i", 20), w("o", 10), w("u", 6),
            w("y", 2), w("ae", 1), w("ou", 1), w("io", 1), w("ea", 1));

    static final List<Weighted> CODAS = List.of(
            w("", 30), w("b", 5), w("d", 5), w("l", 8), w("m", 6), w("n", 8), w("p", 4), w("r", 8),
            w("s", 5), w("v", 5), w("x", 3),
            w("th", 2), w("nd", 2), w("ck", 1), w("lt", 1), w("rk", 1), w("sh", 1), w("ff", 1), w("z", 1));

    static final List<String> ENDINGS = List.of(
            "e", "o", "ie", "y", "us", "ix", "el", "on", "er", "ald", "ette", "ius", "ley", "bo", "ster",
            "ton", "ina", "wick");

    static final List<String> ARCHIVE_ENDINGS = List.of(
            "o", "y", "ie", "us", "ius", "ette", "ster", "ton", "ly", "x", "bot", "ina");

    /** No B (BMO), no vowels, H or M (HMO, MMO); Q and X are hard to say in pairs. */
    static final String MO_LETTERS = "CDFGJKLNPRSTVWZ";
    static final double MO_SECOND_LETTER_CHANCE = 0.4;

    static final Set<String> BLOCK_EXACT = Set.of(
            "BMO", "BEMO", "BEEMO", "GMO", "HMO", "MMO", "EMO", "HOMO", "DEMO", "MEMO", "COMO", "PMO", "SMO");

    static final List<String> BLOCK_SUBSTRINGS = List.of(
            "ass", "cum", "fag", "nig", "sex", "tit", "piss", "shit", "fuk", "fuck", "cock", "dick", "slut",
            "anal", "rape", "porn", "wank", "kkk", "nazi", "cunt", "twat", "jizz", "homo", "gay", "kike",
            "spic", "coon", "retard");

    static final List<String> VOWEL_CLASHES = List.of(
            "iie", "aie", "uie", "oie", "eie", "iio", "uo", "uu", "ii", "ee", "aa", "oo", "ao", "eo",
            "ioi", "oue", "yie", "yi", "iy", "aei", "eai", "iou", "ouo", "eae");

    static final List<String> MO_VOWEL_CLASHES = List.of("uo", "ii", "ee", "aa", "oo");

    private static final Pattern THREE_CONSONANTS = Pattern.compile("[bcdfgklmnprstvxz]{3}");
    private static final Pattern CLUSTER_ALLOWED_ENDING = Pattern.compile("(ster|ld)$");
    private static final Pattern CONSONANT_X_END = Pattern.compile("[bcdfgklmnprstvz]x$");
    private static final Pattern DOUBLED_CONSONANT = Pattern.compile("([bcdfgklmnprstvxz])\\1");
    private static final Pattern CONSONANT_BOT_END = Pattern.compile("[bcdfghklmnprstvxz]bot$");

    /**
     * The Live Eye's baked {@code hard} and {@code word} terms (3+ letters), so a name can never spell a
     * term moderation already knows. Read once from the jar; a missing or broken file leaves only the
     * lists above, logged, never thrown.
     */
    static final String LIVE_WORDS_RESOURCE = "/assets/dungeontrain/moderation/live_words.json";
    static final List<String> LIVE_WORD_TERMS = loadLiveWordTerms();

    private ArchiveBotNames() {
    }

    private static List<String> loadLiveWordTerms() {
        try (InputStream in = ArchiveBotNames.class.getResourceAsStream(LIVE_WORDS_RESOURCE)) {
            if (in == null) {
                LOGGER.warn("Archive Bot names: {} missing, using built-in blocklist only", LIVE_WORDS_RESOURCE);
                return List.of();
            }
            JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            List<String> terms = new ArrayList<>();
            for (String bucket : List.of("hard", "word")) {
                JsonArray array = json.getAsJsonArray(bucket);
                if (array == null) {
                    continue;
                }
                for (JsonElement term : array) {
                    String t = term.getAsString().toLowerCase(Locale.ROOT).trim();
                    if (t.length() >= 3 && t.chars().allMatch(Character::isLetter)) {
                        terms.add(t);
                    }
                }
            }
            return List.copyOf(terms);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Archive Bot names: could not read {}, using built-in blocklist only", LIVE_WORDS_RESOURCE, e);
            return List.of();
        }
    }

    /** The bot's name as a literal component, ready for {@code setCustomName}. Never translated. */
    public static Component roll(RandomSource rng) {
        return Component.literal(rollString(rng, ArchiveBotNames::playerMobName));
    }

    /**
     * The bot's name as a plain string, drawing the 1-in-{@value #PLAYER_MOB_NAME_ONE_IN} borrowed name
     * from {@code playerMobPool} (the PlayerMob skin pool in play, a fake in tests). An empty, blank,
     * over-long or blocked pool name falls through to the generator, so a bot is always named.
     */
    static String rollString(RandomSource rng, Function<RandomSource, Optional<String>> playerMobPool) {
        if (rng.nextInt(PLAYER_MOB_NAME_ONE_IN) == 0) {
            Optional<String> borrowed = playerMobPool.apply(rng)
                    .map(String::trim)
                    .filter(ArchiveBotNames::isAcceptableBorrowedName);
            if (borrowed.isPresent()) {
                return borrowed.get();
            }
        }
        return rollString(rng);
    }

    /** The same PlayerMob skin pool PlayerMobs take their names from (PlayerMob is a required dependency). */
    private static Optional<String> playerMobName(RandomSource rng) {
        return PlayerMobSkinRegistry.pickRandom(rng).map(PlayerMobSkin::displayName);
    }

    static boolean isAcceptableBorrowedName(String name) {
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            return false;
        }
        String low = name.toLowerCase(Locale.ROOT);
        return BLOCK_SUBSTRINGS.stream().noneMatch(low::contains) && LIVE_WORD_TERMS.stream().noneMatch(low::contains);
    }

    /** A generated name only (no borrowed PlayerMob name); deterministic for a given random sequence. */
    static String rollString(RandomSource rng) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            Candidate candidate = candidate(rng);
            if (isAcceptable(candidate.kind(), candidate.name())) {
                return candidate.name();
            }
        }
        return FALLBACK;
    }

    record Candidate(Kind kind, String name) {
    }

    static Candidate candidate(RandomSource rng) {
        KindWeight pattern = pickPattern(rng);
        String extra = rng.nextDouble() < pattern.extraSyllableChance() ? syllable(rng) : "";
        String name = switch (pattern.kind()) {
            case ARCH -> "Arch" + pick(rng, VOWELS) + pick(rng, CODAS) + extra + oneOf(rng, ENDINGS);
            case ARCHIVE -> extra.isEmpty()
                    ? "Archive" + pick(rng, CODAS) + oneOf(rng, ARCHIVE_ENDINGS)
                    : "Archiv" + extra + oneOf(rng, ARCHIVE_ENDINGS);
            case READ -> "Read" + pick(rng, VOWELS) + pick(rng, CODAS) + extra + oneOf(rng, ENDINGS);
            case SCAN -> "Scan" + pick(rng, VOWELS) + pick(rng, CODAS) + extra + oneOf(rng, ENDINGS);
            case CATA -> "Cata" + pick(rng, CODAS) + extra + oneOf(rng, ENDINGS);
            case MO -> moName(rng, extra);
        };
        return new Candidate(pattern.kind(), name);
    }

    private static String moName(RandomSource rng, String extra) {
        char first = MO_LETTERS.charAt(rng.nextInt(MO_LETTERS.length()));
        String second = extra.isEmpty() && rng.nextDouble() < MO_SECOND_LETTER_CHANCE
                ? String.valueOf(MO_LETTERS.charAt(rng.nextInt(MO_LETTERS.length())))
                : "";
        return (first + second + extra + "MO").toUpperCase(Locale.ROOT);
    }

    /** The rarer extra part: a vowel and a non-empty coda. */
    private static String syllable(RandomSource rng) {
        return pick(rng, VOWELS) + pick(rng, CODAS.stream().filter(c -> !c.value().isEmpty()).toList());
    }

    static boolean isAcceptable(Kind kind, String name) {
        String low = name.toLowerCase(Locale.ROOT);
        if (BLOCK_EXACT.contains(name.toUpperCase(Locale.ROOT))) {
            return false;
        }
        if (BLOCK_SUBSTRINGS.stream().anyMatch(low::contains) || LIVE_WORD_TERMS.stream().anyMatch(low::contains)) {
            return false;
        }
        if (kind == Kind.MO) {
            String middle = low.length() > 3 ? low.substring(1, low.length() - 2) : "";
            if (MO_VOWEL_CLASHES.stream().anyMatch(middle::contains)) {
                return false;
            }
        } else {
            String afterPrefix = low.substring(3);
            if (VOWEL_CLASHES.stream().anyMatch(afterPrefix::contains)) {
                return false;
            }
            if (THREE_CONSONANTS.matcher(low.substring(4)).find() && !CLUSTER_ALLOWED_ENDING.matcher(low).find()) {
                return false;
            }
        }
        if (CONSONANT_X_END.matcher(low).find()
                || DOUBLED_CONSONANT.matcher(low.length() > 4 ? low.substring(4) : "").find()
                || CONSONANT_BOT_END.matcher(low).find()
                || low.contains("mly")) {
            return false;
        }
        return !low.startsWith("archivev");
    }

    private static KindWeight pickPattern(RandomSource rng) {
        int total = PATTERNS.stream().mapToInt(KindWeight::weight).sum();
        double r = rng.nextDouble() * total;
        for (KindWeight pattern : PATTERNS) {
            if (r < pattern.weight()) {
                return pattern;
            }
            r -= pattern.weight();
        }
        return PATTERNS.get(PATTERNS.size() - 1);
    }

    private static String pick(RandomSource rng, List<Weighted> table) {
        int total = table.stream().mapToInt(Weighted::weight).sum();
        double r = rng.nextDouble() * total;
        for (Weighted entry : table) {
            if (r < entry.weight()) {
                return entry.value();
            }
            r -= entry.weight();
        }
        return table.get(table.size() - 1).value();
    }

    private static String oneOf(RandomSource rng, List<String> values) {
        return values.get(rng.nextInt(values.size()));
    }

    private static Weighted w(String value, int weight) {
        return new Weighted(value, weight);
    }
}
