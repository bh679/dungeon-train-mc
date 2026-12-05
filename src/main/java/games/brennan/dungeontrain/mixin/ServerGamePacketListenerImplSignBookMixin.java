package games.brennan.dungeontrain.mixin;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import games.brennan.dungeontrain.discord.SharedBookReporter;
import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.editor.EditorPlotScope;
import games.brennan.dungeontrain.event.LiveMomentEvents;
import games.brennan.dungeontrain.event.ReadingLanguagesMirror;
import games.brennan.dungeontrain.event.SharedBookGate;
import games.brennan.dungeontrain.event.LiveModeration;
import games.brennan.dungeontrain.moderation.LiveModerationScope;
import games.brennan.dungeontrain.moderation.LiveWordList;
import games.brennan.dungeontrain.moderation.PatternCensor;
import games.brennan.dungeontrain.moderation.TextCensor;
import games.brennan.dungeontrain.player.ServerLiveStatus;
import games.brennan.dungeontrain.narrative.BookFactory;
import games.brennan.dungeontrain.narrative.BookSafeText;
import games.brennan.dungeontrain.narrative.BookSuspensionMessage;
import games.brennan.dungeontrain.narrative.BookUploadSuspensions;
import games.brennan.dungeontrain.narrative.DeathNoteSigning;
import games.brennan.dungeontrain.narrative.DeathNoteTitleLocalization;
import games.brennan.dungeontrain.narrative.EditorBookAuthorPending;
import games.brennan.dungeontrain.narrative.PriorityBookPending;
import games.brennan.dungeontrain.narrative.EditorAuthoredBookTag;
import games.brennan.dungeontrain.narrative.NoteKind;
import games.brennan.dungeontrain.narrative.LetterLecternEvents;
import games.brennan.dungeontrain.narrative.LetterSigning;
import games.brennan.dungeontrain.narrative.PlayerWrittenBookTag;
import games.brennan.dungeontrain.narrative.SharedBookMessage;
import games.brennan.dungeontrain.narrative.SharedBookTag;
import games.brennan.dungeontrain.narrative.SignedCarriageTag;
import games.brennan.dungeontrain.net.BookSuspensionSyncPacket;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Community shared books — CONTRIBUTION half. Intercepts vanilla book signing so a signed book &amp;
 * quill is <b>uploaded</b> to the Dungeon Train relay and <b>burned away</b> in the player's hand
 * instead of becoming a kept written book.
 *
 * <p>Target: {@code ServerGamePacketListenerImpl#signBook(FilteredText, List&lt;FilteredText&gt;, int)}
 * (1.21.1 Mojmap; the {@code slot} is the player's inventory slot holding the writable book &amp; quill).
 * At HEAD, when {@link SharedBookGate#canContribute} passes, we:</p>
 * <ol>
 *   <li>fire-and-forget upload the raw title + author + pages to the relay,</li>
 *   <li>remove the writable book from the player's slot,</li>
 *   <li>build a plain written book, stamp it {@link SharedBookTag} ("burn me"), and drop it — the
 *       existing {@code StartingBookEvents.onEntityJoinLevel} handler animates + consumes it, and</li>
 *   <li>cancel vanilla signing so no written book is ever placed back in the slot.</li>
 * </ol>
 *
 * <p>When the gate fails (feature off, or the client hasn't granted network consent), we return
 * without cancelling — vanilla signs the book normally and the player keeps it. The whole body is
 * wrapped no-throw: any failure before {@code ci.cancel()} logs and returns without cancelling, so a
 * bug here degrades to vanilla signing rather than dropping the player's packet handler.</p>
 *
 * <p>Independent of the above: every signed book — either branch — is stamped with the carriage index
 * the signer was standing in ({@link SignedCarriageTag}), via a carriage index captured at HEAD and
 * consumed either inline (community branch) or by a second {@code @At("RETURN")} injector once vanilla
 * finishes signing (the branch where the player actually keeps the book).</p>
 *
 * <p>Signing inside an <b>editor plot</b> short-circuits all of the above: the HEAD injector returns
 * without cancelling, so vanilla signs and the author keeps a plain written book, and the RETURN
 * injector stamps {@link EditorAuthoredBookTag} instead of {@link PlayerWrittenBookTag}. An author
 * hand-writing a lore book to stock a carriage's loot chest is producing content, not contributing a
 * community book or arming a live mechanic — so the letter / Death Note / community branches are all
 * skipped, and the book stays inert until a player takes it out of a chest on the live train. That
 * branch is also the only one that honours a <b>custom author name</b>: the sign screen sends one
 * ahead of vanilla's edit packet ({@link EditorBookAuthorPending}), the HEAD injector consumes it
 * on EVERY sign so it can never leak onto a live-train book, and the RETURN injector re-credits the
 * signed prop book to it.</p>
 *
 * <p>That second, vanilla-signing branch is also where {@link PlayerWrittenBookTag} gets stamped —
 * unconditionally, regardless of carriage — so a book you write and keep (rather than contribute) still
 * burns once it's been read, the same as starting/random books. See
 * {@link games.brennan.dungeontrain.narrative.BurnableBookTag}.</p>
 */
@Mixin(net.minecraft.server.network.ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplSignBookMixin {

    @Shadow public ServerPlayer player;

    private static final Logger DUNGEONTRAIN$LOGGER = LogUtils.getLogger();

    /**
     * Carriage index ({@link TrainCarriageAppender#lastCarriageIndex}) captured at the top of
     * {@link #dungeontrain$interceptSignBook}, consumed by {@link #dungeontrain$stampVanillaSignedBook}
     * once vanilla finishes signing. One {@code ServerGamePacketListenerImpl} per connection, packets
     * processed sequentially on the server thread, so a plain field is safe here.
     */
    private Integer dungeontrain$pendingSignCarriage;

    /**
     * Whether the signer was standing in an editor plot when {@link #dungeontrain$interceptSignBook}
     * ran, consumed by {@link #dungeontrain$stampVanillaSignedBook} to choose which burn tag the kept
     * book gets. Same single-connection, server-thread-sequential reasoning as the field above.
     */
    private boolean dungeontrain$signedInEditorPlot;

    /**
     * Custom author name taken from {@link EditorBookAuthorPending} at HEAD — raw client input,
     * sanitized at the point of use. Consumed on every sign regardless of branch; applied only on the
     * editor-plot branch. Same single-connection reasoning as the fields above.
     */
    private String dungeontrain$pendingEditorAuthor;

    /**
     * Live Eye text filter: the title and pages with listed words masked, set at HEAD while someone is
     * live and anything matched, so the vanilla-signing branch's RETURN injector can rewrite the kept
     * book; null when nothing changed. Consumed by the RETURN injector.
     */
    private String dungeontrain$censoredTitle;
    private List<String> dungeontrain$censoredPages;

    /**
     * Locale this book is filed under, taken at HEAD from {@link ReadingLanguagesMirror#takeBookLanguage}:
     * the sign-screen language pick when it is one of the signer's reading languages, else their game
     * language. Consumed on every sign so a pick can't leak into a later book.
     */
    private String dungeontrain$bookLanguage;

    /**
     * Whether the sign page's "Use a Priority Book" was ticked, taken at HEAD from
     * {@link PriorityBookPending}. Consumed on every sign, applied only to a community shared book.
     */
    private boolean dungeontrain$priorityBook;

    /**
     * The reply this Book and Quill was handed over for (the Reply button, {@code ReplyStart}), read at
     * HEAD off the item itself. Titles the book {@code Re:"…"} on every path, and adds {@code replyTo}
     * to the upload. Null for an ordinary book.
     */
    private games.brennan.dungeontrain.narrative.reply.ReplyTag.Draft dungeontrain$replyDraft;

    @Inject(method = "signBook", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$interceptSignBook(FilteredText title, List<FilteredText> pages, int slot,
                                                CallbackInfo ci) {
        ServerPlayer earlyPlayer = this.player;
        this.dungeontrain$pendingSignCarriage = earlyPlayer != null
                ? TrainCarriageAppender.lastCarriageIndex(earlyPlayer.getUUID())
                : null;
        this.dungeontrain$signedInEditorPlot = false;
        // Always consumed, even when the branch below never uses it: a name typed for a prop book
        // must not survive to credit a later community book, letter or Note.
        this.dungeontrain$pendingEditorAuthor = earlyPlayer != null
                ? EditorBookAuthorPending.take(earlyPlayer.getUUID())
                : null;
        this.dungeontrain$bookLanguage = earlyPlayer != null
                ? ReadingLanguagesMirror.takeBookLanguage(earlyPlayer)
                : null;
        // Consume-once, like the author above: a tick on one sign page must never spend on a later book.
        this.dungeontrain$priorityBook = earlyPlayer != null && PriorityBookPending.take(earlyPlayer.getUUID());
        this.dungeontrain$censoredTitle = null;
        this.dungeontrain$censoredPages = null;
        this.dungeontrain$replyDraft = null;
        try {
            ServerPlayer serverPlayer = this.player;
            if (serverPlayer == null) return;

            // Only intercept a real writable book & quill in the target slot — mirrors vanilla's own
            // WRITABLE_BOOK_CONTENT guard so a spoofed slot index can't make us burn something else.
            // (Read-only; validated ahead of either branch below.)
            ItemStack writable = serverPlayer.getInventory().getItem(slot);
            if (writable.isEmpty() || !writable.has(DataComponents.WRITABLE_BOOK_CONTENT)) {
                return;
            }
            this.dungeontrain$replyDraft =
                    games.brennan.dungeontrain.narrative.reply.ReplyTag.readDraft(writable).orElse(null);

            // Editor plot — the signer is authoring content, not playing. Let vanilla sign and keep the
            // book (the RETURN injector stamps EditorAuthoredBookTag rather than PlayerWrittenBookTag,
            // so it stays inert until a player finds it in the live train). Deliberately ahead of the
            // lectern-letter / Death Note / community-contribution branches below: a prop book must not
            // fire a live mechanic or push curated text to the relay.
            //
            // Also ahead of the upload-suspension check: a prop book uploads nothing, so a paused
            // author is still free to write content.
            if (EditorPlotScope.isInsideAnyPlot(serverPlayer)) {
                this.dungeontrain$signedInEditorPlot = true;
                return;
            }

            // Live Eye text filter — while someone is live, listed words in the title and pages are masked
            // before any branch below sees them (letters, Notes, the community upload and the kept book
            // alike), and the writer takes a strike. Fail-open inside this try: a filter fault signs as-is.
            dungeontrain$censorForLive(serverPlayer, title, pages);

            // Uploads paused — the relay refused a book this player had already sent (see
            // BookUploadSuspensions). Signing is off ENTIRELY for the window: community books,
            // lectern letters, Death Notes and Love Notes alike. Notes never upload, so this is a
            // policy choice rather than a technical one — it keeps the rule one line long, and it is
            // what the greyed-out Sign button on the client already tells the player.
            //
            // Fall through WITHOUT cancelling, exactly as a failed consent gate does: vanilla signs
            // the book and the player keeps their writing rather than burning it for nothing.
            if (BookUploadSuspensions.isSuspended(serverPlayer.getUUID())) {
                long left = BookUploadSuspensions.remainingSec(serverPlayer.getUUID());
                serverPlayer.sendSystemMessage(BookSuspensionMessage.blocked(
                        WorldInfoReporter.clientLanguage(serverPlayer), left));
                // Re-assert the window: a client that got this far had a stale or missing one.
                PacketDistributor.sendToPlayer(serverPlayer,
                        BookSuspensionSyncPacket.of(left, 0));
                return;
            }

            String titleStr = this.dungeontrain$replyDraft != null
                    ? this.dungeontrain$replyDraft.title()
                    : this.dungeontrain$censoredTitle != null ? this.dungeontrain$censoredTitle : title.raw();
            String author = serverPlayer.getName().getString();
            List<String> pageStrs = this.dungeontrain$censoredPages != null
                    ? this.dungeontrain$censoredPages
                    : pages.stream().map(FilteredText::raw).toList();

            // The Live Eye streamer's book goes to the stream's Live chat (title + first lines, already
            // masked above) whichever branch below takes it; their client decides whether to share.
            LiveMomentEvents.onBookSigned(serverPlayer, titleStr, pageStrs);

            // Lectern letter — the sign was opened from a lectern (LetterLecternEvents recorded it on the
            // right-click). A lectern sign is always a letter, taking priority over the Death Note /
            // shared-book branches: route to the per-life narrative-series upload + burn at the lectern.
            GlobalPos pendingLectern = LetterLecternEvents.consumePending(serverPlayer.getUUID());
            if (pendingLectern != null) {
                LetterSigning.handleSigning(serverPlayer, pendingLectern, titleStr, author, pageStrs, writable,
                        this.dungeontrain$bookLanguage);
                ci.cancel();
                DUNGEONTRAIN$LOGGER.debug("[DungeonTrain] Letter: {} signed a lectern letter", author);
                return;
            }

            // Death Note curse / Love Note — a book titled "Death Note" or "Love Note" (any
            // caps/spacing) is a personal + relay mechanic, NOT a community contribution: it runs
            // independently of the shared-book consent gate and never uploads its text. Handled
            // locally; vanilla signing is cancelled. The trigger matches ANY language's title for
            // that kind (e.g. zh_cn "死亡笔记") for every player, plus English always — all
            // case/space-insensitive (DeathNoteTitleLocalization derives the localized titles from
            // each language's instruction-book title).
            NoteKind noteKind = NoteKind.of(titleStr,
                    DeathNoteTitleLocalization.all(NoteKind.DEATH),
                    DeathNoteTitleLocalization.all(NoteKind.LOVE),
                    DeathNoteTitleLocalization.all(NoteKind.DUEL));
            if (noteKind != null && dungeontrain$isNoteKindEnabled(noteKind)) {
                if (noteKind == NoteKind.DUEL) {
                    games.brennan.dungeontrain.duel.DuelNoteSigning.handleSigning(
                            serverPlayer, titleStr, author, pageStrs, writable);
                } else {
                    DeathNoteSigning.handleSigning(serverPlayer, noteKind, titleStr, author, pageStrs, writable);
                }
                ci.cancel();
                DUNGEONTRAIN$LOGGER.debug("[DungeonTrain] Note: {} signed a {}", author, noteKind.trophyTitle());
                return;
            }

            // Community shared book — gated on feature flag + client network consent. Gate fails →
            // let vanilla sign normally (player keeps the written book, no upload, no burn).
            if (!SharedBookGate.canContribute(serverPlayer)) return;
            // A reply needs a relay that keeps reply chains; an older one would put it in everyone's
            // loot with no chain gate. Without one it signs and stays with the writer, like no consent.
            if (this.dungeontrain$replyDraft != null
                    && !games.brennan.dungeontrain.narrative.reply.ReplyRelay.supported()) return;

            // Fire-and-forget upload of the authored text (no-throw internally). The author's client
            // language (vanilla-synced ClientInformation, "" when unknown) is stamped so the relay can
            // store it for language-matched delivery.
            String lang = this.dungeontrain$bookLanguage != null
                    ? this.dungeontrain$bookLanguage
                    : WorldInfoReporter.clientLanguage(serverPlayer);
            SharedBookReporter.submit(serverPlayer.getUUID(), author, titleStr, pageStrs, lang,
                    this.dungeontrain$priorityBook,
                    this.dungeontrain$replyDraft != null ? this.dungeontrain$replyDraft.parentId() : 0);

            // Remove one writable book from the player's slot — they keep nothing.
            writable.shrink(1);

            // Build the burn book and drop it; the EntityJoinLevelEvent burn handler registers it.
            ItemStack bookStack = BookFactory.buildPlainBook(titleStr, author, pageStrs);
            SharedBookTag.stamp(bookStack);
            if (this.dungeontrain$pendingSignCarriage != null) {
                SignedCarriageTag.stamp(bookStack, this.dungeontrain$pendingSignCarriage);
            }
            this.dungeontrain$pendingSignCarriage = null;
            serverPlayer.drop(bookStack, /*dropAround*/ false, /*includeThrowerName*/ false);

            // A gray "sent into the void" chat line as it burns — same style as the offline @dev reply.
            serverPlayer.sendSystemMessage(SharedBookMessage.random(serverPlayer.getRandom()));

            // One-shot "signed a book" advancement — fires regardless of whether the fire-and-forget
            // upload above eventually succeeds; signing is the local action being rewarded here.
            ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(serverPlayer, "signed_shared_book");
            // Pen Pal: the book sent was a reply to a stranger's book (it only reaches here once it was sent).
            if (this.dungeontrain$replyDraft != null) {
                ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(serverPlayer, "replied_shared_book");
            }

            // Count it for the death-screen "books written" cargo icon (per-run tally).
            serverPlayer.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).incrementBooksWritten();
            games.brennan.dungeontrain.narrative.reply.ReplyUnlock.onBookWritten(serverPlayer);

            // Their self page no longer counts everything they have written. Dropped rather than
            // re-fetched here: the upload above is still in flight, and the next author room planned
            // near them asks for a fresh page anyway.
            games.brennan.dungeontrain.portal.PortalRoomAuthorLocks.forgetSelf(serverPlayer);

            ci.cancel();
            DUNGEONTRAIN$LOGGER.debug("[DungeonTrain] SharedBook: {} signed a book — uploaded + dropped to burn",
                    author);
        } catch (Throwable t) {
            // Anything went wrong before we cancelled: do NOT cancel — fall through to vanilla signing
            // so the player at least keeps a normal book rather than losing it to a half-run intercept.
            DUNGEONTRAIN$LOGGER.warn("[DungeonTrain] SharedBook: sign interception failed, falling back to vanilla: {}",
                    t.toString());
        }
    }

    /**
     * Re-credit a freshly signed prop book to the author's chosen name. Vanilla has just written
     * {@code WRITTEN_BOOK_CONTENT} with the player's real name; when a sanitized, non-blank custom
     * name that differs from it is pending, the component is replaced with a copy carrying that
     * name (title, generation, pages and resolved flag untouched). Returns the name the book ends up
     * credited to. Fail-open: any fault leaves vanilla's credit in place.
     */
    private static String dungeontrain$applyCustomAuthor(ItemStack signed, String pendingAuthor, String realName) {
        if (pendingAuthor == null) return realName;
        try {
            String custom = BookSafeText.sanitizeAndClampName(pendingAuthor, EditorBookAuthorPending.MAX_AUTHOR_LENGTH);
            if (custom.isBlank() || custom.equals(realName)) return realName;
            WrittenBookContent current = signed.get(DataComponents.WRITTEN_BOOK_CONTENT);
            if (current == null) return realName;
            signed.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                    current.title(), custom, current.generation(), current.pages(), current.resolved()));
            return custom;
        } catch (Throwable t) {
            DUNGEONTRAIN$LOGGER.warn("[DungeonTrain] EditorAuthoredBook: custom author not applied, keeping {}: {}",
                    realName, t.toString());
            return realName;
        }
    }

    /** Mask listed words while anyone is live; records one strike when a strike-list word was masked. Never throws. */
    private void dungeontrain$censorForLive(ServerPlayer serverPlayer, FilteredText title, List<FilteredText> pages) {
        try {
            if (!LiveModerationScope.serverActive(ServerLiveStatus.isAnyoneLive(serverPlayer.getServer()))) return;
            var words = LiveWordList.effective();
            var mild = LiveWordList.mild();
            java.util.List<String> hits = new java.util.ArrayList<>();
            StringBuilder evidence = new StringBuilder();
            TextCensor.Result t = TextCensor.censor(title.raw(), words, mild);
            TextCensor.Result tp = PatternCensor.censor(t.text());
            hits.addAll(t.hits());
            if (!t.hits().isEmpty()) evidence.append("[title] ").append(title.raw());
            java.util.List<String> out = new java.util.ArrayList<>(pages.size());
            boolean changed = t.changed();
            boolean linksHidden = tp.changed();
            for (FilteredText page : pages) {
                TextCensor.Result r = TextCensor.censor(page.raw(), words, mild);
                TextCensor.Result rp = PatternCensor.censor(r.text());
                out.add(rp.text());
                hits.addAll(r.hits());
                changed |= r.changed();
                linksHidden |= rp.changed();
                if (!r.hits().isEmpty() && evidence.length() < 400) evidence.append(evidence.length() > 0 ? " | " : "").append(page.raw());
            }
            if (!changed && !linksHidden) return;
            this.dungeontrain$censoredTitle = tp.text();
            this.dungeontrain$censoredPages = List.copyOf(out);
            if (!hits.isEmpty()) LiveModeration.strike(serverPlayer, "book_sign", hits, evidence.toString());
            if (linksHidden) LiveModeration.warnLinkHidden(serverPlayer);
        } catch (Throwable e) {
            DUNGEONTRAIN$LOGGER.debug("[DungeonTrain] live text filter skipped a book: {}", e.toString());
        }
    }

    /** Rewrite a vanilla-signed book's title and pages with the censored text captured at HEAD. Fail-open. */
    private static void dungeontrain$applyCensoredText(ItemStack signed, String title, List<String> pages) {
        try {
            WrittenBookContent current = signed.get(DataComponents.WRITTEN_BOOK_CONTENT);
            if (current == null) return;
            List<Filterable<Component>> newPages = pages.stream()
                    .map(p -> Filterable.passThrough((Component) Component.literal(p))).toList();
            signed.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                    Filterable.passThrough(title), current.author(), current.generation(), newPages, current.resolved()));
        } catch (Throwable t) {
            DUNGEONTRAIN$LOGGER.warn("[DungeonTrain] live text filter: censored book not rewritten: {}", t.toString());
        }
    }

    /**
     * Death and Love Notes each have their own feature flag, so either mechanic can be turned off
     * independently; a Duel Note rides the Death Note's (it is the same family of curse).
     */
    private static boolean dungeontrain$isNoteKindEnabled(NoteKind kind) {
        return kind == NoteKind.LOVE
            ? games.brennan.dungeontrain.config.DungeonTrainConfig.isLoveNotesEnabled()
            : games.brennan.dungeontrain.config.DungeonTrainConfig.isDeathNotesEnabled();
    }

    /**
     * Fires after vanilla's own {@code signBook} body runs — only reached when the HEAD injector above
     * did NOT cancel (i.e. the vanilla-signing branch: the community-contribution gate failed, or the
     * HEAD injector's own try block threw before reaching {@code ci.cancel()}). Stamps whatever ended up
     * in {@code slot} — if vanilla actually put a written book there — with {@link PlayerWrittenBookTag}
     * (so it burns after being read, see {@link games.brennan.dungeontrain.narrative.BurnableBookTag})
     * and, when a carriage index was captured at HEAD, with {@link SignedCarriageTag}. The two stamps
     * are independent: the carriage stamp is a no-op when the player wasn't near a train at sign time,
     * but the burn-after-read stamp always applies to a real signed book regardless.
     *
     * <p>The editor-plot branch swaps both: {@link EditorAuthoredBookTag} takes the place of
     * {@link PlayerWrittenBookTag} (held-gated rather than unconditional, so the author can build with
     * the book), and no {@link SignedCarriageTag} is stamped — a live-train carriage index means
     * nothing for a book signed in a plot.</p>
     */
    @Inject(method = "signBook", at = @At("RETURN"))
    private void dungeontrain$stampVanillaSignedBook(FilteredText title, List<FilteredText> pages, int slot,
                                                      CallbackInfo ci) {
        Integer carriage = this.dungeontrain$pendingSignCarriage;
        this.dungeontrain$pendingSignCarriage = null;
        boolean inEditorPlot = this.dungeontrain$signedInEditorPlot;
        this.dungeontrain$signedInEditorPlot = false;
        String pendingAuthor = this.dungeontrain$pendingEditorAuthor;
        this.dungeontrain$pendingEditorAuthor = null;
        String censoredTitle = this.dungeontrain$censoredTitle;
        List<String> censoredPages = this.dungeontrain$censoredPages;
        this.dungeontrain$censoredTitle = null;
        this.dungeontrain$censoredPages = null;
        games.brennan.dungeontrain.narrative.reply.ReplyTag.Draft replyDraft = this.dungeontrain$replyDraft;
        this.dungeontrain$replyDraft = null;

        ServerPlayer serverPlayer = this.player;
        if (serverPlayer == null) return;

        ItemStack signed = serverPlayer.getInventory().getItem(slot);
        if (signed.isEmpty() || !signed.has(DataComponents.WRITTEN_BOOK_CONTENT)) return;

        if (censoredPages != null && !inEditorPlot) {
            dungeontrain$applyCensoredText(signed, censoredTitle, censoredPages);
        }

        if (replyDraft != null) {
            // A reply kept by its writer (no consent, uploads paused, or an older relay) still reads Re:"…".
            games.brennan.dungeontrain.narrative.reply.ReplyTag.clearDraft(signed);
            WrittenBookContent wc = signed.get(DataComponents.WRITTEN_BOOK_CONTENT);
            if (wc != null && !inEditorPlot) {
                signed.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                        net.minecraft.server.network.Filterable.passThrough(replyDraft.title()),
                        wc.author(), wc.generation(), wc.pages(), wc.resolved()));
            }
        }

        if (inEditorPlot) {
            EditorAuthoredBookTag.stamp(signed);
            String credited = dungeontrain$applyCustomAuthor(signed, pendingAuthor, serverPlayer.getName().getString());
            DUNGEONTRAIN$LOGGER.info("[DungeonTrain] EditorAuthoredBook: {} signed a book in an editor plot as \"{}\" — inert until found in the live train",
                    serverPlayer.getName().getString(), credited);
            return;
        }

        PlayerWrittenBookTag.stamp(signed);

        if (carriage != null) {
            SignedCarriageTag.stamp(signed, carriage);
        }
    }
}
