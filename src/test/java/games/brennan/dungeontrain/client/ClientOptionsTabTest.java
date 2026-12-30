package games.brennan.dungeontrain.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the tab split {@link ClientOptionsTab} hands to {@link DungeonTrainClientOptionsScreen}.
 *
 * <p>Three of the twenty-four rows are conditional — Political Filter on Chinese clients, Help Translate…
 * when a translation target resolves, Catch-up spawning everywhere but a multiplayer client — and the
 * screen packs rows two-across, so any one appearing
 * re-pairs the rows after it in its tab. These tests cover every combination, because the failure
 * mode is silent: a row quietly dropped from the model renders as a perfectly normal-looking tab that
 * is simply missing a setting.</p>
 */
final class ClientOptionsTabTest {

    private static final boolean[] BOOLS = {false, true};

    private static List<ClientOptionsTab.Row> allRows(boolean chinese, boolean translate, boolean writable) {
        List<ClientOptionsTab.Row> rows = new ArrayList<>();
        for (ClientOptionsTab tab : ClientOptionsTab.values()) {
            rows.addAll(ClientOptionsTab.rowsFor(tab, chinese, translate, writable));
        }
        return rows;
    }

    // ---- Chat links' tab and row names ----

    @Test
    @DisplayName("A chat link's tab and row names resolve, and unknown ones are null rather than a throw")
    void linkNamesResolve() {
        assertEquals(ClientOptionsTab.STREAM, ClientOptionsTab.tabNamed("STREAM"));
        assertEquals(ClientOptionsTab.Row.TV_STREAM_SOUND, ClientOptionsTab.rowNamed("TV_STREAM_SOUND"));
        assertNull(ClientOptionsTab.tabNamed("NOT_A_TAB"));
        assertNull(ClientOptionsTab.rowNamed("NOT_A_ROW"));
    }

    @Test
    @DisplayName("Every row a chat link points at is a setting row on the Stream tab, in every combination")
    void chatLinkRowsAreOnStreamTab() {
        Set<ClientOptionsTab.Row> linked = EnumSet.of(ClientOptionsTab.Row.LIVESTREAM, ClientOptionsTab.Row.LIVE_CHAT,
                ClientOptionsTab.Row.LIVE_CHAT_TRANSLATION, ClientOptionsTab.Row.TV_STREAM_SOUND,
                ClientOptionsTab.Row.MUTED_STREAMERS);
        for (boolean chinese : BOOLS) {
            for (boolean translate : BOOLS) {
                for (boolean writable : BOOLS) {
                    List<ClientOptionsTab.Row> rows = ClientOptionsTab.rowsFor(ClientOptionsTab.STREAM, chinese, translate, writable);
                    assertTrue(rows.containsAll(linked));
                    assertTrue(linked.stream().noneMatch(ClientOptionsTab::isHeading));
                }
            }
        }
    }

    // ---- Tab integrity across every visibility combination ----

    @Test
    @DisplayName("No tab is ever empty — no tab can open onto nothing")
    void noTabIsEmpty() {
        for (boolean chinese : BOOLS) {
            for (boolean translate : BOOLS) {
                for (ClientOptionsTab tab : ClientOptionsTab.values()) {
                    if (tab == ClientOptionsTab.SEARCH) continue; // finds the others' rows
                    assertFalse(ClientOptionsTab.rowsFor(tab, chinese, translate, true).isEmpty(),
                            tab + " empty at chinese=" + chinese + " translate=" + translate);
                }
            }
        }
    }

    @Test
    @DisplayName("No row appears twice in one tab; only the Live Feed's frame-rate costs appear in two tabs")
    void noDuplicateRows() {
        // Stream is their home; Performance repeats them for players who came there to stop lag.
        Set<ClientOptionsTab.Row> sharedWithPerformance = Set.of(ClientOptionsTab.Row.LIVE_FEED_VIEWING,
                ClientOptionsTab.Row.LIVESTREAM, ClientOptionsTab.Row.STREAM_SIZE, ClientOptionsTab.Row.STREAM_SAVE_BANDWIDTH,
                ClientOptionsTab.Row.STREAM_CINEMATIC, ClientOptionsTab.Row.STREAM_POPUPS_OVER_TAG, ClientOptionsTab.Row.STREAM_STEADY_UPLOAD);
        for (boolean chinese : BOOLS) {
            for (boolean translate : BOOLS) {
                List<ClientOptionsTab.Row> seen = new ArrayList<>();
                Set<ClientOptionsTab.Row> repeated = new java.util.HashSet<>();
                for (ClientOptionsTab tab : ClientOptionsTab.values()) {
                    List<ClientOptionsTab.Row> rows = ClientOptionsTab.rowsFor(tab, chinese, translate, true);
                    assertEquals(rows.size(), Set.copyOf(rows).size(),
                            "duplicate in " + tab + " at chinese=" + chinese + " translate=" + translate);
                    for (ClientOptionsTab.Row row : rows) {
                        if (seen.contains(row)) repeated.add(row);
                        seen.add(row);
                    }
                }
                assertEquals(sharedWithPerformance, repeated,
                        "rows in two tabs at chinese=" + chinese + " translate=" + translate);
            }
        }
    }

