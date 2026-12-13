# UI decisions

House style from aricummings.com `design-system/shared/MASTER.md`, colours generated from the
vendored `apps/android/brand/tokens.json` (`scripts/gen-tokens.py`); `scripts/check-style.sh` fails CI
on any colour, font family or radius outside `ui/theme`.

- Dark only; IBM Plex Mono (headings, labels, numbers, buttons) and Plex Sans (body); 0 radius; 1 dp borders; no shadows or glow.
- Accent `#2FB36A` fills primary actions and the chosen route; `#6BD69A` for focus, links and selected labels.
- Cameras use `--danger` with an icon and a ring; unchosen routes are a dashed paper line.
- Map styles Dark / Night / Sunlight are generated in code (`ui/map/MapStyles.kt`, palette in `ui/theme/MapPalette.kt`);
  glyphs are bundled Noto Sans PBFs, so labels work offline.
- Layout: bottom sheet with three detents on phones; a side panel at ≥ 600 dp width.
- App icon: Settings → Appearance → App icon switches between the Blindspot mark and an Arcticons-style line icon
  (activity aliases; both have monochrome themed layers).

UI/UX Pro Max (run 2026-12-12) direction kept: minimal Swiss structure, low variance and motion, its accessibility
rules and Compose rules; its palette and fonts rejected for the house style.
