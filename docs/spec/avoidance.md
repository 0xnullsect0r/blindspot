# Camera avoidance (implemented: `core/avoid/AvoidancePlanner.kt`)

**Zones** (`core/geo/Zones.kt`). A camera with a known direction is a *keyhole*: a wedge of the
user's camera distance (30–500 ft, default 75 m) and the camera's field of view (default 70°),
plus a 15 m disc around the pole. One keyhole per direction. No direction, or directional zones
off, is a disc of the camera distance. A wedge applies to both travel directions.

**Lazy exclusion loop.** Valhalla only sees the zones of cameras a candidate route crosses:

1. Fastest with no exclusions (plus up to 2 alternates).
2. Cameras whose zone contains the start or the destination are *unavoidable* (AT_START / AT_DESTINATION).
3. Up to 8 rounds: find crossed zones (R-tree + segment/polygon test), add them to
   `exclude_polygons`, route again; stop when clean or the route stops changing.
   If no route exists, re-admit excluded cameras one at a time (nearest an end first) to find the
   blocker (a start, a destination, the only bridge); it becomes NO_WAY_AROUND.
4. Waypoint nudges (FlockHopper): for each camera still on the route, a `through` waypoint 300,
   500 and 800 m to either side, at most 15 tries; kept only if it removes that camera and lowers the count.
5. Anything left is NO_WAY_AROUND.
6. Detour budget (default ≤ +30 % and ≤ +20 min; "No limit" allowed). Over budget: re-admit
   cameras by the road class they sit on (`trace_attributes` → `edge.road_class`): motorway and
   trunk first, then primary, secondary, tertiary, local, service, until a route fits.
7. Options: **Fastest**, **Fewest cameras** (if different), **Balanced** = min(time + 120 s × cameras)
   among everything seen that fits the budget (if different from both). Default: Fewest if within
   budget, else Balanced, else Fastest; the UI then says "Fewest cameras adds N min; showing …".

**Costing.** `auto` with `service_penalty 30`, `service_factor 1.5`, `use_tracks 0` when "Avoid
service roads and tracks" is on. On the phone `max_exclude_polygons_length` is raised to 50 000 km.

**Multi-stop.** Each leg is planned separately; legs join per option. The OSRM responses join into one
multi-leg route for navigation. Optimise order: exact (≤ 8 intermediate stops) or nearest-neighbour + 2-opt,
on Valhalla's `sources_to_targets` times.

**Scoring.** Cameras crossed, exposure band (0 Low, 1–2 Medium, 3–5 High, 6+ Extreme) and
FlockHopper's proximity penalty Σ 800 × (1 − d / 150 m).

**Tests.** `AvoidancePlannerTest` (synthetic road graph: zero avoidable crossings, budget relaxation
order, unavoidable destination, only bridge, nudge fallback and its 15-try cap, directional wedges,
multi-stop, order optimisation) and `ValhallaIntegrationTest` (real Valhalla on the McMinnville
fixture: Fewest crosses no avoidable zone; a simulated drive that misses a turn is caught within
150 m and the re-plan still avoids the cameras). Run the integration tests with
`./gradlew :core:test -Dvalhalla.url=http://localhost:8792 -Dfixtures.dir=…`.