    @Test
    @DisplayName("Tab order is General, Account, Backups, Train, Stream, Editor, Mods, Performance, Search")
    void tabOrder() {
        assertEquals(List.of(ClientOptionsTab.GENERAL, ClientOptionsTab.ACCOUNT, ClientOptionsTab.BACKUPS,
                        ClientOptionsTab.TRAIN, ClientOptionsTab.STREAM, ClientOptionsTab.EDITOR, ClientOptionsTab.MODS,
                        ClientOptionsTab.PERFORMANCE, ClientOptionsTab.SEARCH),
                List.of(ClientOptionsTab.values()));
    }

    // ---- The conditional rows ----

    @Test
    @DisplayName("Plain client: one hundred and nine rows (seven repeated on Performance), none of the conditional rows present")
    void plainClient() {
        List<ClientOptionsTab.Row> rows = allRows(false, false, false);

        assertEquals(109, rows.size());
        assertFalse(rows.contains(ClientOptionsTab.Row.POLITICAL_FILTER));
        assertFalse(rows.contains(ClientOptionsTab.Row.TRANSLATE));
        assertFalse(rows.contains(ClientOptionsTab.Row.CATCH_UP_BURST));
        // Unconditional: the page must be reachable even on the barest client.
        assertTrue(rows.contains(ClientOptionsTab.Row.AI_POLICY));
        // The Discord account block is there for everyone — it is where an unlinked player links.
        assertTrue(rows.contains(ClientOptionsTab.Row.DISCORD_ACCOUNT));
        // So is the Twitch block (the screen hides it in Kid mode at draw time, not here).
        assertTrue(rows.contains(ClientOptionsTab.Row.TWITCH_ACCOUNT));
    }

    @Test
    @DisplayName("The Tribute webhook closes the Account tab, under its own heading")
    void tributeWebhookClosesAccount() {
        List<ClientOptionsTab.Row> account = ClientOptionsTab.rowsFor(ClientOptionsTab.ACCOUNT, false, false, true);
        assertEquals(List.of(ClientOptionsTab.Row.SHOW_NAME, ClientOptionsTab.Row.CREDITED_NAME, ClientOptionsTab.Row.BUG_FIX_MESSAGES,
                ClientOptionsTab.Row.DISCORD_ACCOUNT, ClientOptionsTab.Row.DISCORD_STATUS,
                ClientOptionsTab.Row.TWITCH_ACCOUNT, ClientOptionsTab.Row.ACCOUNT_SECTION_SOCIALS, ClientOptionsTab.Row.PUBLIC_POSTS,
                ClientOptionsTab.Row.SOCIAL_PLATFORMS, ClientOptionsTab.Row.ACCOUNT_SECTION_OWN_DISCORD,
                ClientOptionsTab.Row.TRIBUTE_WEBHOOK), account);
        assertTrue(ClientOptionsTab.isHeading(ClientOptionsTab.Row.ACCOUNT_SECTION_OWN_DISCORD));
        assertTrue(ClientOptionsTab.isHeading(ClientOptionsTab.Row.ACCOUNT_SECTION_SOCIALS));
    }

    @Test
    @DisplayName("Chinese locale adds Political Filter to General, right after Content")
    void chineseLocale_addsPoliticalFilter() {
        List<ClientOptionsTab.Row> general =
                ClientOptionsTab.rowsFor(ClientOptionsTab.GENERAL, true, false, true);

        assertEquals(List.of(ClientOptionsTab.Row.DIFFICULTY,
                        ClientOptionsTab.Row.CONTENT_MODE,
                        ClientOptionsTab.Row.POLITICAL_FILTER,
                        ClientOptionsTab.Row.DEV_CHAT,
                        ClientOptionsTab.Row.BOOK_AUTHOR_CHAT,
                        ClientOptionsTab.Row.SHARE_TRIBUTE_ROOM,
                        ClientOptionsTab.Row.UPDATE_NOTICE_CHAT,
                        ClientOptionsTab.Row.LOADING_CHANGELOG,
                        ClientOptionsTab.Row.LOADING_TEXT_SPEED,
                        ClientOptionsTab.Row.EVENT_REMINDERS,
                        ClientOptionsTab.Row.PROTECT_OWN_PETS,
                        ClientOptionsTab.Row.TRAIN_CRAWL,
                        ClientOptionsTab.Row.CONFIRM_COUNTDOWNS,
                        ClientOptionsTab.Row.MENU_BACKDROP,
                        ClientOptionsTab.Row.DEATH_RECORDING,
                        ClientOptionsTab.Row.CINEMATIC_HOTKEY,
                        ClientOptionsTab.Row.BACKPACK_BUTTON,
                        ClientOptionsTab.Row.BACKPACK_AUTO_COLLECT,
                        ClientOptionsTab.Row.BOOK_COPY_BUTTON,
                        ClientOptionsTab.Row.AI_POLICY,
                        ClientOptionsTab.Row.BOOK_LANGUAGES),
                general);
        assertFalse(general.contains(ClientOptionsTab.Row.TRANSLATE));
    }

