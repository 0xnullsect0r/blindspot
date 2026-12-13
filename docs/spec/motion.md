# Motion

Durations from `ui/theme/Theme.kt` `Motion`: 120 ms small, 200 ms sheets and banners, 300 ms map and
route transitions; all 0 when the system "Remove animations" setting is on (animator scale 0).

- Sheet: spring (damping 0.9, medium-low stiffness) between minimised / peek / full.
- The chosen route draws along its path over 300 ms; route numbers roll digit by digit (`RollingText`).
- Camera alerts slide down from the top; maneuver changes slide sideways and fade (never jump).
- Haptics: route chosen, stop dropped or removed, camera alerts (stronger for the near alert).
- No animation lives in a ViewModel; one-shot effects arrive through a Channel (`HomeEvent`).
