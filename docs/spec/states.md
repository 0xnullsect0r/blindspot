# States and offline behaviour

Every screen has a designed state (icon, copy, one action) for each case:

| State | Where | What the user sees |
|---|---|---|
| First run | Onboarding | 3 steps: what it does; location explained, skippable; download the suggested state (from the time zone, never GPS) |
| No pack here | Home sheet | "No map here yet" + Download <state> · size + Choose another region; region outline on the map |
| Downloading | Regions | progress bar, MB of MB, file name, Pause; resumes after kill (WorkManager + HTTP Range) |
| Download failed / tampered | Regions | the reason in danger colour, Retry |
| Offline | Home chip | "Offline: everything still works"; Regions banner says downloads wait |
| No GPS fix | Navigate | "Waiting for GPS · N satellites in use" |
| Location denied | Home banner | "Location is off. Plan by search or by tapping the map." + Settings |
| No route | Plan | the reason + Try again / No detour limit |
| Missing region on a route | Plan | "Download <state> to plan this route" |
| Unavoidable cameras | Plan list | each by street with why (at start, at destination, no way around) |
| Over budget | Plan banner | "Fewest cameras adds N min; showing Balanced" + Show it |
| Mixed builds | Home + Regions | banner + Update all |
| No TTS engine | Navigate | banner + link to RHVoice on F-Droid; guidance stays on screen |
| Crash | Launch after a crash | "Blindspot closed unexpectedly" + Continue; local log exportable from Settings |
| Empty lists | Recents, marks, trips, watch log | one sentence on how the list fills |

## Offline matrix

| Feature | Online | Offline | No pack |
|---|---|---|---|
| Map | yes | yes | ground + region outline |
| Search: places, addresses | yes | yes | no (coordinates and plus codes still work) |
| Search: ZIP | yes | yes | no |
| Plan, compare, custom route | yes | yes | "Download <state>" |
| Navigate, re-route, alerts | yes | yes | — |
| Free drive alerts | yes | yes | — |
| Trips & exposure | yes | yes | yes |
| Camera refresh (delta) | every 6 h + on open | waits | — |
| Region download | yes | waits (WorkManager) | yes |
| OSM edit | uploads | queued | queued |
| Update check (GitHub build) | yes | silent | yes |