    @Test
    @DisplayName("Dev HUD is on General, after the cinematic hotkey, on dev builds only")
    void devHud_onlyOnDevBuilds() {
        for (boolean chinese : BOOLS) {
            for (boolean translate : BOOLS) {
                for (ClientOptionsTab tab : ClientOptionsTab.values()) {
                    assertFalse(ClientOptionsTab.rowsFor(tab, chinese, translate, true, false)
                            .contains(ClientOptionsTab.Row.DEV_HUD), tab + ": Dev HUD on a release build");
                }
                List<ClientOptionsTab.Row> general =
                        ClientOptionsTab.rowsFor(ClientOptionsTab.GENERAL, chinese, translate, true, true);
                assertEquals(general.indexOf(ClientOptionsTab.Row.CINEMATIC_HOTKEY) + 1,
                        general.indexOf(ClientOptionsTab.Row.DEV_HUD));
            }
        }
    }

    @Test
    @DisplayName("The low-memory and low-storage warnings lead the Performance tab, then the Live Feed's costs, above the tips")
    void lowMemoryNoticeLeadsPerformance() {
        assertEquals(List.of(ClientOptionsTab.Row.LOW_MEMORY_NOTICE_CHAT, ClientOptionsTab.Row.LOW_DISK_WARNING,
                        ClientOptionsTab.Row.LIVE_FEED_VIEWING, ClientOptionsTab.Row.LIVESTREAM,
                        ClientOptionsTab.Row.STREAM_SIZE, ClientOptionsTab.Row.STREAM_SAVE_BANDWIDTH,
                        ClientOptionsTab.Row.STREAM_CINEMATIC,
                        ClientOptionsTab.Row.STREAM_POPUPS_OVER_TAG, ClientOptionsTab.Row.STREAM_STEADY_UPLOAD,
                        ClientOptionsTab.Row.DROP_UNTOUCHED_WORLD_GEN,
                        ClientOptionsTab.Row.PERFORMANCE_TIPS),
                ClientOptionsTab.rowsFor(ClientOptionsTab.PERFORMANCE, false, false, true));
        assertFalse(ClientOptionsTab.rowsFor(ClientOptionsTab.GENERAL, true, true, true)
                .contains(ClientOptionsTab.Row.LOW_MEMORY_NOTICE_CHAT));
    }

    @Test
    @DisplayName("The backup rows live on their own tab, not on General")
    void backupRowsLiveOnTheirOwnTab() {
        for (boolean chinese : BOOLS) {
            for (boolean translate : BOOLS) {
                List<ClientOptionsTab.Row> general =
                        ClientOptionsTab.rowsFor(ClientOptionsTab.GENERAL, chinese, translate, true);
                assertFalse(general.contains(ClientOptionsTab.Row.BACKUPS));
                assertFalse(general.contains(ClientOptionsTab.Row.CONFIRM_BUILD_RESTORE));
            }
        }
    }

    @Test
    @DisplayName("A translation target adds Help Translate… after the ungrouped settings")
    void translateTarget_addsTranslateRow() {
        List<ClientOptionsTab.Row> general =
                ClientOptionsTab.rowsFor(ClientOptionsTab.GENERAL, false, true, true);

        // Translate sits just before Book Languages, which closes the tab so it never splits the pair.
        assertEquals(ClientOptionsTab.Row.TRANSLATE, general.get(general.size() - 2));
        assertEquals(ClientOptionsTab.Row.BOOK_LANGUAGES, general.get(general.size() - 1));
        assertFalse(general.contains(ClientOptionsTab.Row.POLITICAL_FILTER));
    }

    @Test
    @DisplayName("AI Policy is present in every combination, always ahead of Help Translate")
    void aiPolicyIsUnconditional() {
        for (boolean chinese : BOOLS) {
            for (boolean translate : BOOLS) {
                List<ClientOptionsTab.Row> general =
                        ClientOptionsTab.rowsFor(ClientOptionsTab.GENERAL, chinese, translate, true);
                int policy = general.indexOf(ClientOptionsTab.Row.AI_POLICY);
                assertTrue(policy >= 0,
                        "AI Policy missing at chinese=" + chinese + " translate=" + translate);
                if (translate) {
                    // It leads the pair, so it must come first for them to pack onto one line.
                    assertEquals(policy + 1, general.indexOf(ClientOptionsTab.Row.TRANSLATE));
                }
            }
        }
    }

