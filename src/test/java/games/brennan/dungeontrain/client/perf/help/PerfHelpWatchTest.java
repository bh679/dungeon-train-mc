package games.brennan.dungeontrain.client.perf.help;

import com.google.gson.JsonParser;
import games.brennan.dungeontrain.perfhelp.PerfChange;
import games.brennan.dungeontrain.perfhelp.PerfHelpEvent;
import games.brennan.dungeontrain.perfhelp.PerfHelpEvent.Kind;
import games.brennan.dungeontrain.perfhelp.PerfMeasure;
import games.brennan.dungeontrain.perfhelp.PerfSetting;
import games.brennan.dungeontrain.perfhelp.PerfSource;
import games.brennan.dungeontrain.perfhelp.PerfTip;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerfHelpWatchTest {

    private static final long T0 = 1_800_000_000_000L;
    private static final PerfMeasure SLOW = new PerfMeasure(30, 140, 12, 22, 0, 120);
    private static final List<PerfTip> TIPS = List.of(PerfTip.RENDER_DISTANCE);

    private int ids;
    private final Supplier<String> newId = () -> String.format("%016x", ++ids);
    private PerfHelpWatch watch = new PerfHelpWatch(newId, PerfHelpWatch.FOLLOW_UP_SECONDS);
    private long now = T0;

    private static PerfSettings settings(Object... pairs) {
        Map<PerfSetting, String> m = new HashMap<>(Map.of(PerfSetting.RENDER_DISTANCE, "24", PerfSetting.SHADERS, "off"));
        for (int i = 0; i < pairs.length; i += 2) m.put((PerfSetting) pairs[i], (String) pairs[i + 1]);
        return new PerfSettings(m);
    }

    /** Play for {@code seconds} at {@code frameMs} a frame, looking once a second. */
    private void play(int seconds, int frameMs, PerfSettings s) {
        for (int i = 0; i < seconds; i++) {
            now += 1000;
            for (int f = 0; f < 1000 / frameMs; f++) watch.frame(frameMs * 1_000_000L);
            watch.look(s, false, 0, now);
        }
    }

    private PerfHelpEvent only() {
        List<PerfHelpEvent> events = watch.take();
        assertEquals(1, events.size(), events.toString());
        return events.getFirst();
    }

    @Test
    void adviceThenChangeThenFollowUp() {
        assertTrue(watch.advise(PerfSource.LAG_REPORT_DEATH, TIPS, SLOW, settings(), now));
        PerfHelpEvent advice = only();
        assertEquals(Kind.ADVICE, advice.kind());
        assertEquals(TIPS, advice.tips());
        assertEquals(SLOW, advice.before());

        play(100, 40, settings());
        assertTrue(watch.take().isEmpty());
        PerfSettings lower = settings(PerfSetting.RENDER_DISTANCE, "10");
        play(20, 20, lower);
        PerfHelpEvent change = only();
        assertEquals(Kind.CHANGE, change.kind());
        assertEquals(advice.watchId(), change.watchId());
        assertNotEquals(advice.eventId(), change.eventId());
        assertEquals(List.of(new PerfChange(PerfSetting.RENDER_DISTANCE, "24", "10", false)), change.changes());

        play(590, 20, lower);
        assertTrue(watch.take().isEmpty());
        play(20, 20, lower);
        PerfHelpEvent result = only();
        assertEquals(Kind.FOLLOW_UP, result.kind());
        assertEquals(SLOW, result.before());
        assertEquals(49, result.after().fps(), 1.5); // none of the play before the change is in it
        assertEquals(change.changes(), result.changes());
        assertFalse(watch.active());
    }

    @Test
    void changesMadeTogetherAreOnePost() {
        watch.advise(PerfSource.LAG_REPORT_CHAT, TIPS, SLOW, settings(), now);
        watch.take();
        play(10, 40, settings(PerfSetting.RENDER_DISTANCE, "18"));
        play(10, 40, settings(PerfSetting.RENDER_DISTANCE, "10"));
        play(30, 40, settings(PerfSetting.RENDER_DISTANCE, "10", PerfSetting.VSYNC, "on", PerfSetting.SHADERS, "on"));
        PerfHelpEvent e = only();
        assertEquals(2, e.changes().size()); // vsync could not be read before, so it did not change
    }

    @Test
    void nothingIsSaidWhileAScreenIsOpen() {
        watch.advise(PerfSource.LAG_REPORT_CHAT, TIPS, SLOW, settings(), now);
        watch.take();
        PerfSettings lower = settings(PerfSetting.RENDER_DISTANCE, "10");
        for (int i = 0; i < 100; i++) watch.look(lower, true, 0, now += 1000);
        assertTrue(watch.take().isEmpty());
    }

    @Test
    void clickAloneIsSaid() {
        watch.advise(PerfSource.LAG_REPORT_CHAT, TIPS, SLOW, settings(), now);
        watch.take();
        watch.click(PerfTip.SHADERS, now);
        watch.click(PerfTip.SHADERS, now);
        play(20, 40, settings());
        PerfHelpEvent e = only();
        assertEquals(List.of(PerfTip.SHADERS), e.clicked());
        assertTrue(e.changes().isEmpty());
    }

    @Test
    void decliningCountsOnlyForTheAdviceFollowed() {
        watch.advise(PerfSource.FASTER_SKY, List.of(PerfTip.FASTER_SKY), SLOW, settings(), now);
        watch.take();
        watch.decline(PerfSource.DH_LOWERED, now);
        play(20, 40, settings());
        assertTrue(watch.take().isEmpty());
        watch.decline(PerfSource.FASTER_SKY, now);
        play(20, 40, settings());
        assertEquals(List.of(PerfTip.DECLINED), only().clicked());
    }

    @Test
    void whatDistantHorizonsAutoDoesWaitsForTheFollowUp() {
        PerfSettings start = settings(PerfSetting.DH_MODE, "auto", PerfSetting.DH_DRAWING, "on");
        PerfSettings lowered = settings(PerfSetting.DH_MODE, "auto", PerfSetting.DH_DRAWING, "off");
        watch.advise(PerfSource.LAG_REPORT_CHAT, TIPS, SLOW, start, now);
        watch.take();
        play(620, 20, lowered);
        PerfHelpEvent e = only();
        assertEquals(Kind.FOLLOW_UP, e.kind());
        assertEquals(List.of(new PerfChange(PerfSetting.DH_DRAWING, "on", "off", true)), e.changes());
    }

    @Test
    void thePlayersOwnDistantHorizonsChangeIsTheirs() {
        PerfSettings start = settings(PerfSetting.DH_MODE, "on", PerfSetting.DH_DRAWING, "on");
        assertFalse(start.changesTo(settings(PerfSetting.DH_MODE, "on", PerfSetting.DH_DRAWING, "off")).getFirst().auto());
        assertTrue(start.changesTo(settings(PerfSetting.DH_MODE, "off", PerfSetting.DH_DRAWING, "off")).stream().noneMatch(PerfChange::auto));
    }

    @Test
    void playBeforeTheFirstChangeStandsInForBefore() {
        watch.advise(PerfSource.LOW_MEMORY, List.of(PerfTip.MEMORY), null, settings(), now);
        assertNull(only().before());
        play(60, 40, settings());
        PerfSettings lower = settings(PerfSetting.RENDER_DISTANCE, "10");
        play(640, 20, lower);
        List<PerfHelpEvent> events = watch.take();
        assertEquals(2, events.size());
        assertEquals(27, events.getLast().before().fps(), 4);
        assertEquals(49, events.getLast().after().fps(), 1.5);
    }

    @Test
    void ourOwnRemindersAreNotRepeated() {
        assertTrue(watch.advise(PerfSource.LOW_MEMORY, TIPS, null, settings(), now));
        assertFalse(watch.advise(PerfSource.DH_LOWERED, TIPS, null, settings(), now + PerfHelpWatch.DAY_MS)); // one at a time
        play(620, 20, settings());
        assertFalse(watch.active());
        assertFalse(watch.advise(PerfSource.DH_LOWERED, TIPS, null, settings(), now)); // too soon after the last
        now += PerfHelpWatch.DAY_MS;
        assertFalse(watch.advise(PerfSource.LOW_MEMORY, TIPS, null, settings(), now)); // said this week
        assertTrue(watch.advise(PerfSource.DH_LOWERED, TIPS, null, settings(), now));
    }

    @Test
    void aNewLagReportEndsTheOldAdviceWithItsResult() {
        watch.advise(PerfSource.LAG_REPORT_CHAT, TIPS, SLOW, settings(), now);
        PerfSettings lower = settings(PerfSetting.RENDER_DISTANCE, "10");
        play(200, 20, lower);
        watch.take();
        assertTrue(watch.advise(PerfSource.LAG_REPORT_DEATH, TIPS, SLOW, lower, now));
        List<PerfHelpEvent> events = watch.take();
        assertEquals(List.of(Kind.FOLLOW_UP, Kind.ADVICE), events.stream().map(PerfHelpEvent::kind).toList());
        assertNotEquals(events.getFirst().watchId(), events.getLast().watchId());
    }

    @Test
    void givesUpAfterAWeek() {
        watch.advise(PerfSource.LAG_REPORT_CHAT, TIPS, SLOW, settings(), now);
        play(20, 20, settings());
        watch.take();
        now += PerfHelpWatch.GIVE_UP_MS;
        play(1, 20, settings());
        assertFalse(watch.active());
        assertTrue(watch.take().isEmpty());
    }

    @Test
    void survivesARestartWithNewMemory() {
        PerfSettings small = settings(PerfSetting.GAME_MEMORY, "4.0 GB");
        watch.advise(PerfSource.LOW_MEMORY, List.of(PerfTip.MEMORY), SLOW, small, now);
        play(5, 40, small);
        watch.take();
        watch = PerfHelpWatch.fromJson(JsonParser.parseString(watch.toJson().toString()).getAsJsonObject(), newId, 600);
        PerfSettings big = settings(PerfSetting.GAME_MEMORY, "8.0 GB");
        play(700, 20, big);
        List<PerfHelpEvent> events = watch.take();
        assertEquals(List.of(Kind.CHANGE, Kind.FOLLOW_UP), events.stream().map(PerfHelpEvent::kind).toList());
        assertEquals(List.of(new PerfChange(PerfSetting.GAME_MEMORY, "4.0 GB", "8.0 GB", false)), events.getLast().changes());
        assertEquals(SLOW, events.getLast().before());
        PerfHelpWatch done = PerfHelpWatch.fromJson(watch.toJson(), newId, 600);
        assertFalse(done.active());
        assertFalse(done.advise(PerfSource.LOW_MEMORY, TIPS, null, big, now + PerfHelpWatch.DAY_MS));
    }
}
