package games.brennan.dungeontrain.client.live;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.client.live.LiveHeadViewer.Box;
import org.junit.jupiter.api.Test;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The status line never runs into the name tag, its own buttons or the pinned box, in any language. */
class LiveHudLayoutTest {

    private static final int[] WIDTHS = {320, 427, 480, 640};

    /** At least as wide as Minecraft draws it: 6 a letter, 9 for scripts drawn from the wide font. */
    private static int width(String s) {
        return s.codePoints().map(c -> c >= 0x0E00 ? 9 : 6).sum();
    }

    private record Lang(String code, int label, int end, int hint, int liveTag) {}

    private static List<Lang> langs() throws Exception {
        List<Lang> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(Path.of(LiveHudLayoutTest.class.getResource("/assets/dungeontrain/lang").toURI()))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                try (Reader r = Files.newBufferedReader(p)) {
                    JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
                    if (!o.has("gui.dungeontrain.live.badge")) continue;
                    out.add(new Lang(p.getFileName().toString(), width(o.get("gui.dungeontrain.live.badge").getAsString()),
                        width(o.get("gui.dungeontrain.live.end_stream").getAsString()),
                        width(o.get("gui.dungeontrain.live.mic_hint").getAsString()),
                        width(o.get("gui.dungeontrain.live.name_tag").getAsString())));
                }
            }
        }
        assertTrue(out.size() >= 20, "read the real translations: " + out.size());
        return out;
    }

    private static boolean overlap(Box a, Box b) {
        return a.x() < b.x() + b.w() && b.x() < a.x() + a.w() && a.y() < b.y() + b.h() && b.y() < a.y() + a.h();
    }

    /** A hint {@code hintW} wide, wrapped at what the layout allows. */
    private static LiveHudLayout place(LiveHudLayout.Parts p, int hintW) {
        int room = LiveHudLayout.hintWidth(p);
        int lines = hintW == 0 ? 0 : (hintW + room - 1) / room;
        return LiveHudLayout.of(p, Math.min(hintW, room), lines);
    }

    @Test
    void inPlayTheLineNeverTouchesTheNameTagOrTheBox() throws Exception {
        for (Lang lang : langs()) for (int gui : WIDTHS) {
            for (String name : new String[] {"Al", "LavaGoblin84", "LavaGoblin84 · twitch.tv/lavagoblin84"}) {
                for (boolean hint : new boolean[] {false, true}) {
                    Box box = LiveHeadViewer.layout(gui, 80);
                    LivePillSlot.Bounds tag = LivePillSlot.bounds(gui, width(name) + lang.liveTag() + 20);
                    var p = new LiveHudLayout.Parts(lang.label(), width("1,204"), width("1.2k"), true, !hint, false, 0, tag, box.x());
                    LiveHudLayout at = place(p, hint ? lang.hint() : 0);
                    Box tagBox = new Box((int) Math.floor(tag.left()), StreamNameTag.TOP_OFFSET,
                        (int) Math.ceil(tag.right() - tag.left()) + 1, StreamNameTag.pillGuiHeight());
                    String what = lang.code() + " " + gui + " " + name + " hint=" + hint;
                    assertFalse(overlap(at.strip(), tagBox), "tag: " + what);
                    assertFalse(overlap(at.strip(), box), "box: " + what);
                }
            }
        }
    }

    @Test
    void afterDeathTheButtonsTouchNothing() throws Exception {
        for (Lang lang : langs()) for (int gui : WIDTHS) for (boolean mic : new boolean[] {false, true}) {
            Box box = LiveHeadViewer.layout(gui, 80);
            var p = new LiveHudLayout.Parts(lang.label(), width("1,204"), width("1.2k"), mic, false, true, lang.end(), null, box.x());
            LiveHudLayout at = place(p, 0);
            String what = lang.code() + " " + gui + " mic=" + mic;
            Box end = at.endStream();
            assertFalse(overlap(end, box), "End Stream over the box: " + what);
            assertFalse(overlap(end, at.strip()), "End Stream over the line: " + what);
            assertTrue(end.x() + end.w() <= gui, "on screen: " + what);
            if (!mic) continue;
            assertFalse(overlap(at.micButton(), end), "End Stream over the mic: " + what);
            assertFalse(overlap(at.micButton(), at.strip()), "mic over the line: " + what);
            assertFalse(overlap(at.micButton(), box), "mic over the box: " + what);
        }
    }

    @Test
    void theLineDropsUnderALongNameAndOnlyThen() {
        var wide = LivePillSlot.bounds(480, 300);
        var narrow = LivePillSlot.bounds(480, 100);
        assertEquals(LiveHudLayout.TOP, place(parts(narrow, false, false), 0).textY());
        int under = wide.bottom() + LivePillSlot.GAP + LiveHudLayout.STRIP_PAD;
        assertEquals(under, place(parts(wide, false, false), 0).textY());
        assertEquals(LiveHudLayout.TOP, place(parts(wide, false, true), 0).textY(), "no tag over a screen");
    }

    /** The approved drawing, 1920x1080 at GUI scale 4 (480x270), with Minecraft's own text widths. */
    @Test
    void theLineSitsWhereItWasDesigned() {
        int live = 22, box = LiveHeadViewer.layout(480, 80).x();
        var tag = LivePillSlot.bounds(480, 130);
        assertEquals(384, box);
        var onAir = place(new LiveHudLayout.Parts(live, 12, 12, true, true, false, 0, tag, box), 0);
        assertEquals(new Box(14, 14, 110, 17), onAir.strip());
        assertEquals(19, onAir.textY());
        assertEquals(30, onAir.labelX());
        assertEquals(63, onAir.viewersX());
        assertEquals(100, onAir.micX());
        assertTrue(onAir.barsX() > 0);
        var hint = place(new LiveHudLayout.Parts(live, 6, 6, true, false, false, 0, tag, box), 138);
        assertEquals(new Box(14, 14, 148, 30), hint.strip());
        assertEquals(32, hint.hintY());
        var inventory = place(new LiveHudLayout.Parts(live, 12, 12, true, false, true, 0, null, box), 0);
        assertEquals(14, inventory.strip().y());
        assertEquals(new Box(inventory.strip().x() + inventory.strip().w() + 3, 14, 17, 17), inventory.micButton());
    }

    /** The card is as far from the corner's upright as from its top line: in play, over a screen and after death. */
    @Test
    void theCardSitsSquareInItsCorner() {
        String perks = "games.brennan.dungeonperks.client.perks.PerksScreen";
        String recap = "games.brennan.dungeontrain.client.NarrativeDeathScreen";
        for (String screen : new String[] {null, "games.brennan.dungeontrain.client.DeathMomentScreen",
            recap, perks}) {
            int inset = LiveHudStyle.topInset(screen);
            assertEquals(perks.equals(screen) || recap.equals(screen) ? LiveHudStyle.TOP_ROW_INSET : 0, inset);
            for (int end : new int[] {0, 56}) {
                var p = new LiveHudLayout.Parts(22, 12, 12, true, false, screen != null, end, null, 384);
                LiveHudLayout at = LiveHudLayout.of(p, 0, 0, inset);
                int fromLeft = at.strip().x() - LiveHudStyle.CORNER_INSET;
                Box pinned = LiveHeadViewer.layout(480, 80);
                assertEquals(pinned.y() - LiveHeadViewer.BORDER - LiveHudStyle.CORNER_INSET, fromLeft, "same gap as the pinned box");
                assertEquals(480 - LiveHudStyle.CORNER_INSET - (pinned.x() + pinned.w() + LiveHeadViewer.BORDER), fromLeft);
                assertEquals(fromLeft, at.strip().y() - (LiveHudStyle.CORNER_INSET + inset), screen + " end=" + end);
                if (end > 0) assertEquals(at.strip().y(), at.endStream().y());
            }
        }
    }

    /** Beside a longer name the word LIVE goes first, then the eye, then the bars, and only then does the line drop. */
    @Test
    void besideALongerNameTheWordLiveGoesFirst() {
        int box = LiveHeadViewer.layout(480, 80).x();
        var whole = place(new LiveHudLayout.Parts(22, 12, 12, true, true, false, 0, LivePillSlot.bounds(480, 130), box), 0);
        assertTrue(whole.labelX() > 0 && whole.barsX() > 0);
        var longName = place(new LiveHudLayout.Parts(22, 12, 12, true, true, false, 0, LivePillSlot.bounds(480, 272), box), 0);
        assertEquals(LiveHudLayout.TOP, longName.textY());
        assertEquals(-1, longName.labelX());
        assertTrue(longName.eye() && longName.barsX() > 0);
        assertEquals(LiveHudLayout.LEFT + LiveHudLayout.DOT_W, longName.viewersX(), "the eye follows the dot");
        var andViewers = place(new LiveHudLayout.Parts(22, 27, 27, true, true, false, 0, LivePillSlot.bounds(480, 272), box), 0);
        assertEquals(LiveHudLayout.TOP, andViewers.textY());
        assertTrue(andViewers.labelX() < 0 && !andViewers.eye() && andViewers.barsX() > 0);
        assertTrue(andViewers.viewersX() > 0, "the number stays");
        var longer = place(new LiveHudLayout.Parts(22, 36, 36, true, true, false, 0, LivePillSlot.bounds(480, 284), box), 0);
        assertEquals(LiveHudLayout.TOP, longer.textY());
        assertTrue(!longer.eye() && longer.viewersX() > 0 && longer.barsX() < 0);
        var hint = place(new LiveHudLayout.Parts(22, 12, 12, true, false, false, 0, LivePillSlot.bounds(480, 272), box), 138);
        assertTrue(hint.strip().x() + hint.strip().w() <= 104, "the hint wraps clear of the name");
    }

    @Test
    void theBarsComingAndGoingNeverMoveTheLine() {
        for (int tagW = 60; tagW < 400; tagW++) {
            var tag = LivePillSlot.bounds(480, tagW);
            LiveHudLayout quiet = place(parts(tag, false, false), 0), talking = place(parts(tag, true, false), 0);
            assertEquals(quiet.textY(), talking.textY(), "tag " + tagW);
            assertEquals(quiet.labelX(), talking.labelX(), "tag " + tagW);
        }
    }

    private static LiveHudLayout.Parts parts(LivePillSlot.Bounds tag, boolean bars, boolean screen) {
        return new LiveHudLayout.Parts(24, 12, 12, true, bars, screen, 0, tag, 384);
    }

    @Test
    void aNarrowScreenGivesUpTheWordThenTheEyeThenTheBars() {
        LiveHudLayout roomy = place(new LiveHudLayout.Parts(60, 30, 30, true, true, false, 0, null, 190), 0);
        assertTrue(roomy.labelX() > 0 && roomy.barsX() > 0);
        LiveHudLayout tight = place(new LiveHudLayout.Parts(60, 30, 30, true, true, false, 0, null, 180), 0);
        assertTrue(tight.labelX() < 0 && tight.eye() && tight.barsX() > 0);
        LiveHudLayout tiny = place(new LiveHudLayout.Parts(60, 30, 30, true, true, false, 0, null, 100), 0);
        assertTrue(tiny.labelX() < 0 && !tiny.eye() && tiny.barsX() < 0 && tiny.micX() > 0);
        assertTrue(tiny.strip().x() + tiny.strip().w() <= 100);
    }

    /** 12,345 (36 wide) turns into 12k (17) before anything is hidden, and that can save the eye. */
    @Test
    void theNumberShortensBeforeAnythingIsHidden() {
        for (int right = 260; right > 60; right--) {
            var at = place(new LiveHudLayout.Parts(22, 36, 17, true, true, false, 0, null, right), 0);
            if (at.labelX() < 0 || !at.eye() || at.barsX() < 0) assertFalse(at.fullNumber(), "right " + right);
        }
        var roomy = place(new LiveHudLayout.Parts(22, 36, 17, true, true, false, 0, null, 260), 0);
        assertTrue(roomy.fullNumber() && roomy.labelX() > 0);
        int rightOfWhole = roomy.strip().x() + roomy.strip().w() + LiveHudLayout.CLEAR;
        var tight = place(new LiveHudLayout.Parts(22, 36, 17, true, true, false, 0, null, rightOfWhole - 1), 0);
        assertTrue(!tight.fullNumber() && tight.labelX() > 0 && tight.eye() && tight.barsX() > 0);
        int box = LiveHeadViewer.layout(480, 80).x();
        var longName = place(new LiveHudLayout.Parts(22, 36, 17, true, true, false, 0, LivePillSlot.bounds(480, 272), box), 0);
        assertTrue(!longName.fullNumber() && longName.labelX() < 0 && longName.eye() && longName.barsX() > 0);
    }

    @Test
    void shortNumbersRoundDown() {
        assertEquals("0", LiveHudLayout.shortViewers(0));
        assertEquals("999", LiveHudLayout.shortViewers(999));
        assertEquals("1k", LiveHudLayout.shortViewers(1_000));
        assertEquals("1.2k", LiveHudLayout.shortViewers(1_204));
        assertEquals("9.9k", LiveHudLayout.shortViewers(9_999));
        assertEquals("12k", LiveHudLayout.shortViewers(12_000));
        assertEquals("12k", LiveHudLayout.shortViewers(12_999));
        assertEquals("999k", LiveHudLayout.shortViewers(999_999));
        assertEquals("1m", LiveHudLayout.shortViewers(1_000_000));
        assertEquals("2147m", LiveHudLayout.shortViewers(Integer.MAX_VALUE));
    }

    @Test
    void theViewerCountLeavesNoGapUntilItIsKnown() {
        var p = new LiveHudLayout.Parts(24, -1, -1, true, false, false, 0, null, 384);
        LiveHudLayout at = place(p, 0);
        assertEquals(-1, at.viewersX());
        assertEquals(at.labelX() + 24 + LiveHudLayout.PART_GAP + LiveHudLayout.DIVIDER_GAP, at.micX());
    }

    @Test
    void viewerCountsReadLikeANumber() {
        assertEquals("0", LiveHudLayout.viewers(0));
        assertEquals("1,204", LiveHudLayout.viewers(1204));
    }

    @Test
    void theCountdownLineFillsOnceOverTheWait() {
        assertEquals(0f, LiveHeadViewer.countdownProgress(1_000, 10, 1_000));
        assertEquals(0.5f, LiveHeadViewer.countdownProgress(1_000, 10, 12_000), 1e-6);
        assertEquals(1f, LiveHeadViewer.countdownProgress(1_000, 10, 90_000));
    }
}