    @Test
    @DisplayName("All conditions together, on a dev build, surface every row the screen knows about")
    void allConditions_surfaceEveryRow() {
        List<ClientOptionsTab.Row> rows = new ArrayList<>();
        for (ClientOptionsTab tab : ClientOptionsTab.values()) {
            rows.addAll(ClientOptionsTab.rowsFor(tab, true, true, true, true, true, true, true));
        }

        // 100 rows (section titles, the perks-only Perk view, Perk effects, Sky edge, Star layout and Faster sky, and the
        // Distant Horizons row included), six (the Live Feed's frame-rate costs) listed on
        // Performance as well as Stream.
        assertEquals(123, rows.size());
        assertEquals(EnumSet.allOf(ClientOptionsTab.Row.class), EnumSet.copyOf(rows),
                "every Row constant must appear in some tab when all conditions hold");
    }

    @Test
    @DisplayName("The Stream tab holds Livestreaming and the what-viewers-see rows in titled sections; General no longer does")
    void streamTabRows() {
        assertEquals(List.of(ClientOptionsTab.Row.STREAM_SECTION_BROADCAST, ClientOptionsTab.Row.LIVESTREAM, ClientOptionsTab.Row.STREAM_PLATFORMS,
                        ClientOptionsTab.Row.STREAM_GUI, ClientOptionsTab.Row.STREAM_CHAT, ClientOptionsTab.Row.STREAM_NAME_TAG,
                        ClientOptionsTab.Row.STREAM_POPUPS_OVER_TAG, ClientOptionsTab.Row.STREAM_AUDIO,
                        ClientOptionsTab.Row.STREAM_SECTION_SOUND, ClientOptionsTab.Row.STREAM_VOLUME, ClientOptionsTab.Row.MIC_MIX,
                        ClientOptionsTab.Row.STREAM_SECTION_MIC, ClientOptionsTab.Row.MIC_SUPPORT, ClientOptionsTab.Row.MIC_DEVICE,
                        ClientOptionsTab.Row.MIC_MODE, ClientOptionsTab.Row.MIC_HINT,
                        ClientOptionsTab.Row.STREAM_SECTION_PICTURE, ClientOptionsTab.Row.STREAM_SIZE,
                        ClientOptionsTab.Row.STREAM_SAVE_BANDWIDTH, ClientOptionsTab.Row.STREAM_CINEMATIC,
                        ClientOptionsTab.Row.STREAM_STEADY_UPLOAD, ClientOptionsTab.Row.STREAM_PREVIEW,
                        ClientOptionsTab.Row.STREAM_SECTION_CHAT, ClientOptionsTab.Row.LIVE_CHAT,
                        ClientOptionsTab.Row.LIVE_CHAT_TRANSLATION, ClientOptionsTab.Row.LIVE_MOMENT_ADVANCEMENTS, ClientOptionsTab.Row.LIVE_MOMENT_PHOTOS,
                        ClientOptionsTab.Row.LIVE_MOMENT_BOOKS, ClientOptionsTab.Row.TWITCH_HINT,
                        ClientOptionsTab.Row.STREAM_SECTION_WATCHING, ClientOptionsTab.Row.LIVE_FEED_VIEWING,
                        ClientOptionsTab.Row.WORN_TV_STREAMS, ClientOptionsTab.Row.STREAMER_BOX_STREAMS,
                        ClientOptionsTab.Row.TV_STREAM_SOUND, ClientOptionsTab.Row.TV_SOUND_ON_TRAIN,
                        ClientOptionsTab.Row.MUTED_STREAMERS,
                        ClientOptionsTab.Row.HEAD_VIEWER, ClientOptionsTab.Row.HEAD_VIEWER_SIZE, ClientOptionsTab.Row.HEAD_VIEWER_NAMES, ClientOptionsTab.Row.HEAD_VIEWER_SIZE_STREAMING,
                        ClientOptionsTab.Row.FFMPEG),
                ClientOptionsTab.rowsFor(ClientOptionsTab.STREAM, false, false, true));
        // Every section title is a heading, and every heading opens a section that has rows under it.
        List<ClientOptionsTab.Row> stream = ClientOptionsTab.rowsFor(ClientOptionsTab.STREAM, false, false, true);
        assertTrue(ClientOptionsTab.isHeading(stream.get(0)));
        for (int i = 0; i < stream.size(); i++) {
            if (!ClientOptionsTab.isHeading(stream.get(i))) continue;
            assertTrue(i + 1 < stream.size() && !ClientOptionsTab.isHeading(stream.get(i + 1)),
                    stream.get(i) + " has no rows under it");
        }
        assertFalse(ClientOptionsTab.rowsFor(ClientOptionsTab.GENERAL, false, false, true)
                .contains(ClientOptionsTab.Row.LIVESTREAM));
    }

