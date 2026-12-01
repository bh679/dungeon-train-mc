# Consignment trader market: backend

The market behind the consignment trader. Every consignment trader in every world is a counter onto
one market held by the relay ("postmen with the same inventory"). Backend only: the trader entity and
his screens call the service below.

## Rules (set by Brennan)

| Rule | Value |
|---|---|
| Market | Global, through the relay. Free Play worlds trade in their own separate market. |
| Accounts | Signed-in hosts are **proven** (Mojang check). Everyone else (dedicated servers, LAN guests, offline) is **unproven**. The two never share a Collect box. |
| Listing cut | 3% of the item's Trade Everything value, **doubled for each listing already open**, rounded up, at least 1 emerald, paid when listing, kept if it never sells. |
| Open listings | At most 10 per player. |
| Shulker boxes, bundles | List as one item; contents travel with them and count toward the value. |
| Terms | An exact ask (up to 8 stacks, instant trade), a note of what the seller will take, or both. A note alone means offers only. Offers are allowed on every listing. |
| End of a visit | A visit belongs to the trader it was opened with and ends only when that trader despawns. As a safety net the relay also ends a visit it hasn't heard from in 14 days (the mod keeps it alive every 30 s while the seller is online). Then every offer it showed that the seller didn't decide goes back to its buyer. Closing the screen, logging out, dying or stopping the server keep it open; opening any trader again continues it, and it follows the trader opened last. Offers that arrived after the seller last looked stay for next time. |
| Backup worlds | Markets don't work in an older copy of a world. |

Limits (confirmed by Brennan 2026-12-01; relay `market-validate.js` `LIMITS`): 10 open listings per seller, 10 open offers per buyer, 20 pending offers per listing, 8 stacks per ask/offer, 30-day listing expiry, 96 KB per item (98,304 base64 chars, `MarketWire.MAX_BLOB_CHARS`), and 3 reports from different players hide a listing.

Brokers (character session, Gate 1 approved): every broker is a different man on the same market;
each shows 8 listings picked from the open set with his own seed. A player's own listings, offers
and Collect box are the same at every broker, so any broker's screen is "the next visit".

## Service API (`market/MarketService`)

Server thread in, server thread out. Every call returns `CompletableFuture<MarketResult>`
(`ok`, `error` code, `data` JSON).

| Call | Use |
|---|---|
| `browse(player, page, query)` | Listings, newest first, 20 a page: `{listings:[{id, seller, item, ask, book, ts, expires}], more}` |
| `openListingIds(player)` | `{ids:[…]}`: every open listing, oldest first. Ids are stable; brokers shuffle this set (`BrokerBrowse.pick`) and show 10. |
| `listingsByIds(player, ids)` | `{listings:[…]}`: those still open, in that order (max 20) |
| `listing(player, id)` | One listing plus `state`, `offerCount`, the player's own `myOffers` and `blob` (the full stack, for the tooltip: `MarketWire.decode`) |
| `box(player)` | `{box:[{id, state, reason, item}], listings:[…with offers], offers, open, maxOpen}` |
| `quote(player, stack)` | `{open, max, percent, fee, value}`: show the cut before listing |
| `sell(player, stack, ask, book, openBefore)` | Pass the stack already taken from the player. `openBefore` = the quote's `open`. |
| `buy(player, listingId, payment)` | Payment stacks already taken (up to 8). Every asked stack must be matched by its own stack; extra stacks are an overpay and go to the seller with the rest, as `sold`. The item is collected on the spot. |
| `offer(player, listingId, items)` | Items already taken; held until the seller decides. |
| `withdrawOffer(player, offerId)` | Once the relay confirms the offer was still open, its items are collected straight into the inventory; what doesn't fit stays in the box. |
| `cancel(player, listingId)` | Takes back the player's own listing; its pending offers go back to their buyers. The item is collected straight into the inventory; if it doesn't fit it stays in the box. |
| `reject(player, offerId)` | No items in hand. |
| `accept(player, offerId)` | Needs an open visit (`no_visit` otherwise). The relay returns the payment's `lotIds`, and they are collected straight into the inventory; what doesn't fit stays in the box. |
| `openVisit(player, trader)` | Call when the seller opens a trader's screen: opens a visit, or continues the open one and moves it to this trader. Saved with the player, so it survives logout and restarts. `openVisit(player)` (no trader) is for the debug command and only ends by `closeVisit`. |
| `traderGone(server, trader)` | The trader despawned: ends every visit that belongs to it. A seller who was offline then has theirs ended when they log back in. |
| `closeVisit(player)` | Ends the visit now. Only `traderGone` and the debug command call it. |
| `collect(player, lotIds)` | Empty list = the whole box, as much as fits in empty slots. |
| `report(player, listingId, reason)` | `reason` from `trader/consign/ListingReportReason` (checked by the caller); the relay keeps one report per player per listing in `market_reports`, storing an unknown reason as `other`. Three reports hide a listing. |
| `hasNewsFor(uuid)` | Boolean, never blocks: something waits (items to collect, offers to decide). Cached, refreshed every 30 s and after each visit. |

Items handed to `sell`, `buy` or `offer` belong to the market from then on: refused requests hand
them back to the player, and an unreachable relay gives `pending` (kept safe and retried).

`item` / ask rows are display rows: `{id, count, hash, name, summary, value}`. `summary` is a machine
token, not player text: `inside:<n>` for a container, `enchanted`. `reason` on a box entry is one of
`sold`, `bought`, `cancelled`, `expired`, `not_accepted`, `rejected`, `withdrawn`, `listing_sold`,
`listing_cancelled`, `listing_expired`.

Error codes worth a screen message: `unavailable`, `no_visit`, `not_signed_in`, `need_emeralds`,
`too_many_listings`, `fee_changed` (re-quote), `listing_closed` (sold while you looked),
`wrong_payment`, `own_listing`, `too_many_offers`, `listing_full`, `inventory_full`, `world_closed`
(this world is a backup copy), `pending`, `unreachable`.

## How items stay safe

- **Escrow on the player.** Items handed in are recorded on the player (a data attachment) and the
  player is saved at once, `level.dat` too for a singleplayer host, so the inventory and the record
  always agree after a crash.
- **One move, one transaction.** On the relay each item is one row in one place; every move is one
  SQLite transaction with an idempotency key, so a retry is answered, never repeated.
- **Signed, two-phase delivery.** Claims are signed with the relay's restore key and addressed to
  this player, account and world. The item and its token are saved together, then acknowledged; a
  redelivery of a recorded token does nothing.
- **World ledger.** `<world>/data/dungeontrain_market_ledger.json` holds a world id and a counter
  that rises on every call, written immediately. The relay closes a world whose counter goes
  backwards.
- **Stable item hash.** Exact asks match on a SHA-256 of the item's saved NBT, the same in every JVM.

## Switches

- Mod: on in dev builds; release jars need `-Ddungeontrain.market=true`.
- Relay: `MARKET_CAPS` (default `dev`) lists the caps the routes answer on.
- Dev testing against a local relay: `-Ddungeontrain.market.testKey=<base64 X.509 Ed25519 public key>`
  (dev builds only). Drive every flow with `/dungeontrain debug market …` (see `command/MarketDebug`).

## Code

- Relay (`bh679/dp-relay`, branch `dev/consignment-market`): `market.js`, `market-schema.js`,
  `market-validate.js`, `market-routes.js`, tests `market.test.js`, `market.integration.test.js`.
- Mod: `src/main/java/games/brennan/dungeontrain/market/`.
