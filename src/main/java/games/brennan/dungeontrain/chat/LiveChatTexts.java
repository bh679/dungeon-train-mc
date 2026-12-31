package games.brennan.dungeontrain.chat;

import games.brennan.dungeontrain.net.relay.LiveFeedClient.Honour;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Left;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * What the Live chat says about a death and the flowers planted for it, for both sides: the chat prints it on the
 * client, the book of flowers ({@code narrative.FlowerTributeBook}) is written on the server.
 */
public final class LiveChatTexts {

    /** "%s while watching the stream". */
    public static final String VIEWER_DIED_KEY = "chat.dungeontrain.live.viewer_died";
    /** "%s while streaming": the streamer's own death. */
    public static final String STREAMER_DIED_KEY = "chat.dungeontrain.live.streamer_died";
    /** What an emoji for the streamer's train is answered with ({@code live-chat-plants.js} says the same on the website). */
    public static final String PLANT_KEY = "chat.dungeontrain.live_plant.";
    private static final String HONOUR_KEY = "chat.dungeontrain.live_honour.";
    /** How many of each the lang files hold; the relay picks one of each ({@code live-chat-honour.js}, same order). */
    public static final int VERBS = 3;
    public static final int PHRASES = 7;
    /** The mushrooms of the {@code tribute_flowers} tag, by id or English name. The relay goes by the same words. */
    private static final Pattern MUSHROOM = Pattern.compile("shroom|fungus|toadstool|lucis.spore", Pattern.CASE_INSENSITIVE);

    private LiveChatTexts() {}

    /** The line a death is told with, by whose it was. */
    public static String diedKey(boolean streamer) {
        return streamer ? STREAMER_DIED_KEY : VIEWER_DIED_KEY;
    }

    /**
     * "Alice planted a Poppy to honour Steve": the opening holds the flower and the ending, each its own lang line.
     * {@code flower} is the flower as the reader will see it, {@code article} the words its English article is read
     * from. Null when the relay used words this build hasn't got. A mushroom's ending doubts that it is respect at all.
     */
    @Nullable
    public static MutableComponent tribute(Honour h, Component flower, String article) {
        if (h.verb() < 0 || h.verb() >= VERBS || h.phrase() < 0 || h.phrase() >= PHRASES) return null;
        return Component.translatable(HONOUR_KEY + "verb." + h.verb(), h.name(),
            Component.translatable(HONOUR_KEY + (startsWithVowel(article) ? "flower.an" : "flower.a"), flower),
            Component.translatable(HONOUR_KEY + (isMushroom(h) ? "mushroom_phrase." : "phrase.") + h.phrase(), h.target()));
    }

    /** "You plant a rose down the line." */
    public static Component planted(ChatSpawn spawn) {
        String verb = switch (spawn.kind()) {
            case PLANT -> "plant";
            case POTTED, PROP -> "place";
            case MOB -> "send";
        };
        return Component.translatable(PLANT_KEY + verb, Component.translatable(spawn.nameKey()));
    }

    /** "The next snowman can come in 3 min 20 s.", rounded up so it is never too soon. */
    public static Component nextSnowman(long ms) {
        int seconds = (int) Math.max(1, Math.ceilDiv(ms, 1000L));
        int min = seconds / 60;
        int s = seconds % 60;
        Component time = min == 0 ? Component.translatable(PLANT_KEY + "time.s", s)
            : s == 0 ? Component.translatable(PLANT_KEY + "time.min", min) : Component.translatable(PLANT_KEY + "time.min_s", min, s);
        return Component.translatable(PLANT_KEY + "snowman", time);
    }

    /** "Tia, Noah and 2 more have left something ahead of you.", or of the streamer when {@code you} are not them. */
    public static MutableComponent left(Left left, boolean you) {
        int total = left.names().size() + left.more();
        String key = PLANT_KEY + "left." + (total == 1 ? "one" : "many");
        Component who = whoLeft(left);
        return you ? Component.translatable(key + "_you", who) : Component.translatable(key, who, left.target());
    }

    private static Component whoLeft(Left left) {
        if (left.names().isEmpty()) {
            return left.more() == 1 ? Component.translatable(PLANT_KEY + "someone") : Component.translatable(PLANT_KEY + "people", left.more());
        }
        List<Component> parts = new ArrayList<>();
        left.names().forEach(name -> parts.add(Component.literal(name)));
        if (left.more() > 0) parts.add(Component.translatable(PLANT_KEY + "more", left.more()));
        Component last = parts.removeLast();
        if (parts.isEmpty()) return last;
        MutableComponent first = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) first.append(Component.translatable(PLANT_KEY + "comma"));
            first.append(parts.get(i));
        }
        return Component.translatable(PLANT_KEY + "and", first, last);
    }

    /** Whether {@code h} was paid with a mushroom, by its lang key, or by its name when the relay kept no key. */
    public static boolean isMushroom(Honour h) {
        return MUSHROOM.matcher(h.flowerKey() == null ? h.flower() : h.flowerKey()).find();
    }

    /** Which English article a flower takes; other languages word both lines the same. */
    public static boolean startsWithVowel(String s) {
        return !s.isEmpty() && "aeiouAEIOU".indexOf(s.charAt(0)) >= 0;
    }

    /** The message with every style (click, hover, colour) dropped: only its words and their keys are left. */
    public static MutableComponent plain(Component c) {
        MutableComponent out;
        if (c.getContents() instanceof TranslatableContents t) {
            Object[] args = t.getArgs();
            Object[] bare = new Object[args.length];
            for (int i = 0; i < args.length; i++) {
                bare[i] = args[i] instanceof Component arg ? plain(arg) : String.valueOf(args[i]);
            }
            out = Component.translatableWithFallback(t.getKey(), t.getFallback(), bare);
        } else if (c.getContents() instanceof PlainTextContents p) {
            out = Component.literal(p.text());
        } else {
            return Component.literal(c.getString()); // anything exotic (score, selector, nbt) travels as the words it shows
        }
        for (Component sibling : c.getSiblings()) out.append(plain(sibling));
        return out;
    }
}
