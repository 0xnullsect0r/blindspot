# Car display, contract 1

Android Auto and CarPlay are out (they need Google/Apple). A separate car-display component owns
the car side; Blindspot publishes navigation state and accepts commands. Module: `apps/android/car-contract`
(`CarContract.kt`, JSON with kotlinx.serialization; unknown fields are ignored both ways).

## Messages

Every message is a JSON object with `type` and `contract` (1).

| type | direction | body |
|---|---|---|
| `hello` | Blindspot → display, on connect | `app`, `version` |
| `route` | Blindspot → display, once per route and on connect | `route`: `routeId`, `polyline6`, `option` (`fastest`/`fewest`/`balanced`), `cameras` |
| `state` | Blindspot → display, every 500 ms | `state`: see below |
| `command` | display → Blindspot | `command`: `mute`, `unmute`, `recenter`, `cancelRoute`, `nextOption`, `startNavigation`, `startFreeDrive` |

`state`: `mode` (`idle|preview|navigating|freedrive|arrived`), `next` and `then` maneuvers (`type`,
`modifier`, `distanceM`, `street`, `exit`, `instruction`), `lanes` (`indications`, `valid`),
`remainingM`, `remainingS`, `eta` (epoch ms), `speedMps`, `speedLimitKmh`, `lat`, `lon`, `bearing`,
`cameras` (up to 3 ahead: `distanceM`, `brand`, `unavoidable`, `lat`, `lon`), `muted`, `routeId`, `units`.

## Transports (same JSON on all)

1. **Local WebSocket** (primary): Settings → Car display → on. Blindspot listens on port **8724** on
   the Wi-Fi/hotspot IPv4 address only (never mobile data; debug builds also on loopback for tests).
   `GET /` serves the debug viewer; `ws://<addr>:8724/ws?code=<6 digits>` upgrades. A wrong code is
   refused with 403. The code is shown in Settings and can be regenerated.
2. **In-process** `CarDisplaySink` (`CarDisplay.addSink`), e.g. a `Presentation` on a USB-C/HDMI screen.
3. **Bound service** `dev.nullsect0r.blindspot.CAR_DISPLAY` (`BoundCarService`), Messenger-based, guarded by
   `dev.nullsect0r.blindspot.permission.CAR_DISPLAY` (protectionLevel signature: only apps signed with
   Blindspot's key bind). `what=1` registers `replyTo` (receives `what=3` with Bundle `json`);
   `what=2` sends a command (Bundle `json`).

## Verified

Emulator, 2026-12-13: the viewer loads, a wrong code is rejected, the right code receives `hello` and
`state` at 2 Hz, and a `mute` command from the display changes `state.muted`.