    @Test
    @DisplayName("A missing FFmpeg leads the Stream tab, above its first heading; the rest keep their order")
    void ffmpegFirstLiftsOnlyThatRow() {
        List<ClientOptionsTab.Row> stream = ClientOptionsTab.rowsFor(ClientOptionsTab.STREAM, false, false, true);
        List<ClientOptionsTab.Row> lifted = ClientOptionsTab.ffmpegFirst(stream);
        assertEquals(ClientOptionsTab.Row.FFMPEG, lifted.get(0));
        assertEquals(stream.size(), lifted.size());
        List<ClientOptionsTab.Row> rest = new java.util.ArrayList<>(stream);
        rest.remove(ClientOptionsTab.Row.FFMPEG);
        assertEquals(rest, lifted.subList(1, lifted.size()));
        // A tab without the row is returned as it was.
        List<ClientOptionsTab.Row> general = ClientOptionsTab.rowsFor(ClientOptionsTab.GENERAL, false, false, true);
        assertEquals(general, ClientOptionsTab.ffmpegFirst(general));
    }

    @Test
    @DisplayName("The backup rows pair among themselves — none is a group leader")
    void backupRowsStartTheirOwnGroup() {
        // Rows pack two-across in list order. On their own tab the block needs no leader and no
        // heading; a leader here would break the two short rows off their shared line.
        assertFalse(ClientOptionsTab.startsGroup(ClientOptionsTab.Row.BACKUPS));
        assertFalse(ClientOptionsTab.startsGroup(ClientOptionsTab.Row.BACKUPS_PER_VERSION));
        assertFalse(ClientOptionsTab.startsGroup(ClientOptionsTab.Row.CLEAR_BACKUPS));
        assertFalse(ClientOptionsTab.startsGroup(ClientOptionsTab.Row.CONFIRM_BUILD_RESTORE));
        // AI Policy leads the page-opening pair at the foot of General. It, not Translate, is
        // the leader: Translate is conditional, so leading with it would break the pair apart on
        // every client where it is absent.
        assertTrue(ClientOptionsTab.startsGroup(ClientOptionsTab.Row.AI_POLICY));
        assertFalse(ClientOptionsTab.startsGroup(ClientOptionsTab.Row.TRANSLATE));
    }

    @Test
    @DisplayName("The Backups tab holds the four backup rows, in order, whatever the flags")
    void backupRowsAreAdjacent() {
        for (boolean chinese : BOOLS) {
            for (boolean translate : BOOLS) {
                List<ClientOptionsTab.Row> backups =
                        ClientOptionsTab.rowsFor(ClientOptionsTab.BACKUPS, chinese, translate, true);
                // Restores read builds out of these same archives, so the confirm question belongs here.
                assertEquals(List.of(ClientOptionsTab.Row.BACKUPS,
                                ClientOptionsTab.Row.BACKUPS_PER_VERSION,
                                ClientOptionsTab.Row.CLEAR_BACKUPS,
                                ClientOptionsTab.Row.CONFIRM_BUILD_RESTORE),
                        backups);
            }
        }
    }

    // ---- Fixed tabs are unaffected by the conditional flags ----

    @Test
    @DisplayName("Train and Editor hold the same rows whatever the flags")
    void fixedTabs_areUnconditional() {
        // The two volumes lead, adjacent, so the width-aware packing pairs them on one line; Chat Log follows.
        List<ClientOptionsTab.Row> train = List.of(ClientOptionsTab.Row.TRAIN_VOLUME,
                ClientOptionsTab.Row.WIND_VOLUME,
                ClientOptionsTab.Row.WIND_EFFECTS,
                ClientOptionsTab.Row.SNAPSHOT_CHAT_LOG,
                ClientOptionsTab.Row.CUSTOM_CONTENT,
                ClientOptionsTab.Row.SNAPSHOT_MAX_RES,
                ClientOptionsTab.Row.CATCH_UP_BURST);
        List<ClientOptionsTab.Row> editor = List.of(ClientOptionsTab.Row.SCALE_ALL,
                ClientOptionsTab.Row.SCALE_WORLDSPACE,
                ClientOptionsTab.Row.SCALE_HUD,
                ClientOptionsTab.Row.MENU_SPACE_COMMAND,
                ClientOptionsTab.Row.MENU_SPACE_TEMPLATE_BLOCKS,
                ClientOptionsTab.Row.MENU_SPACE_CONTAINER_CONTENTS,
                ClientOptionsTab.Row.MENU_SPACE_BLOCK_VARIANT);

        for (boolean chinese : BOOLS) {
            for (boolean translate : BOOLS) {
                assertEquals(train, ClientOptionsTab.rowsFor(ClientOptionsTab.TRAIN, chinese, translate, true));
                assertEquals(editor, ClientOptionsTab.rowsFor(ClientOptionsTab.EDITOR, chinese, translate, true));
            }
        }
    }

    @Test
    @DisplayName("Smaller saves is absent on a multiplayer client, and only the unpaired tips follow it")
    void dropUntouchedWorldGen_absentWhenNotWritable() {
        List<ClientOptionsTab.Row> remote = ClientOptionsTab.rowsFor(ClientOptionsTab.PERFORMANCE, false, false, false);
        assertFalse(remote.contains(ClientOptionsTab.Row.DROP_UNTOUCHED_WORLD_GEN));
        List<ClientOptionsTab.Row> local = ClientOptionsTab.rowsFor(ClientOptionsTab.PERFORMANCE, false, false, true);
        assertEquals(ClientOptionsTab.Row.PERFORMANCE_TIPS,
                local.get(local.indexOf(ClientOptionsTab.Row.DROP_UNTOUCHED_WORLD_GEN) + 1));
    }

