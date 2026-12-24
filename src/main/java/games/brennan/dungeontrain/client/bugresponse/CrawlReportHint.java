package games.brennan.dungeontrain.client.bugresponse;

import games.brennan.dungeontrain.chat.ChatClick;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

/**
 * The extra chat line for a bug report whose comment mentions crawling: the crawl under low blocks on
 * the train is a feature, and the line links to the Train Crawl setting that turns it off. It is added
 * to whatever the report is otherwise answered with, and only while that player still has the setting
 * on: with it off, a crawl is a real bug and the line would be wrong. The words come from the
 * {@code crawl} list in {@code assets/dungeontrain/bug_response/keywords.json}.
 */
public final class CrawlReportHint {

    static final String TEXT_KEY = "chat.dungeontrain.bug_response.crawl";
    static final String LINK_KEY = "chat.dungeontrain.bug_response.crawl.link";

    /** The link's step on the {@link BugResponseChat#CLICK_ACTION} chat-click action. */
    public static final String SETTING = "setting";
    public static final String TRAIN_CRAWL = "train_crawl";

    private CrawlReportHint() {}

    /** Whether a report with this comment gets the line, for a player whose setting is {@code crawlEnabled}. */
    public static boolean applies(String comment, boolean crawlEnabled) {
        return crawlEnabled && mentions(comment, BugIssueClassifier.keywords(BugIssueClassifier.CRAWL));
    }

    static boolean mentions(String comment, List<String> words) {
        if (comment == null || comment.isBlank()) return false;
        String text = comment.toLowerCase(Locale.ROOT);
        for (String word : words) {
            if (text.contains(word)) return true;
        }
        return false;
    }

    /** "[Dungeon Train] Crawling under low blocks on the train is a feature. Don't want it? [Turn off Train Crawl]". */
    public static Component line() {
        return Component.translatable(BugResponseChat.PREFIX_KEY).withStyle(ChatFormatting.GOLD)
                .append(" ")
                .append(Component.translatable(TEXT_KEY).withStyle(ChatFormatting.GRAY))
                .append(" ")
                .append(Component.literal("[").append(Component.translatable(LINK_KEY)).append("]").withStyle(s -> s
                        .withColor(ChatFormatting.AQUA).withUnderlined(true)
                        .withClickEvent(ChatClick.event(BugResponseChat.CLICK_ACTION, SETTING, TRAIN_CRAWL))));
    }
}
