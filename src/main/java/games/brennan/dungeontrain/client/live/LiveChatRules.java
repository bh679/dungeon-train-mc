package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.client.chat.emoji.EmojiText;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.relay.LiveFeedClient;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.ChatLine;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Source;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Via;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * The pure rules behind {@link LiveChatBridge}: who is in the stream's chat room (Discord, Twitch and
 * other worlds), which lines to show, and how a line reads. No Minecraft state — everything comes in
 * as arguments.
 */
public final class LiveChatRules {

    public static final String PREFIX_KEY = "chat.dungeontrain.live_chat.prefix";
    public static final String CONNECTED_KEY = "chat.dungeontrain.live_chat.connected";
    public static final String PATH_KEY = "chat.dungeontrain.live_chat.path";
    /** The tip after a line sent by looking at a placed TV ({@link LiveTvLook}). */
    public static final String WEAR_TV_TIP_KEY = "chat.dungeontrain.live_chat.wear_tv_tip";
    /** Longest line the bridge sends; the relay caps at the same length. */
    public static final int MAX_CONTENT = 500;
    /** Longest author name shown; anything longer is cut. */
    public static final int MAX_AUTHOR = 32;
    /** The bitmap font holding the source icons ({@code assets/dungeontrain/font/live_chat_icons.json}). */
    public static final ResourceLocation ICON_FONT = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "live_chat_icons");

    /**
     * The source icon before a name: one glyph each in {@link #ICON_FONT}. {@link #OTHER} is a plain chat bubble.
     * {@link #DUNGEON_TRAIN} (the ring logo, a 16 px glyph drawn at chat height) marks the website's live page.
     */
    public enum Icon {
        EYE('\uE000'), TV('\uE001'), WEB('\uE002'), DISCORD('\uE003'), TWITCH('\uE004'), KICK('\uE005'), OTHER('\uE006'),
        YOUTUBE('\uE007'), TIKTOK('\uE008'), FACEBOOK('\uE009'), INSTAGRAM('\uE00A'), DUNGEON_TRAIN('\uE00B');

        public final char glyph;

        Icon(char glyph) {
            this.glyph = glyph;
        }
    }

    private LiveChatRules() {}

    /**
     * In the chat: the switch is on, not Kid mode, and this client is streaming, wearing a TV, or looking
     * at a placed TV that shows the stream ({@link LiveTvLook}).
     * A TV is in the room whether or not anyone is on air: TV wearers, Discord and the website keep
     * talking between streams, and a streamer with chat off only stops reading it.
     */
    public static boolean granted(boolean setting, boolean kid, boolean streaming, boolean wearingTv, boolean lookingAtTv) {
        return setting && !kid && (streaming || wearingTv || lookingAtTv);
    }

    /**
     * Whether an inbound line belongs in this client's chat: never its own, and never a game line from
     * a player in this same world — vanilla chat already showed that one. A world-mate is matched by
     * uuid or by name: on an offline-mode server the players' uuids are name-derived and differ from
     * the profile ids the relay was given, but names are unique per server either way.
     */
    public static boolean shouldShow(ChatLine line, @Nullable UUID me, Set<UUID> playersHere, Set<String> namesHere) {
        if (!line.fromGame()) return true;
        // A streamer's moment (advancement, photo, book) is for Discord, Twitch and the website: in game
        // the original vanilla message is the only one shown.
        if (line.moment() != null) return false;
        if (isDevMention(line.content())) return false; // an older client's dev ping (see #outbound)
        if (line.uuid() != null) {
            if (me != null && line.uuid().equalsIgnoreCase(undashed(me))) return false;
            for (UUID p : playersHere) {
                if (line.uuid().equalsIgnoreCase(undashed(p))) return false;
            }
        }
        for (String n : namesHere) {
            if (n.equalsIgnoreCase(line.author())) return false;
        }
        return true;
    }

    /**
     * An in-game chat line worth sending: not a command, not blank, not a dev ping; trimmed and capped.
     * Null = skip. A line tagging the dev ({@link #isDevMention}) is a message to Brennan through
     * DiscordPresence, not to the stream, so it stays out of Live chat.
     */
    @Nullable
    public static String outbound(@Nullable String typed) {
        if (typed == null) return null;
        String t = typed.strip();
        if (t.isEmpty() || t.startsWith("/") || isDevMention(t)) return null;
        return t.length() > MAX_CONTENT ? t.substring(0, MAX_CONTENT) : t;
    }

    /**
     * Relay text made safe to print: {@code §} formatting codes, control characters and line breaks
     * removed (a Discord or Twitch user could otherwise colour, obfuscate or forge a second line),
     * then stripped and cut to {@code max}. The relay cleans too; the client does not trust it.
     */
    public static String clean(@Nullable String s, int max) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\u00a7') { i++; continue; } // the code and the char it formats
            if (c < 0x20 || c == 0x7f) continue;
            out.append(c);
        }
        String t = out.toString().strip();
        return t.length() > max ? t.substring(0, max).strip() : t;
    }

    /**
     * {@code [Live] <icon> Name: text} — the prefix grey, the source icon, the text plain, the name
     * coloured by room so the reader knows where to answer: Discord aqua, Twitch light purple, another
     * world green. Plain literals with no click or hover events, cleaned again here in case a line was
     * built elsewhere; the one exception here is the streamer's {@link LiveStreamerDelete} {@code [✕]}, or else
     * {@link LiveBotReport}'s {@code [⚑]}, after a Kick or Twitch line. An address of ours in
     * the text becomes a link when the line is printed ({@code ChatLinks}); no other address does.
     */
    public static MutableComponent line(ChatLine line) {
        return line(line, line.content(), Style.EMPTY.withColor(ChatFormatting.WHITE));
    }

    /** {@link #line(ChatLine)} with {@code content} in place of the line's text, in {@code contentStyle} (a translation, the original on hover). */
    public static MutableComponent line(ChatLine line, String content, Style contentStyle) {
        return line(line, content, contentStyle, null);
    }

    /** {@link #line(ChatLine, String, Style)} with {@code flag}, when there is one, just before the text. */
    public static MutableComponent line(ChatLine line, String content, Style contentStyle, @Nullable MutableComponent flag) {
        MutableComponent out = Component.translatable(PREFIX_KEY).withStyle(ChatFormatting.DARK_GRAY);
        // A source this build has no constant for draws from the relay's catalog (LiveChatSources): its icon once loaded
        // (a runtime glyph in the Discord-emoji font), its name colour. Until then, or without an entry, the bubble.
        LiveChatSources.Entry ext = line.source() == Source.OTHER ? LiveChatSources.entry(line.sourceId()) : null;
        java.util.OptionalInt extGlyph = ext != null ? LiveChatSources.glyph(line.sourceId()) : java.util.OptionalInt.empty();
        String glyph = extGlyph.isPresent() ? new String(Character.toChars(extGlyph.getAsInt())) : String.valueOf(icon(line).glyph);
        ResourceLocation font = extGlyph.isPresent() ? EmojiText.DISCORD_EMOJI_FONT : ICON_FONT;
        // White so the glyph's own colours show; text colour tints a bitmap glyph.
        out.append(Component.literal(" "))
            .append(Component.literal(glyph).withStyle(s -> s.withFont(font).withColor(ChatFormatting.WHITE)));
        Style name = ext != null && ext.color() != null ? Style.EMPTY.withColor(ext.color()) : Style.EMPTY.applyFormat(nameColour(line.source()));
        out.append(Component.literal(" " + clean(line.author(), MAX_AUTHOR)).withStyle(name))
            .append(Component.literal(": ").withStyle(ChatFormatting.GRAY));
        if (flag != null) out.append(flag).append(" ");
        out.append(Component.literal(clean(content, MAX_CONTENT)).withStyle(contentStyle));
        // The only click on the line: the streamer's [✕] (LiveStreamerDelete) on a Kick or Twitch line, else a
        // Discord-linked reader's bot report [⚑] (LiveBotReport).
        MutableComponent action = LiveStreamerDelete.chip(line);
        if (action == null) action = LiveBotReport.chip(line);
        if (action != null) out.append(Component.literal(" ")).append(action);
        return out;
    }

    /** The English the relay adds after a death message ({@code POST /live/chat/died}). */
    static final String DEATH_SUFFIX = " while watching the stream";
    /** ...and after the streamer's own ({@code POST /live/died/mark}). */
    static final String STREAMER_DEATH_SUFFIX = " while streaming";

    /**
     * Whether a TV watcher's death line belongs in this client's chat: not on the dying player's own client
     * (the death screen says it) and not for anyone in that same world, who saw vanilla's death message.
     */
    public static boolean showDeath(LiveFeedClient.Death death, String myName, Set<String> namesHere) {
        if (death.name().equalsIgnoreCase(myName)) return false;
        for (String n : namesHere) {
            if (n.equalsIgnoreCase(death.name())) return false;
        }
        return true;
    }

    /** The cause out of a death line's English content, when its message JSON won't read: the relay's suffix dropped. */
    public static String deathFallback(@Nullable String content) {
        String t = clean(content, MAX_CONTENT);
        for (String suffix : List.of(DEATH_SUFFIX, STREAMER_DEATH_SUFFIX)) {
            if (t.endsWith(suffix)) return t.substring(0, t.length() - suffix.length()).strip();
        }
        return t;
    }

    /** {@code [Live] Steve was slain by Zombie while watching the stream}, the cause a plain literal. */
    public static MutableComponent deathLine(String key, String cause) {
        return systemLine(Component.translatable(key, Component.literal(clean(cause, MAX_CONTENT)))
            .withStyle(ChatFormatting.GRAY));
    }

    /** {@code [Live] text} — a line from the room itself (a takeover vote), no name or icon. */
    public static MutableComponent systemLine(Component body) {
        return Component.translatable(PREFIX_KEY).withStyle(ChatFormatting.DARK_GRAY)
            .append(Component.literal(" ")).append(body);
    }

    /**
     * Whether text tags the dev: any of {@link DungeonTrain#MENTION_TOKENS}, matched the way
     * DiscordPresence matches them (case-insensitive substring), so exactly the lines that ping Brennan.
     */
    public static boolean isDevMention(@Nullable String text) {
        if (text == null || text.isEmpty()) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        for (String token : DungeonTrain.MENTION_TOKENS) {
            if (lower.contains(token.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    /** DiscordPresence's "into the void" auto-response keys (alone, group, the tag-the-dev hint). */
    static final String VOID_WHISPER_KEY_PREFIX = "discordpresence.autoresponse.";

    /**
     * Whether a system line is one of DiscordPresence's "whispers into the void, will anyone answer?"
     * auto-responses. While Live chat is connected the player is being heard, so the bridge drops them.
     * Only the localized form (DP's default) is recognisable; an operator's literal lines still show.
     */
    public static boolean isVoidWhisper(@Nullable Component message) {
        return message != null
            && message.getContents() instanceof TranslatableContents t
            && t.getKey().startsWith(VOID_WHISPER_KEY_PREFIX);
    }

    /**
     * Whether a poll shows the relay's chat ring restarted (a deploy): its head seq fell below the
     * cursor. Everything the bridge remembers about seqs is then stale.
     */
    public static boolean restarted(long cursor, long pageSeq) {
        return cursor >= 0 && pageSeq >= 0 && pageSeq < cursor;
    }

    /**
     * The cursor after a poll: a failed page ({@code -1}) leaves it alone, the first page sets it to
     * the head, a restart follows the new lower head, otherwise it only grows.
     */
    public static long nextCursor(long cursor, long pageSeq) {
        if (pageSeq < 0) return cursor;
        if (cursor < 0 || restarted(cursor, pageSeq)) return pageSeq;
        return Math.max(cursor, pageSeq);
    }

    /** The name colour for a room. */
    public static ChatFormatting nameColour(Source source) {
        return switch (source) {
            case TWITCH -> ChatFormatting.LIGHT_PURPLE;
            case KICK -> ChatFormatting.DARK_GREEN;
            case YOUTUBE -> ChatFormatting.RED;
            case TIKTOK -> ChatFormatting.DARK_AQUA;
            case FACEBOOK -> ChatFormatting.BLUE;
            case INSTAGRAM -> ChatFormatting.GOLD;
            case GAME -> ChatFormatting.GREEN;
            case DISCORD, WEB, OTHER -> ChatFormatting.AQUA;
        };
    }

    /**
     * The source icon for a line: a game line's player in the Live Eye (the streamer) or a TV — a TV
     * when an older relay says neither — the website's globe, the Discord, Twitch, Kick, YouTube, TikTok, Facebook and Instagram logos, and a
     * plain chat bubble for a source this client doesn't know. Never null.
     */
    public static Icon icon(ChatLine line) {
        return switch (line.source()) {
            case GAME -> line.via() == Via.EYE ? Icon.EYE : Icon.TV;
            case WEB -> Icon.WEB;
            case DISCORD -> Icon.DISCORD;
            case TWITCH -> Icon.TWITCH;
            case KICK -> Icon.KICK;
            case YOUTUBE -> Icon.YOUTUBE;
            case TIKTOK -> Icon.TIKTOK;
            case FACEBOOK -> Icon.FACEBOOK;
            case INSTAGRAM -> Icon.INSTAGRAM;
            case OTHER -> Icon.OTHER; // a room this client doesn't know yet still says it came from somewhere
        };
    }

    static String undashed(UUID u) {
        return u.toString().replace("-", "");
    }
}
