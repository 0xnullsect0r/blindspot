# Google Play: listing and declarations

Package `dev.nullsect0r.blindspot`, free, no ads, no in-app purchases. Closed test (alpha) with the
Google Group `blindspot-testers`. Listing text: `store/listing/en-US/`. Graphics: `store/brand/`
(icon 512, feature graphic), `store/screenshots/phone/` (1080 × 2160).

## Data safety

- **Data collected: none.** Data shared: none.
- Location is used on the device only (map, routing, navigation, trip log) and never transmitted.
- The trip log, saved places and marks are stored encrypted on the device and can be deleted in the app.
- Network use: downloading region packs and camera updates from blindspot.aricummings.com (no
  identifiers, no location; requests are by region), update checks (GitHub build only), and
  OpenStreetMap only when the user submits a camera edit with their own OSM account.
- Data is encrypted in transit (HTTPS only). Users can delete all data (Trips → Delete everything; uninstall).
- No account: the "delete account" URL is https://blindspot.aricummings.com/delete-account (explains there are no accounts).

## Content rating (IARC)

Utility / navigation. No violence, sexuality, language, controlled substances, gambling, user
interaction or sharing of user location with other users, no personal-data sharing. Expected: Everyone / PEGI 3.

## Other declarations

- Target audience: 18+ (drivers). Not designed for children.
- Ads: no. News app: no. COVID: no. Government app: no. Financial features: none. Health: none.
- Permissions: location (foreground, during navigation; a location-type foreground service while
  navigating or in free drive, started by the user), notifications, Bluetooth connect (only to
  recognise the user's chosen car), boot completed (re-arm the camera refresh).
- Foreground service type `location`: turn-by-turn navigation and camera alerts while the screen is off.
- Privacy policy: https://blindspot.aricummings.com/privacy
