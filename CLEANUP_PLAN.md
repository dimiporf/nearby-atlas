# ATLAS codebase cleanup plan

## Objective

Improve readability, maintainability, and useful inline documentation while preserving current app behavior.

## Stages and progress

### 1. Inventory and baseline review — complete

- Inventoried all Java source files, Android resources, manifest, Gradle files, README, repository state, and connected devices.
- Recorded the existing user-owned `docs/linkedin/` files and kept them untouched.
- Confirmed the repository builds offline before beginning the cleanup pass.

### 2. Focused source reviews — complete

- Maps: `AtlasActivity`, `MapPanel`, `MapDownloads`, `MapFilters`, `MapAreaPicker`, `MapHeading`, and `LivePosition`.
- Intercom: Nearby lifecycle and callbacks, permissions, PTT, audio streams, Morse relay, and `VolumeLever`.
- Morse: encoding, decoding, playback/capture, and screen state.
- Shared UI: home navigation, compass, reusable panels, themes/resources, manifest, and build configuration.
- Three independent reviewers handled Maps, Intercom, and Morse/shared UI in parallel.

### 3. Small cleanup batches — complete for this pass

- Clarified names and expanded compressed helpers/callbacks in compass, Intercom, Morse, map download/filter, and shared UI code.
- Added short comments for sensor timing, compass orientation, location freshness/accuracy geometry, Morse timing, map-download limits, home-card touch behavior, and audio resource lifecycle.
- Fixed a PTT error path that could leave the talking state set after microphone stream construction failed.
- Avoided broad rewrites and dependency changes.
- Added class-level documentation across the activities and specialized helpers so each source file states its role.
- Added flow comments for map and GPS lifecycle, async geocoder results, Morse timing/audio ownership, Nearby callback generations and PTT teardown.
- Documented manifest permission groups, day/night theme pairing, disabled key colors, and Gradle SDK/dependency choices.
- Reformatted `settings.gradle` and `app/build.gradle` into readable blocks without changing configuration values.
- Existing dense sections in the large Activities remain candidates for future, narrowly scoped refactors; they were not reformatted wholesale.

### 4. Verification — complete

- Clean offline debug build succeeded after the final integrated source, resource, and Gradle changes.
- `git diff --check` passed; Git reported only LF-to-CRLF conversion notices for touched files.
- Installed the debug APK on both connected phones and opened each of Maps, Intercom, Morse, and Compass through the actual home menu.
- Completed a second set of 16 screen launches across both phones, portrait and landscape, and light and dark themes. All expected activities reached foreground; the clickable accessibility nodes reported by Android were within screen bounds.
- No fatal app exceptions were recorded in device logs during the smoke checks.
- Manual audio transmission, live peer discovery, and map downloads were not exercised in this pass.

### 5. Final review — complete

- Inspected the integrated diff and confirmed the existing `docs/linkedin/` files remain untouched.
- Remaining risk: the PTT failure cleanup is a small behavior fix and was compile/smoke checked, but microphone stream failure was not induced on hardware.
- Report checks run, device coverage, remaining cleanup opportunities, and repository state.
