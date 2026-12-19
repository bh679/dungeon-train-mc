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
                    var p = new LiveHudLayout.Parts(lang.label(), width("2:05:33"), width("1,204"), true, !hint, false, 0, tag, box.x());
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
            var p = new LiveHudLayout.Parts(lang.label(), width("2:05:33"), width("1,204"), mic, false, true, lang.end(), null, box.x());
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
        var wide = LivePillSlot.bounds(480, 240);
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
        var tag = LivePillSlot.bounds(480, 118);
        assertEquals(384, box);
        var onAir = place(new LiveHudLayout.Parts(live, 26, 12, true, true, false, 0, tag, box), 0);
        assertEquals(new Box(11, 11, 147, 17), onAir.strip());
        assertEquals(16, onAir.textY());
        assertEquals(27, onAir.labelX());
        assertEquals(60, onAir.timeX());
        assertEquals(97, onAir.viewersX());
        assertEquals(134, onAir.micX());
        assertTrue(onAir.barsX() > 0);
        var hint = place(new LiveHudLayout.Parts(live, 20, 6, true, false, false, 0, tag, box), 138);
        assertEquals(new Box(11, 11, 148, 30), hint.strip());
        assertEquals(29, hint.hintY());
        var inventory = place(new LiveHudLayout.Parts(live, 26, 12, true, false, true, 0, null, box), 0);
        assertEquals(11, inventory.strip().y());
        assertEquals(new Box(inventory.strip().x() + inventory.strip().w() + 3, 11, 17, 17), inventory.micButton());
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
                var p = new LiveHudLayout.Parts(22, 26, 12, true, false, screen != null, end, null, 384);
                LiveHudLayout at = LiveHudLayout.of(p, 0, 0, inset);
                int fromLeft = at.strip().x() - LiveHudStyle.CORNER_INSET;
                assertEquals(3, fromLeft);
                assertEquals(fromLeft, at.strip().y() - (LiveHudStyle.CORNER_INSET + inset), screen + " end=" + end);
                if (end > 0) assertEquals(at.strip().y(), at.endStream().y());
            }
        }
    }

    /** At 427 wide the bars make way, and the line stays in the corner. */
    @Test
    void aSmallerWindowLosesTheBarsBeforeTheLineDrops() {
        var at = place(new LiveHudLayout.Parts(22, 26, 12, true, true, false, 0, LivePillSlot.bounds(427, 118),
            LiveHeadViewer.layout(427, 80).x()), 0);
        assertEquals(LiveHudLayout.TOP, at.textY());
        assertEquals(-1, at.barsX());
    }

    @Test
    void theBarsComingAndGoingNeverMoveTheLine() {
        for (int tagW = 60; tagW < 400; tagW++) {
            var tag = LivePillSlot.bounds(480, tagW);
            assertEquals(place(parts(tag, false, false), 0).textY(), place(parts(tag, true, false), 0).textY(), "tag " + tagW);
        }
    }

    private static LiveHudLayout.Parts parts(LivePillSlot.Bounds tag, boolean bars, boolean screen) {
        return new LiveHudLayout.Parts(24, 30, 12, true, bars, screen, 0, tag, 384);
    }

    @Test
    void aNarrowScreenGivesUpTheBarsThenTheTime() {
        LiveHudLayout roomy = place(new LiveHudLayout.Parts(60, 42, 30, true, true, false, 0, null, 240), 0);
        assertTrue(roomy.barsX() > 0 && roomy.timeX() > 0);
        LiveHudLayout tight = place(new LiveHudLayout.Parts(60, 42, 30, true, true, false, 0, null, 224), 0);
        assertTrue(tight.barsX() < 0 && tight.timeX() > 0);
        LiveHudLayout tiny = place(new LiveHudLayout.Parts(60, 42, 30, true, true, false, 0, null, 184), 0);
        assertTrue(tiny.barsX() < 0 && tiny.timeX() < 0);
        assertTrue(tiny.strip().x() + tiny.strip().w() <= 184);
    }

    @Test
    void theViewerCountLeavesNoGapUntilItIsKnown() {
        var p = new LiveHudLayout.Parts(24, 24, -1, true, false, false, 0, null, 384);
        LiveHudLayout at = place(p, 0);
        assertEquals(-1, at.viewersX());
        assertEquals(at.timeX() + 24 + LiveHudLayout.PART_GAP + LiveHudLayout.DIVIDER_GAP, at.micX());
    }

    @Test
    void timesAndCountsReadLikeAClockAndANumber() {
        assertEquals("0:00", LiveHudLayout.time(-5));
        assertEquals("0:03", LiveHudLayout.time(3_900));
        assertEquals("14:52", LiveHudLayout.time((14 * 60 + 52) * 1000L));
        assertEquals("59:59", LiveHudLayout.time(3_599_999));
        assertEquals("2:05:33", LiveHudLayout.time((2 * 3600 + 5 * 60 + 33) * 1000L));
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
