package games.brennan.dungeontrain.client.links;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;

/**
 * Session-scoped holder for the official outbound links (Discord invite, Bilibili channel, Patreon,
 * direct-payment, hosting affiliate). Baked-in fallbacks ship in the jar so every screen works
 * offline; when the relay is reachable the values from {@code GET /<CAP>/links} overlay them,
 * letting a rotated link (new invite, changed payment provider, updated affiliate deal) reach
 * already-shipped jars.
 *
 * <p>Mirrors {@link games.brennan.dungeontrain.client.version.VersionCheckState}: one JVM, one
 * successful fetch — repeat {@link #ensureFetched()} calls are idempotent unless the previous
 * attempt failed, in which case the next title-screen build retries. All writes happen on the
 * fetcher's HTTP completion thread; readers only touch {@code volatile} fields.</p>
 *
 * <p>Each relay value is validated independently ({@link LinkPolicy#allowed}) — a missing or
 * malformed key degrades to that key's baked fallback (or to null for the relay-only payment keys)
 * rather than breaking the link. A payment key's relay value is used only when it carries a valid
 * signature ({@link PaymentLinkSignature}); an unsigned one degrades the same way.</p>
 */
public final class OfficialLinks {

    // Baked fallbacks — keep in lock-step with the relay's links.js DEFAULTS.
    static final String FALLBACK_DISCORD =
            "https://discord.gg/jdKAwb6rbW";
    static final String FALLBACK_PATREON =
            "https://www.patreon.com/brennanhatton";
    /** Revolut direct-donation base ($25 AUD default); callers may append an encoded note suffix. */
    static final String FALLBACK_PAYMENT =
            "https://revolut.me/brennacg7?currency=AUD&amount=2500&note=Dungeon%20Train%20";
    static final String FALLBACK_AFFILIATE =
            "https://billing.kinetichosting.com/aff.php?aff=1461";
    /**
     * The Bilibili channel — the community link offered to Chinese-language clients, for whom the
     * Discord invite is a dead end (Discord is blocked in mainland China). Baked like the others
     * rather than relay-only: the players who need it are exactly the ones least likely to have a
     * clean route to the relay, so it must work with no fetch at all.
     */
    static final String FALLBACK_BILIBILI =
            "https://space.bilibili.com/3707029436762273";
    /** Brennan's own channels — the icon row at the bottom of the Videos page. Baked like Bilibili. */
    static final String FALLBACK_YOUTUBE =
            "https://www.youtube.com/brennanhatton93";
    static final String FALLBACK_INSTAGRAM =
            "https://instagram.com/brennanhatton";
    /**
     * The China-facing payment link (a Stripe link; WeChat Pay today) has NO baked fallback on
     * purpose — it is relay-only. Patreon and Revolut are both walled in mainland China, so this is
     * the one route that works there; but until the relay serves {@code payment_cn}, {@link
     * #paymentCn()} returns null and every screen keeps its pre-existing behaviour. That lets the
     * link go live for already-shipped jars the moment {@code PAYMENT_CN_URL} is set on the relay,
     * with no rebuild and no re-release.
     */

    /**
     * The public approved-mod whitelist page — where players see which mods count and what has been
     * suggested. Linked from the Unsupported Mods screen.
     */
    static final String FALLBACK_MOD_WHITELIST =
            "https://dungeon.training/mods/";

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Sanitized relay overlay — only ever swapped whole, never mutated. */
    private static volatile Map<String, String> relay = Map.of();
    private static volatile boolean attempted;
    private static volatile boolean failed;

    private OfficialLinks() {}

    /** Kick off the one-per-session relay fetch (retrying a previously failed attempt). */
    public static void ensureFetched() {
        if (!attempted || failed) {
            attempted = true;
            failed = false;
            OfficialLinksFetcher.fetchAsync();
        }
    }

    public static String discord()   { return resolve("discord", FALLBACK_DISCORD); }
    public static String patreon()   { return resolve("patreon", FALLBACK_PATREON); }
    public static String payment()   { return resolve("payment", FALLBACK_PAYMENT); }
    public static String affiliate() { return resolve("affiliate", FALLBACK_AFFILIATE); }
    /** The Bilibili channel — shown above Discord on Chinese-language clients, and only there. */
    public static String bilibili()  { return resolve("bilibili", FALLBACK_BILIBILI); }
    /** Brennan's YouTube channel — the Videos page's channel row. */
    public static String youtube()   { return resolve("youtube", FALLBACK_YOUTUBE); }
    /** Brennan's Instagram — the Videos page's channel row. */
    public static String instagram() { return resolve("instagram", FALLBACK_INSTAGRAM); }
    public static String modWhitelist() { return resolve("mod_whitelist", FALLBACK_MOD_WHITELIST); }

    /**
     * One of Dungeon Train's social accounts ({@link SocialLinks}): the relay's {@code social_<id>}
     * if it served a valid one, else {@code bakedUrl}.
     */
    public static String social(String id, String bakedUrl) { return resolve("social_" + id, bakedUrl); }

    /** The China payment link, or {@code null} when the relay has not served a valid one. */
    public static String paymentCn() { return resolve("payment_cn", null); }