    @Test
    @DisplayName("Catch-up spawning is absent on a multiplayer client, where the value is the server's")
    void catchUpBurst_absentWhenNotWritable() {
        for (boolean chinese : BOOLS) {
            for (boolean translate : BOOLS) {
                List<ClientOptionsTab.Row> train =
                        ClientOptionsTab.rowsFor(ClientOptionsTab.TRAIN, chinese, translate, false);
                assertFalse(train.contains(ClientOptionsTab.Row.CATCH_UP_BURST),
                        "a control that cannot write the value the player would see must not be "
                                + "shown at all");
                assertFalse(train.isEmpty(), "the tab must still open onto something");
            }
        }
    }

    @Test
    @DisplayName("Catch-up spawning closes the Train tab, so it can't re-pair anything")
    void catchUpBurst_isLastInTheTab() {
        for (boolean chinese : BOOLS) {
            for (boolean translate : BOOLS) {
                List<ClientOptionsTab.Row> train =
                        ClientOptionsTab.rowsFor(ClientOptionsTab.TRAIN, chinese, translate, true);
                assertEquals(ClientOptionsTab.Row.CATCH_UP_BURST, train.get(train.size() - 1),
                        "a conditional row re-pairs everything after it — so nothing may follow it");
                // The rows before it are exactly the unconditional tab.
                assertEquals(ClientOptionsTab.rowsFor(ClientOptionsTab.TRAIN, chinese, translate, false),
                        train.subList(0, train.size() - 1));
            }
        }
    }

    @Test
    @DisplayName("No tab is empty in any of the eight visibility combinations")
    void noTabIsEmpty_withWritabilityFlag() {
        for (boolean chinese : BOOLS) {
            for (boolean translate : BOOLS) {
                for (boolean writable : BOOLS) {
                    for (ClientOptionsTab tab : ClientOptionsTab.values()) {
                        if (tab == ClientOptionsTab.SEARCH) continue; // finds the others' rows
                        assertFalse(ClientOptionsTab.rowsFor(tab, chinese, translate, writable).isEmpty(),
                                tab + " empty at chinese=" + chinese + " translate=" + translate
                                        + " writable=" + writable);
                    }
                }
            }
        }
    }

    // ---- Title keys, selection memory, immutability ----

    @Test
    @DisplayName("Title keys share the tab prefix")
    void titleKeys_useSharedPrefix() {
        for (ClientOptionsTab tab : ClientOptionsTab.values()) {
            assertTrue(tab.titleKey().startsWith("gui.dungeontrain.options.tab."), tab.titleKey());
        }
        assertEquals("gui.dungeontrain.options.tab.train", ClientOptionsTab.TRAIN.titleKey());
    }

    @Test
    @DisplayName("The chosen tab is remembered, and a null selection is ignored")
    void selection_isRememberedAndNullSafe() {
        ClientOptionsTab original = ClientOptionsTab.active();
        try {
            ClientOptionsTab.select(ClientOptionsTab.EDITOR);
            assertEquals(ClientOptionsTab.EDITOR, ClientOptionsTab.active());

            ClientOptionsTab.select(null);
            assertEquals(ClientOptionsTab.EDITOR, ClientOptionsTab.active(), "null must not clear it");
        } finally {
            ClientOptionsTab.select(original);
        }
    }

    @Test
    @DisplayName("A link to a row opens the tab that holds it, whichever tab was used last")
    void tabShowing_findsTheRowsTab() {
        java.util.function.BiPredicate<ClientOptionsTab, ClientOptionsTab.Row> holds =
                (tab, row) -> ClientOptionsTab.rowsFor(tab, false, false, true).contains(row);
        ClientOptionsTab.Row crawl = ClientOptionsTab.Row.TRAIN_CRAWL;

        for (ClientOptionsTab remembered : ClientOptionsTab.values()) {
            assertEquals(ClientOptionsTab.GENERAL, ClientOptionsTab.tabShowing(crawl, remembered, holds),
                    "Train Crawl is on General, remembered tab was " + remembered);
        }
        assertEquals(ClientOptionsTab.STREAM,
                ClientOptionsTab.tabShowing(ClientOptionsTab.Row.LIVE_CHAT, ClientOptionsTab.GENERAL, holds));
        // A row this client has no tab for (Political Filter off a Chinese client) leaves the tab alone.
        assertEquals(ClientOptionsTab.EDITOR,
                ClientOptionsTab.tabShowing(ClientOptionsTab.Row.POLITICAL_FILTER, ClientOptionsTab.EDITOR, holds));
        assertEquals(ClientOptionsTab.EDITOR, ClientOptionsTab.tabShowing(null, ClientOptionsTab.EDITOR, holds));
    }

