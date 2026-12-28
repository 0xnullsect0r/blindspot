# F-Droid

Blindspot qualifies for F-Droid's main repository as it stands: AGPL-3.0, no Google or other proprietary
libraries (`scripts/check-no-gms.sh`), no analytics, no ads. Submission waits until the Google Play closed
test is through (the site's platforms table says "after the closed test").

## What is ready

- **Flavour `fdroid`** (`app/src/fdroid/`): no self-updater and no `REQUEST_INSTALL_PACKAGES`; "Check for
  updates" opens the app in the F-Droid client (`market://`), or its f-droid.org page. Settings shows "F-Droid".
  `./gradlew :app:assembleFdroidRelease` gives one universal APK (ABI splits apply to the GitHub build only).
- **Listing** in the fastlane layout F-Droid reads from the repository: `fastlane/metadata/android/en-US/`
  (title, short and full description, icon, feature graphic, eight phone screenshots from 0.1.2 on the real
  Oregon pack, changelogs by versionCode). `store/listing/` stays the source for Play; copy across when it
  changes.

## Submission (a merge request to fdroiddata)

`metadata/dev.nullsect0r.blindspot.yml`:

```yaml
Categories:
  - Navigation
License: AGPL-3.0-only
AuthorName: nullsector
WebSite: https://blindspot.aricummings.com
SourceCode: https://github.com/0xnullsect0r/blindspot
IssueTracker: https://github.com/0xnullsect0r/blindspot/issues
Changelog: https://github.com/0xnullsect0r/blindspot/releases

AutoName: Blindspot

RepoType: git
Repo: https://github.com/0xnullsect0r/blindspot.git

Builds:
  - versionName: 0.1.23
    versionCode: 123
    commit: v0.1.23
    subdir: apps/android/app
    sudo:
      - apt-get update
      - apt-get install -y openjdk-17-jdk-headless
      - update-alternatives --auto java
    gradle:
      - fdroid
    ndk: 28.2.13676358
    prebuild: sed -i -e 's/"0.1.0"/"$$VERSION$$"/' -e 's/?: "1"/?: "$$VERCODE$$"/' build.gradle.kts

AutoUpdateMode: Version
UpdateCheckMode: Tags ^v[0-9.]+$
CurrentVersion: 0.1.23
CurrentVersionCode: 123
```

Notes for the reviewer:

- The version comes from `BLINDSPOT_VERSION` / `BLINDSPOT_VERSION_CODE` in CI (versionCode = X·10000 + Y·100 + Z);
  the `prebuild` line pins them for F-Droid's build.
- Native code: valhalla-mobile (Rallista, MIT) ships prebuilt Valhalla `.so` files from Maven Central. F-Droid may
  ask for them to be built from source (`valhalla/valhalla` 3.9.2 via the Rallista build); that is the one
  likely review point.
- Network: region packs and hourly camera deltas from `blindspot.aricummings.com` (no location sent), optional
  OpenStreetMap editing. No anti-features expected; `NonFreeNet` does not apply (the server and pipeline are in
  this repository under the AGPL).
