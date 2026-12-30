# Live rooms: testing the link to the relay

A live room is a dimensional carriage room shared with a real player in another world. The mod side
of the link is `src/main/java/games/brennan/dungeontrain/liveroom/`. There is no relay in production
yet, so the link is off everywhere: a world only looks when a dev build is given a relay address.

## The relay here is the prototype

`stub-relay/relay.js` and `proto.js` are the backend prototype, copied as it was (first two JOINs
with the same build and room set are paired; everything with a session is forwarded blind). It is
a test stand-in, not the relay that will ship. Run it by hand on ports nobody else uses:

```bash
node scripts/liveroom/stub-relay/relay.js 47311 47312
```

## Two worlds, no game

```bash
scripts/liveroom/two-world-check.sh
```

Starts the prototype relay and two Java processes running the mod's real link code
(`LiveRoomProbe`, in the test sources). Passes when one is matched as host, the other as joiner,
and each prints the other's line. About 5 seconds. The same exchange runs in CI against a Java
stand-in for the relay (`LiveRoomConnectionTest`).

## By hand, in a game

```bash
./gradlew runClient -PliveRoomRelay=127.0.0.1:47311
```

Then, in a singleplayer world: `/dungeontrain debug liveroom look <room>`, `say <text>`, `status`,
`cancel` (dev builds only). A second client with its own `--gameDir` pointed at the same relay is
the other world. `look` answers `solo (…)` with the reason when a gate says no.

The gates (`LiveRoomGates`): a world never looks when it plays apart from live play (a dedicated
server is a Server Test world today, so `runServer` always answers solo), when no relay is set, when
a rider is in Kid mode or has not said their mode, or when a rider has not allowed internet access.
