# Live rooms: testing the link to the relay

A live room is a dimensional carriage room shared with a real player in another world. The mod side
of the link is `src/main/java/games/brennan/dungeontrain/liveroom/`. It speaks the relay's protocol
version 2 (`PROTOCOL.md` in the private repo `bh679/dt-live-relay`, v0.05.0000 or later). No relay is running in
production yet, so the link is off everywhere: a world only looks when a dev build is given a relay
address.

The relay asks every world for a room ticket: a short signed pass for one player, good for 5
minutes. The world fetches its host's ticket from the website relay when a lookup starts
(`POST <relay base>/live-room/ticket`, `LiveRoomTicketFetcher`), off the server thread, and renews it
a minute before it runs out while the lookup is still open (`LiveRoomTicketedLookup`). No ticket, for
any reason, means a normal room and one log line saying why.

## Two worlds, no game

```bash
scripts/liveroom/two-world-check.sh
```

Starts the real relay from your checkout (`~/Projects/dt-live-relay`, or `$DT_LIVE_RELAY`) on UDP
47311 with throwaway keys, a ticket stub on TCP 47312 (`ticket-stub.js`: the website relay's ticket
route in shape, signing with the relay's own ticket code), and two Java processes on the mod's real
link code (`LiveRoomProbe`, in the test sources). Each world fetches its own ticket; the stub answers
every player's first ask with a 503, so the retry is used. The two worlds stamp different rooms.
Passes when each world got a ticket on its second ask, the one inside its room is matched as host,
the other as joiner, each is told the other's name, and each prints the other's line; then world B
leaves and world A is told "the other side left" (the relay took B's LEAVE), the relay acks each
world's result, and world A, still inside, looks again and is told nobody yet. Then a second pair:
world C looks, turns Free Play 3 seconds in, and world D arrives after; passes when C drops its look
and D is matched with nobody. About 30 seconds. Pass two port numbers to use others.

The relay checkout must be at protocol version 2. The script starts it with `ALLOW_REPEAT_PAIRS=1`
(without it the same two players are not matched twice in a row) and with the `SCORE_KEY` the ticket
stub seals scores with (the relay refuses a ticket whose score it cannot open).

CI has no relay checkout, so there the same exchange runs against a small Java stand-in
(`StubRelay`, used by `LiveRoomConnectionTest`). `LiveRoomWireTest` pins the packets byte for byte
to hex printed by the relay's own `src/wire.js`. The ticket call is covered by
`LiveRoomTicketRouteTest` (every answer), `LiveRoomTicketFetcherTest` (retries, waits, giving up) and
`LiveRoomTicketedLookupTest` (renewal, a ticket that runs out, cancel). The gate over a whole lookup
and match is covered by `LiveRoomGatedLookupTest` and the gated cases at the end of `LiveRoomLinkTest`.

## What two worlds are paired on

Any room can be joined, so the room's name is not part of it. A look carries:

- the build (`PROTOCOL_VERSION`, low 32 bits);
- the size key (`LiveRoomFit.key()`): the world's carriage length, width and height, and one number
  for every block the game knows with its properties and values (`LiveRoomBlockList`, read once from
  the block registry in `LiveRooms`). Equal in two worlds when a room copy from one fits the other;
- whether a player is inside the room. A match is always one world inside (the host) and one outside.

A LEAVE and a RESULT end with the side key: the last 16 bytes of the grant the match gave this world.
The relay drops one without it, with no reply. A RESULT also says, for each player, whether their
first gift came before their first hit. The room code will count through `LiveRoomTally`
(`LiveRoomCounts`): a hit or a gift is counted when its event is applied, never when it starts, so
both worlds count from the same events.

After a match ends with a player still inside, `LiveRoomLookup.again()` opens a fresh lookup, already
inside, so the room can be joined again. It does nothing while a lookup or a match is still open: a
new look would make the relay end the room.

## By hand, in a game

Start the relay and sign a ticket as the relay's README says ("Run it locally"), on a port of your
own, then:

```bash
./gradlew runClient -PliveRoomRelay=127.0.0.1:47311 -PliveRoomTicket=dtr1.… -Pbot=grant
```

In a singleplayer world: `/dungeontrain debug liveroom look <room>`, `say <text>`, `status`,
`cancel` (dev builds only). A second client with its own `--gameDir`, a ticket for a different
player, and the same relay is the other world. `look` answers `solo (…)` with the reason when a gate
says no or the relay refuses the ticket. A test ticket lasts 5 minutes (15 at most). A handed ticket
is used as it is and never renewed.

Leave `-PliveRoomTicket` out and the world fetches its own from the website relay this build talks
to (`-PrelayBaseUrl=http://127.0.0.1:<port>/dev` for a local one). That needs a real signed-in
account: the relay only gives a ticket to a player it can prove, and only the world's host can be
proven, so the host must be with the train. A dev account gets `solo (this player could not be
proven to the relay)`.

What the ticket call can answer, and what the world does:

| Answer | The world |
|---|---|
| 200 with a ticket | looks with it |
| 403 (proof not taken) | proves again, asks once more, then solo |
| 404 (live rooms closed on that pool) | solo; does not ask again for 5 minutes |
| 429 (asked too soon) | waits what the relay says (30 s at most), twice at most, then solo |
| 5xx, timeout, no answer | asks again after 1, 2 and 4 s, then solo |
| anything else | solo |

The gate (`LiveRoomGates`, asked through `LiveRooms.gate`): shared rooms are for Ranked worlds only. A
world never looks when it plays apart from live play (a dedicated server is a Server Test world
today, so `runServer` always answers solo), when no relay is set, when a rider is in Free Play, when
a rider is in Kid mode or has not said their mode, or when a rider has not allowed internet access.
It is asked when a lookup opens, on every server tick while a lookup or a match is open (the riders
are read afresh, so one who joins or leaves the train is seen), before a ticket is renewed, whenever
a ticket lands, and when a match arrives (`LiveRoomGatedLookup`). When it turns false a look is
cancelled and no further call is made; a match is ended at once (`LiveRoomListener.onGateClosed`,
then state `GATE_CLOSED`). A look carries no mode of its own: the mode byte is always 0.
A ticket is a secret while it lasts: it is never logged.

What a look sends as `carriage` comes from one place, `LiveRoomStrength` (today the train's depth at
the room's door). The build two worlds must share is `PROTOCOL_VERSION`, which also covers every file
in `liveroom/wire/` (`scripts/net/protocol-version.py`, `WIRE_DIRS`).
