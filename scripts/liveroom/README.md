# Live rooms: testing the link to the relay

A live room is a dimensional carriage room shared with a real player in another world. The mod side
of the link is `src/main/java/games/brennan/dungeontrain/liveroom/`. It speaks the relay's protocol
version 1 (`PROTOCOL.md` in the private repo `bh679/dt-live-relay`). No relay is running in
production yet, so the link is off everywhere: a world only looks when a dev build is given both a
relay address and a room ticket.

## Two worlds, no game

```bash
scripts/liveroom/two-world-check.sh
```

Starts the real relay from your checkout (`~/Projects/dt-live-relay`, or `$DT_LIVE_RELAY`) on UDP
47311 with throwaway keys, signs two test tickets, and runs two Java processes on the mod's real
link code (`LiveRoomProbe`, in the test sources). Passes when one is matched as host, the other as
joiner, each is told the other's name, and each prints the other's line. About 6 seconds.

CI has no relay checkout, so there the same exchange runs against a small Java stand-in
(`StubRelay`, used by `LiveRoomConnectionTest`). `LiveRoomWireTest` pins the packets byte for byte
to hex printed by the relay's own `src/wire.js`.

## By hand, in a game

Start the relay and sign a ticket as the relay's README says ("Run it locally"), on a port of your
own, then:

```bash
./gradlew runClient -PliveRoomRelay=127.0.0.1:47311 -PliveRoomTicket=dtr1.… -Pbot=grant
```

In a singleplayer world: `/dungeontrain debug liveroom look <room>`, `say <text>`, `status`,
`cancel` (dev builds only). A second client with its own `--gameDir`, a ticket for a different
player, and the same relay is the other world. `look` answers `solo (…)` with the reason when a gate
says no or the relay refuses the ticket. A test ticket lasts 5 minutes (15 at most).

The gates (`LiveRoomGates`): a world never looks when it plays apart from live play (a dedicated
server is a Server Test world today, so `runServer` always answers solo), when no relay is set, when
a rider is in Kid mode or has not said their mode, or when a rider has not allowed internet access.
With no room ticket it does not look either. A ticket is a secret while it lasts: it is never logged.
