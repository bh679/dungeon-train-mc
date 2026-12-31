package games.brennan.dungeontrain.chat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Left;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The words an emoji for the train is answered with, read from the English lang file. */
final class LiveChatPlantTextsTest {

    private Language before;

    @BeforeEach
    void english() {
        before = Language.getInstance();
        JsonObject lang = JsonParser.parseReader(new InputStreamReader(
            getClass().getResourceAsStream("/assets/dungeontrain/lang/en_us.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        Language.inject(new Language() {
            @Override public String getOrDefault(String key, String fallback) { return lang.has(key) ? lang.get(key).getAsString() : fallback; }
            @Override public boolean has(String key) { return lang.has(key); }
            @Override public boolean isDefaultRightToLeft() { return false; }
            @Override public FormattedCharSequence getVisualOrder(FormattedText text) {
                return sink -> text.visit((style, s) -> java.util.Optional.empty(), Style.EMPTY).isEmpty();
            }
        });
    }

    @AfterEach
    void restore() {
        Language.inject(before);
    }

    private static void says(String expected, Component c) {
        assertEquals(expected, c.getString());
    }

    @Test
    @DisplayName("the sender is told what they did, by what it is")
    void sent() {
        says("You plant a rose down the line.", LiveChatTexts.planted(ChatSpawn.ROSE));
        says("You place a pumpkin down the line.", LiveChatTexts.planted(ChatSpawn.PUMPKIN));
        says("You place a potted bamboo down the line.", LiveChatTexts.planted(ChatSpawn.POTTED_BAMBOO));
        says("You send a turtle down the line.", LiveChatTexts.planted(ChatSpawn.TURTLE));
        says("You send a snowman down the line.", LiveChatTexts.planted(ChatSpawn.SNOWMAN_NO_SNOW));
        for (ChatSpawn spawn : ChatSpawn.values()) assertTrue(Language.getInstance().has(spawn.nameKey()), spawn.nameKey());
    }

    @Test
    @DisplayName("the snowman's wait, never too short")
    void snowman() {
        says("The next snowman can come in 3 min 20 s.", LiveChatTexts.nextSnowman(199_001));
        says("The next snowman can come in 5 min.", LiveChatTexts.nextSnowman(300_000));
        says("The next snowman can come in 1 s.", LiveChatTexts.nextSnowman(0));
    }

    @Test
    @DisplayName("the chat hears who left something, the streamer that it is ahead of them")
    void left() {
        says("Tia left something ahead of Steve.", LiveChatTexts.left(new Left(List.of("Tia"), 0, "Steve"), false));
        says("Tia left something ahead of you.", LiveChatTexts.left(new Left(List.of("Tia"), 0, "Steve"), true));
        says("Tia and Noah have left something ahead of you.", LiveChatTexts.left(new Left(List.of("Tia", "Noah"), 0, "Steve"), true));
        says("Tia, Noah, Mia and 5 more have left something ahead of Steve.",
            LiveChatTexts.left(new Left(List.of("Tia", "Noah", "Mia"), 5, "Steve"), false));
        says("Someone left something ahead of you.", LiveChatTexts.left(new Left(List.of(), 1, "Steve"), true));
        says("2 people have left something ahead of Steve.", LiveChatTexts.left(new Left(List.of(), 2, "Steve"), false));
    }
}