    /**
     * The relay's Community Rewards checkout route ({@code /rewards/pay}), or null until the relay
     * serves it: null keeps every reward's Give button greyed ("Soon").
     */
    public static String rewardsPay() { return resolve("rewards_pay", null); }

    /**
     * The relay's own checkout route, which builds a Stripe Checkout Session carrying the player's
     * name already filled into the display-name field — something a raw Stripe link cannot do, since
     * a Payment Link accepts no custom-field prefill from its URL.
     *
     * <p>Relay-only and separate from {@link #paymentCn()} on purpose. Jars shipped before this
     * existed read only {@code payment_cn} and are untouched by it; unsetting the key on the relay
     * drops even new jars back to the raw link with no rebuild. The China route stays gated on
     * {@code payment_cn}, so this key never changes WHO is offered the button — only where it
     * points.</p>
     */
    public static String paymentCnCheckout() { return resolve("payment_cn_checkout", null); }

    /**
     * The checkout route served to <b>every</b> client, backing the three named price points (see
     * {@link games.brennan.dungeontrain.client.support.SupportTier}). In practice it points at the
     * same relay route as {@link #paymentCnCheckout()} — that route already offers card alongside
     * WeChat Pay, so it is China-<i>named</i>, not China-limited.
     *
     * <p>It is nevertheless a separate key, because {@code payment_cn_checkout} doubles as the China
     * route's kill switch: unsetting it to pull the China button must not also strip the price
     * points from everyone else. The fallback to it exists only so a relay that predates
     * {@code payment_checkout} still lights the tiers up.</p>
     *
     * <p>Relay-only, so a client that cannot reach the relay gets null and both screens fall back to
     * the open-ended options they have always shown. There is deliberately no baked default: a
     * Stripe URL guessed offline would be three dead buttons in front of someone trying to pay.</p>
     */
    public static String paymentCheckout() {
        String general = resolve("payment_checkout", null);
        return general != null ? general : paymentCnCheckout();
    }

    /**
     * Called by the fetcher with the raw relay map and the payment links whose signatures verified
     * ({@link PaymentLinkSignature#verifiedUrls}); invalid entries are dropped, valid ones kept.
     */
    static void accept(Map<String, String> raw, Map<String, String> signedPayment) {
        relay = sanitize(raw, signedPayment);
        // The relay answered: the first word on whether the game is connected (New World button).
        games.brennan.dungeontrain.client.menu.RelayReach.answered(true);
    }

    /** {@link #accept(Map, Map)} with no signed payment links (test seam). */
    static void accept(Map<String, String> raw) {
        accept(raw, Map.of());
    }

    /** Called by the fetcher when the request errored — the next ensureFetched() will retry. */
    static void markFailed() {
        failed = true;
        games.brennan.dungeontrain.client.menu.RelayReach.answered(false);
    }

    /** The relay's value for {@code key}, else {@code fallback} — which may be null for relay-only keys. */
    private static String resolve(String key, String fallback) {
        String v = relay.get(key);
        return v != null ? v : fallback;
    }

    /**
     * New map of the usable relay links, trimmed:
     * <ul>
     *   <li>a non-payment key, from {@code raw}, when it passes {@link LinkPolicy#allowed};</li>
     *   <li>a payment key, ONLY from {@code signedPayment} (already verified), never from {@code raw}
     *       — except a loopback link from a local test relay, which cannot sign with the real key.</li>
     * </ul>
     * A dropped value is logged by key and host only (never the query string, which can carry a
     * player name).
     */
    static Map<String, String> sanitize(Map<String, String> raw, Map<String, String> signedPayment) {
        Map<String, String> out = new HashMap<>();
        if (raw != null) {
            for (Map.Entry<String, String> e : raw.entrySet()) {
                String key = e.getKey();
                String v = e.getValue();
                boolean payment = LinkPolicy.isPaymentKey(key);
                if (LinkPolicy.allowed(key, v) && (!payment || LinkPolicy.isLocalRelayLoopback(v))) {
                    out.put(key, v.trim());
                } else if (v != null && !v.isBlank() && !(payment && signedPayment != null && signedPayment.containsKey(key))) {
                    LOGGER.warn("[DungeonTrain] relay link '{}' rejected (host {}{}); using the fallback",
                            key, LinkPolicy.hostOf(v), payment ? ", unsigned" : "");
                }
            }
        }
        if (signedPayment != null) {
            for (Map.Entry<String, String> e : signedPayment.entrySet()) {
                if (LinkPolicy.isPaymentKey(e.getKey()) && LinkPolicy.allowed(e.getKey(), e.getValue())) {
                    out.put(e.getKey(), e.getValue().trim());
                }
            }
        }
        return Map.copyOf(out);
    }

    /** {@link #sanitize(Map, Map)} with no signed payment links. */
    static Map<String, String> sanitize(Map<String, String> raw) {
        return sanitize(raw, Map.of());
    }

    /**
     * True when {@code v} is a plausible outbound link for a non-payment key: https, well-formed,
     * no user-info, sane length, no whitespace. (Payment keys additionally need a signature; see
     * {@link #sanitize}.)
     */
    static boolean isValidUrl(String v) {
        return LinkPolicy.allowed(null, v);
    }

    /** Test seam — reset to the pristine no-overlay state. */
    static void reset() {
        relay = Map.of();
        attempted = false;
        failed = false;
    }
}