    @Test
    @DisplayName("A tab's row list is defensively copied, not a live reference")
    void rows_areImmutable() {
        List<ClientOptionsTab.Row> rows = ClientOptionsTab.rowsFor(ClientOptionsTab.TRAIN, true, true, true);
        assertThrows(UnsupportedOperationException.class,
                () -> rows.add(ClientOptionsTab.Row.SCALE_HUD));
    }

    // ---- Every row names itself, and has the one-line hint the settings list draws under the name ----

    @Test
    @DisplayName("every setting row has a caption key and a .hint in en_us; the expanded rows have neither")
    void everyRowHasCaptionAndHint() throws IOException {
        JsonObject en = JsonParser.parseString(Files.readString(RepoPaths.langFile("en_us"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        for (ClientOptionsTab.Row row : ClientOptionsTab.Row.values()) {
            if (row == ClientOptionsTab.Row.DISCORD_ACCOUNT || row == ClientOptionsTab.Row.TWITCH_ACCOUNT || row == ClientOptionsTab.Row.PERFORMANCE_TIPS
                    || row == ClientOptionsTab.Row.MOD_SETTINGS || row == ClientOptionsTab.Row.SOCIAL_PLATFORMS) {
                assertNull(row.captionKey(), row + " stands for several rows and has no caption of its own");
                continue;
            }
            String key = row.captionKey();
            assertNotNull(key, row + " has no caption key");
            assertTrue(en.has(key), row + ": en_us lacks its name " + key);
            // A section title is a caption alone: no hint.
            if (ClientOptionsTab.isHeading(row)) continue;
            assertTrue(en.has(key + ".hint"), row + ": en_us lacks its hint " + key + ".hint");
        }
    }

    @Test
    @DisplayName("every setting has hidden search tags in en_us (add <captionKey>.tags for a new one)")
    void everySettingHasSearchTags() throws IOException {
        JsonObject en = JsonParser.parseString(Files.readString(RepoPaths.langFile("en_us"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        for (ClientOptionsTab.Row row : ClientOptionsTab.Row.values()) {
            if (row == ClientOptionsTab.Row.PERFORMANCE_TIPS || ClientOptionsTab.isHeading(row)) {
                assertNull(row.tagsKey(), row + " is not found by tags");
                continue;
            }
            assertTrue(en.has(row.tagsKey()), row + ": en_us lacks its search tags " + row.tagsKey());
            assertTrue(SettingsSearch.tags(List.of(en.get(row.tagsKey()).getAsString())).size() >= 2, row + ": too few search tags");
        }
    }

    @Test
    @DisplayName("hints are one short line — the list cuts anything longer with an ellipsis")
    void hintsAreShort() throws IOException {
        JsonObject en = JsonParser.parseString(Files.readString(RepoPaths.langFile("en_us"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        for (ClientOptionsTab.Row row : ClientOptionsTab.Row.values()) {
            if (row.captionKey() == null || ClientOptionsTab.isHeading(row)) continue;
            String hint = en.get(row.captionKey() + ".hint").getAsString();
            // ~180px of 5-6px glyphs at GUI scale 1 beside a 100px control; longer reads as cut.
            assertTrue(hint.length() <= 44, row + ": hint too long to fit the row: \"" + hint + "\"");
            assertFalse(hint.endsWith("."), row + ": a hint is a fragment, not a sentence: \"" + hint + "\"");
        }
    }

    @Test
    @DisplayName("Pinned preview: rows that fit keep their height; too many leave the preview 40% and scroll")
    void pinnedListHeight_keepsThePreviewItsShare() {
        assertEquals(300, ClientOptionsTab.pinnedListHeight(800, 300), "short list: the preview gets the rest");
        assertEquals(480, ClientOptionsTab.pinnedListHeight(800, 830), "long list: 40% of 800 stays the preview's");
        assertEquals(40, ClientOptionsTab.pinnedListHeight(100, 830), "tiny tab: the preview keeps its 60 px floor");
        assertEquals(0, ClientOptionsTab.pinnedListHeight(50, 830), "never negative");
    }

    // ---- Perk effects + Sky edge + Star layout (Train) and Faster sky (Performance): perks-on worlds only ----

    @Test
    @DisplayName("Perk view, Perk effects, Sky edge, then Star layout end the Train tab, and Faster sky precedes the Performance tips, only where perks are on")
    void starLayoutOnlyWithPerks() {
        for (boolean chinese : BOOLS) for (boolean translate : BOOLS) for (boolean writable : BOOLS) for (boolean dev : BOOLS) {
            for (ClientOptionsTab tab : ClientOptionsTab.values()) {
                List<ClientOptionsTab.Row> off = ClientOptionsTab.rowsFor(tab, chinese, translate, writable, dev, false);
                List<ClientOptionsTab.Row> on = ClientOptionsTab.rowsFor(tab, chinese, translate, writable, dev, true);
                assertFalse(off.contains(ClientOptionsTab.Row.STAR_LAYOUT), tab + ": shown with perks off");
                assertFalse(off.contains(ClientOptionsTab.Row.PERK_VIEW), tab + ": perk view shown with perks off");
                assertFalse(off.contains(ClientOptionsTab.Row.PERK_EFFECTS), tab + ": perk effects shown with perks off");
                assertFalse(off.contains(ClientOptionsTab.Row.SKY_EDGE), tab + ": sky edge shown with perks off");
                assertFalse(off.contains(ClientOptionsTab.Row.FASTER_SKY), tab + ": faster sky shown with perks off");
                if (tab == ClientOptionsTab.PERFORMANCE) {
                    assertEquals(ClientOptionsTab.Row.PERFORMANCE_TIPS, on.get(on.size() - 1), "the tips stay last");
                    assertEquals(ClientOptionsTab.Row.FASTER_SKY, on.get(on.size() - 2), "Faster sky sits just before them");
                    assertEquals(off.subList(0, off.size() - 1), on.subList(0, on.size() - 2), "and changes nothing before it");
                    continue;
                }
                if (tab != ClientOptionsTab.TRAIN) {
                    assertEquals(off, on, tab + ": perks change a tab they shouldn't");
                    continue;
                }
                assertEquals(ClientOptionsTab.Row.STAR_LAYOUT, on.get(on.size() - 1), "Star layout is the Train tab's last row");
                assertEquals(ClientOptionsTab.Row.SKY_EDGE, on.get(on.size() - 2), "Sky edge sits just before it");
                assertEquals(ClientOptionsTab.Row.PERK_EFFECTS, on.get(on.size() - 3), "and Perk effects before that");
                assertEquals(ClientOptionsTab.Row.PERK_VIEW, on.get(on.size() - 4), "Perk view leads them");
                assertEquals(off, on.subList(0, on.size() - 4), "and they change nothing before them");
            }
        }
    }

    @Test
    @DisplayName("Mods tab: the creative-inventory rows show only in Creative")
    void creativeRowsOnlyInCreative() {
        List<ClientOptionsTab.Row> survival = ClientOptionsTab.rowsFor(ClientOptionsTab.MODS, false, false, true, false, false, false);
        List<ClientOptionsTab.Row> creative = ClientOptionsTab.rowsFor(ClientOptionsTab.MODS, false, false, true, false, false, true);
        assertFalse(survival.contains(ClientOptionsTab.Row.CREATIVE_MOD_BLOCK_TABS));
        assertFalse(survival.contains(ClientOptionsTab.Row.CREATIVE_MOD_BLOCKS_IN_SEARCH));
        assertTrue(creative.contains(ClientOptionsTab.Row.CREATIVE_MOD_BLOCK_TABS));
        assertTrue(creative.contains(ClientOptionsTab.Row.CREATIVE_MOD_BLOCKS_IN_SEARCH));
        assertFalse(survival.contains(ClientOptionsTab.Row.BETTER_NETHER_TABS));
        assertTrue(creative.contains(ClientOptionsTab.Row.BETTER_NETHER_TABS));
        assertEquals(survival.size() + 3, creative.size());
    }

    @Test
    @DisplayName("Mods tab: the Ragdoll key switch follows the Weapon Master key")
    void ragdollKeyRow() {
        for (boolean creative : new boolean[] {false, true}) {
            List<ClientOptionsTab.Row> rows = ClientOptionsTab.rowsFor(ClientOptionsTab.MODS, false, false, true, false, false, creative);
            int wm = rows.indexOf(ClientOptionsTab.Row.WEAPON_MASTER_KEY);
            assertTrue(wm >= 0);
            assertEquals(ClientOptionsTab.Row.RAGDOLL_KEY, rows.get(wm + 1));
        }
    }

    /** The Distant Horizons row shows only with the mod installed, and sits right over the tips. */
    @Test
    void distantHorizonsRowNeedsTheMod() {
        assertFalse(ClientOptionsTab.rowsFor(ClientOptionsTab.PERFORMANCE, false, false, true, false, true, false, false)
                .contains(ClientOptionsTab.Row.DH_PERFORMANCE));
        List<ClientOptionsTab.Row> rows =
                ClientOptionsTab.rowsFor(ClientOptionsTab.PERFORMANCE, false, false, true, false, true, false, true);
        int at = rows.indexOf(ClientOptionsTab.Row.DH_PERFORMANCE);
        assertTrue(at >= 0);
        assertEquals(ClientOptionsTab.Row.PERFORMANCE_TIPS, rows.get(at + 1));
        for (ClientOptionsTab tab : ClientOptionsTab.values()) {
            if (tab == ClientOptionsTab.PERFORMANCE) continue;
            assertFalse(ClientOptionsTab.rowsFor(tab, true, true, true, true, true, true, true)
                    .contains(ClientOptionsTab.Row.DH_PERFORMANCE), tab.name());
        }
    }
}
