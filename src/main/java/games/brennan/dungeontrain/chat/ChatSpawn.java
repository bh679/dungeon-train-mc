package games.brennan.dungeontrain.chat;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An emoji the Live chat can send that turns up on the streamer's train, and what it may be there. The relay knows the
 * same emoji ({@code live-chat-regulars.js}). Vanilla ids only, so both sides and plain tests can read it.
 */
public enum ChatSpawn {
    ROSE(0x1F339, Kind.PLANT, "poppy"),
    TULIP(0x1F337, Kind.PLANT, "pink_tulip"),
    SUNFLOWER(0x1F33B, Kind.PLANT, "sunflower"),
    BLOSSOM(0x1F33C, Kind.PLANT, "oxeye_daisy"),
    CHERRY_BLOSSOM(0x1F338, Kind.PLANT, "pink_petals"),
    HIBISCUS(0x1F33A, Kind.PLANT, "allium"),
    HYACINTH(0x1FABB, Kind.PLANT, "cornflower"),
    LOTUS(0x1FAB7, Kind.PLANT, "white_tulip"),
    /** Not a wither rose: a viewer must not be able to hurt the streamer. */
    WILTED(0x1F940, Kind.PLANT, "dead_bush"),
    /** One of the flowers no other emoji gives. */
    BOUQUET(0x1F490, Kind.PLANT, "dandelion", "blue_orchid", "azure_bluet", "lily_of_the_valley", "red_tulip", "orange_tulip"),
    /** Before {@link #MUSHROOM}: its emoji starts with the same code point. */
    BROWN_MUSHROOM(0x1F344, Kind.PLANT, "brown_mushroom"),
    MUSHROOM(0x1F344, Kind.PLANT, "red_mushroom"),
    EVERGREEN(0x1F332, Kind.PLANT, "spruce_sapling"),
    CHRISTMAS_TREE(0x1F384, Kind.PLANT, "spruce_sapling"),
    DECIDUOUS(0x1F333, Kind.PLANT, "oak_sapling"),
    PALM(0x1F334, Kind.PLANT, "jungle_sapling"),
    HERB(0x1F33F, Kind.PLANT, "fern"),
    SEEDLING(0x1F331, Kind.PLANT, "short_grass"),
    /** The bamboo with paper strips on it. */
    BAMBOO(0x1F38B, Kind.PLANT, "bamboo"),
    /** The one that already stands in a pot. */
    POTTED_BAMBOO(0x1F38D, Kind.POTTED, "bamboo"),
    PUMPKIN(0x1F383, Kind.PROP, "pumpkin"),
    CANDLE(0x1F56F, Kind.PROP, "candle"),
    LANTERN(0x1F3EE, Kind.PROP, "lantern"),
    EGG(0x1F95A, Kind.PROP, "turtle_egg"),
    TURTLE(0x1F422, Kind.MOB, "turtle"),
    BEE(0x1F41D, Kind.MOB, "bee"),
    BAT(0x1F987, Kind.MOB, "bat"),
    FROG(0x1F438, Kind.MOB, "frog"),
    PARROT(0x1F99C, Kind.MOB, "parrot"),
    SNOWMAN(0x2603, Kind.MOB, "snow_golem"),
    SNOWMAN_NO_SNOW(0x26C4, Kind.MOB, "snow_golem");

    /** Where it goes. */
    public enum Kind {
        /** On dirt or grass, or in a pot when there is none near. */
        PLANT,
        /** In a pot on the floor. */
        POTTED,
        /** On the floor. */
        PROP,
        /** Comes alive with the carriage's own mobs. */
        MOB
    }

    private static final Pattern SHORTCODE = Pattern.compile(":([A-Za-z0-9_+-]{1,40}):");
    /** What follows a mushroom to make it the brown one: a joiner and a brown square. */
    private static final String BROWN = new StringBuilder().appendCodePoint(0x200D).appendCodePoint(0x1F7EB).toString();

    private final int emoji;
    private final Kind kind;
    private final List<String> ids;

    ChatSpawn(int emoji, Kind kind, String... ids) {
        this.emoji = emoji;
        this.kind = kind;
        this.ids = List.of(ids);
    }

    public Kind kind() {
        return kind;
    }

    /** The vanilla block (or entity, for a {@link Kind#MOB}) ids this may be, never empty. */
    public List<String> ids() {
        return ids;
    }

    /** The emoji itself, as typed. */
    public String emoji() {
        return Character.toString(emoji) + (this == BROWN_MUSHROOM ? BROWN : "");
    }

    /** What it is called to its sender, an object with its article ("a rose"); one lang line each. */
    public String nameKey() {
        return "chat.dungeontrain.live_plant.thing." + (isSnowman() ? SNOWMAN : this).name().toLowerCase(Locale.ROOT);
    }

    public boolean isSnowman() {
        return this == SNOWMAN || this == SNOWMAN_NO_SNOW;
    }

    /**
     * The first one in a chat line, or null. {@code shortcodes} gives the emoji a {@code :name:} (without colons)
     * stands for, or null.
     */
    @Nullable
    public static ChatSpawn firstIn(@Nullable String line, UnaryOperator<String> shortcodes) {
        if (line == null) return null;
        String text = spelledOut(line, shortcodes);
        for (int i = 0; i < text.length(); i += Character.charCount(text.codePointAt(i))) {
            ChatSpawn spawn = at(text, i);
            if (spawn != null) return spawn;
        }
        return null;
    }

    /** Whether a chat line is one or more of these and nothing else. */
    public static boolean isOnly(@Nullable String line, UnaryOperator<String> shortcodes) {
        if (firstIn(line, shortcodes) == null) return false;
        String text = spelledOut(line, shortcodes);
        for (int i = 0; i < text.length();) {
            ChatSpawn spawn = at(text, i);
            int cp = text.codePointAt(i);
            if (spawn == null && !Character.isWhitespace(cp) && !isJoiner(cp)) return false;
            i += spawn == BROWN_MUSHROOM ? spawn.emoji().length() : Character.charCount(cp);
        }
        return true;
    }

    /** What some keyboards add around an emoji. */
    private static boolean isJoiner(int cp) {
        return cp == 0xFE0E || cp == 0xFE0F || cp == 0x200D;
    }

    private static String spelledOut(String line, UnaryOperator<String> shortcodes) {
        return SHORTCODE.matcher(line).replaceAll(m -> {
            String emoji = shortcodes.apply(m.group(1));
            return Matcher.quoteReplacement(emoji == null ? m.group() : emoji);
        });
    }

    @Nullable
    private static ChatSpawn at(String text, int i) {
        int cp = text.codePointAt(i);
        boolean brown = text.startsWith(BROWN, i + Character.charCount(cp));
        for (ChatSpawn spawn : values()) {
            if (spawn.emoji == cp && (spawn != BROWN_MUSHROOM || brown)) return spawn;
        }
        return null;
    }
}
