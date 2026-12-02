# ATLAS Developer Documentation

## Architecture and build

ATLAS is a single Android application module. Java classes live in `app/src/main/java/org/nearbyatlas/`. Activities build their views in Java, and Android resources provide themes, backgrounds, colors, and icons. `HomeActivity` is the exported launcher. It opens Maps, Intercom, Morse, and Compass through explicit intents.

| File | Responsibility |
| --- | --- |
| `settings.gradle` | Declares build repositories and includes `:app`. |
| `app/build.gradle` | Defines the application ID, SDK levels, Java version, and dependencies. |
| `gradle/wrapper/gradle-wrapper.properties` | Pins Gradle 8.13. |
| `gradle.properties` | Enables AndroidX. |
| `app/src/main/AndroidManifest.xml` | Registers activities, declares permissions, and sets the application theme. |

The project uses Java 17, Android Gradle Plugin 8.9.2, compile and target SDK 35, and minimum SDK 29. MapLibre renders maps and manages offline regions. Google Play services Nearby Connections handles peer discovery and transport. OkHttp supplies the HTTP client used by MapLibre.

Build on Windows with `gradlew.bat assembleDebug`. With cached dependencies, use `gradlew.bat clean assembleDebug --offline`. The output is `app/build/outputs/apk/debug/app-debug.apk`. See [README.md](README.md) for installation and lint commands.

## Maps

### AtlasActivity

[AtlasActivity.java](app/src/main/java/org/nearbyatlas/AtlasActivity.java) owns the MapLibre view and coordinates map controls, filters, saved areas, and personal pins. It initializes the map asynchronously. The map tools become available when the map is ready, and pin creation and filters become available when the style has loaded.

`showMap()` selects the OpenFreeMap Liberty style and sets MapLibre's connectivity override. Offline mode forces disconnected operation. Online mode clears that override. A style change invalidates the old sources, so the load callback reinstalls POIs, the pin source and its dot, center, and label layers, and the live position source. It then applies the saved filters. The bundled `assets/demo-style.json` is a sample style and is not referenced by this flow.

The camera saves latitude, longitude, zoom, tilt, and bearing. The compass button switches between heading follow and north up. Heading updates defer automatic camera rotation during a map gesture. Recenter uses a fresh GPS fix or prompts for precise location when needed.

On first setup, the activity tries a fresh fix, then a last known GPS fix no older than 120 seconds and no worse than 500 meters in reported accuracy. On API 30 and later it can request a current fix and offer manual selection after eight seconds. The selected center is recorded as pending before attempting the initial 3 km download. A successful download opens the offline region and marks setup complete. Skipping the first picker also marks setup complete. Manual downloads can use the current location, map center, city, or coordinates.

A long press or a tap in Add pin mode opens a naming dialog. The activity rejects blank names and saves each pin as a GeoJSON Point feature with coordinates in longitude, latitude order and a `properties.name` field. It wraps the stored array into a FeatureCollection for rendering. Tapping a rendered POI or pin can show a temporary caption.

The activity forwards Android lifecycle callbacks to MapView. On pause it saves the camera and stops recurring GPS and sensor work. On destruction it cancels location work, stops downloads, and dismisses tracked panels. Saved instance state can reopen a pin draft, area picker, or saved-region detail after recreation.

### Map helpers

| Class | Responsibilities and contracts |
| --- | --- |
| [MapDownloads](app/src/main/java/org/nearbyatlas/MapDownloads.java) | Converts a 1–3 km selection into bounding coordinates using 110.5 km per latitude degree and a cosine adjustment for longitude. The full bounds must stay inside ±85° latitude and ±180° longitude. Creates a MapLibre offline region for zooms 10–16. |
| [MapAreaPicker](app/src/main/java/org/nearbyatlas/MapAreaPicker.java) | Runs Android Geocoder on a worker thread for up to five city results. A generation counter and a visibility check reject results from old searches or closed dialogs. Coordinate entry accepts decimal commas and periods and rejects nonfinite or out-of-range values. A snapshot holds the active tab and input text. |
| [MapFilters](app/src/main/java/org/nearbyatlas/MapFilters.java) | Maps 16 checkbox positions to persisted bits. Installs POI dots from zoom 13 and labels from zoom 16 if the style has the expected `openmaptiles` source. Matches POIs by class or subclass and toggles base layers, position overlays, and the pin dot layer. It reads legacy `poiFilters` as a fallback. |
| [MapPanel](app/src/main/java/org/nearbyatlas/MapPanel.java) | Supplies scrollable, width-constrained dialogs with individual actions, paired actions, and a footer outside the scroll area. Registers with Maps for lifecycle tracking. The Compass destination picker also uses it. |

`MapDownloads` installs a shared OkHttp client with up to four concurrent requests. While a download is active, the interceptor counts requests and response-body bytes against ceilings of 3,000 requests and 50 million bytes. This budget is shared across MapLibre requests through that client. The progress dialog displays downloaded resources and size. Completion makes the region inactive and invokes the caller's success callback. Cancellation or an observer failure stops and deletes the in-progress region. On resize, the replacement must download successfully before the previous region is deleted. Saved-area restoration matches the stored radius metadata and center with a small coordinate tolerance.

## Position, heading, and Compass

[LivePosition.java](app/src/main/java/org/nearbyatlas/LivePosition.java) requests GPS updates at a one-second interval on the main looper when precise location is granted. `current()` returns a copy of the fix only while it is under 15 seconds old. With a fresh fix, `trueBearing()` adds magnetic declination computed from location, altitude, and time. The Maps integration publishes a point, a rotated arrow when a heading exists, and a 48-segment accuracy polygon when the fix reports accuracy. `detach()` releases the reference to the current style's source before style replacement.

[MapHeading.java](app/src/main/java/org/nearbyatlas/MapHeading.java) converts rotation-vector events to azimuth. It remaps sensor axes for the display rotation and emits the first heading and subsequent changes of at least two degrees. It uses the shortest angular difference to handle the transition across north. The owners start and stop the sensor with their lifecycle.

[CompassActivity.java](app/src/main/java/org/nearbyatlas/CompassActivity.java) reloads valid pins from the Maps preferences on resume. It offers magnetic north and guidance to a selected pin. Guide mode uses GPS for straight-line distance and true bearing. It treats the pin as within GPS accuracy when the distance is at most the greater of one meter and the reported accuracy. A one-second refresh updates the readout, and pause stops the timer and both sensor and location work. The currently selected destination is a position in the parsed pin list.

[CompassDial.java](app/src/main/java/org/nearbyatlas/CompassDial.java) draws a scaled compass rose with 72 ticks, cardinal labels, a fixed indicator, and a needle. The rose rotates opposite the heading, while the needle rotates by destination bearing minus heading. The activity supplies a text readout for accessibility.

## Intercom

[RadioActivity.java](app/src/main/java/org/nearbyatlas/RadioActivity.java) owns the Nearby session and the UI for host and discovery, peer roster, text messages, push-to-talk (PTT), and Morse audio. `render()` derives the screen from session state. The activity handles declared orientation, screen size, and keyboard configuration changes to rearrange controls. `onStop()` calls `endSession()`, which stops local audio, clears peers and session data, and stops advertising, discovery, and all endpoints.

### Connections and messages

`begin()` requests missing permissions and starts advertising or discovery with `P2P_CLUSTER`. Each session gets an `ATLAS-XXXX` alias. Discovery callbacks and startup failure listeners check the active session generation before changing the UI. Separate collections track discovered peers, pending requests, and connected endpoints. The host checks a combined capacity of four pending or connected peers. It can accept an open connection or prompt for an optional guest PIN. The guest links to one host.

The payload callback accepts data from connected peers. Ordinary text uses UTF-8 byte payloads, with an incoming limit of 8,000 bytes. Internal roster updates use a NUL-prefixed marker followed by JSON and are handled separately from chat. Text history and roster are session data. A successful outgoing transfer adds the local message to the display. Disconnecting cancels streams belonging to that endpoint, and loss of the last link stops transmission.

### Voice and Morse streams

PTT creates a pipe and sends its input as a Nearby stream. A worker records 16 kHz mono PCM16 through `AudioRecord` using the voice communication source and writes chunks of up to 640 bytes into the pipe. Touch release stops momentary transmission. A downward drag beyond 64 dp latches the channel open, and another press releases it. The selected volume key can also start and stop PTT. `stopTransmit()` clears state and closes the output pipe. The worker releases the recorder and only updates controls for the stream it owns.

Each incoming stream is tracked by payload ID and played through an `AudioTrack` worker. The host can forward incoming audio through a separate pipe to peers other than the sender. Cancellation removes the stream from tracking before closing it. Playback releases the track, relay, and payload when the worker exits.

Intercom Morse encodes a draft of up to 140 characters and sends generated PCM through the same stream path, with optional repeat. With decoding enabled, a detector processes frames from each incoming stream. A decode generation prevents old results from resurfacing after a speed change, toggle, or clear. Active decoded text is bounded to 140 characters per stream. `MorseHistory` retains up to four completed station entries in memory.

[VolumeLever.java](app/src/main/java/org/nearbyatlas/VolumeLever.java) draws the three-position volume PTT selector on a face scaled from 96 drawing units. The activity handles touches and maps the chosen third to Volume Up, Off, or Volume Down.

## Standalone Morse

[MorseActivity.java](app/src/main/java/org/nearbyatlas/MorseActivity.java) owns the Send and Receive tabs. Available speeds are 10, 12, 15, 20, and 25 WPM. The activity migrates older speed indexes to the corresponding WPM value. The volatile `worker` field identifies the current audio operation. Switching tabs or leaving the screen clears that token. Worker loops check their identity, and capture results check the token again before updating the UI.

Receive requests microphone permission and retries on grant. Capture prefers the unprocessed source when supported, otherwise voice recognition, and retries with the microphone source if initialization fails. It assembles complete 10 ms frames of 16 kHz mono PCM16 before calling the detector. The recorder is released in a cleanup block. The decoded readout drops old text as it grows.

Send encodes up to 240 characters and streams a 700 Hz sine tone with short edges through `AudioTrack`. A dot lasts 1.2 seconds divided by WPM, a dash lasts three dots, and gaps within a character, between characters, and between words last one, three, and seven dots respectively. Small blocking writes let the worker check for cancellation regularly. Repeat runs while the toggle and active worker token remain valid.

[MorseCode.java](app/src/main/java/org/nearbyatlas/MorseCode.java) maps Latin letters, digits, and selected punctuation to an ordered array of dot and dash sequences. Encoding uppercases with `Locale.ROOT`, collapses whitespace between words into a slash token, and rejects unsupported characters. Decoding returns a question mark for an unknown pattern.

[MorseDetector.java](app/src/main/java/org/nearbyatlas/MorseDetector.java) examines 160 samples per frame. It measures normalized Goertzel power from 250 to 1,800 Hz in 50 Hz increments. The acoustic mode uses a tracked noise floor and separate start and hold thresholds. A state change needs two consistent frames. Tone length determines dot or dash relative to the selected WPM. Two dot units of silence finish a character and six mark a word boundary. The detector accumulates at most 12 marks per symbol. Intercom explicitly flushes the last letter at the end of playback. Standalone capture relies on the silence thresholds.

## Shared UI and resources

| Component | Purpose |
| --- | --- |
| [HomeActivity](app/src/main/java/org/nearbyatlas/HomeActivity.java) | Builds the logo and four navigation cards. Uses two columns in wide, short windows. Each card delegates touches to its button and exposes a combined accessibility label. |
| [AtlasLayout](app/src/main/java/org/nearbyatlas/AtlasLayout.java) | Converts dp to pixels, tints icons, marks titles as accessibility headings, and applies padding for system bars, cutouts, and the keyboard on API 30 and later. Its inset helper also keeps the screen awake. |
| [GlassPanel](app/src/main/java/org/nearbyatlas/GlassPanel.java) | Detects night mode and builds rounded surfaces, themed panels, and scrollable selection dialogs. |
| [FieldCamo](app/src/main/java/org/nearbyatlas/FieldCamo.java) | Builds a repeating bitmap texture using a fixed seed, separate panel and page palettes, and scaling that adapts to drawable bounds. |
| [AtlasBackdrop](app/src/main/java/org/nearbyatlas/AtlasBackdrop.java) | Provides a gradient, grid, and contour drawable. Current screens use FieldCamo and do not instantiate this class. |

`res/values/themes.xml` and `res/values-night/themes.xml` select the Material themes. `AtlasFieldKey` sets the shared button style. `field_key` defines disabled, pressed, and default surfaces. `field_key_text` defines enabled and disabled foreground colors, and `field_lcd` draws a recessed readout. The vector drawables supply the app emblem, navigation symbols, filter and recenter controls, and Morse repeat icon.

## Storage, permissions, and maintenance

| Owner | Persistent data | Temporary state |
| --- | --- | --- |
| Maps | Camera keys `mapLat`, `mapLon`, `mapZoom`, `mapTilt`, and `mapBearing`, plus `followHeading`, `openOffline`, `mapLayerFilters`, and setup keys `pendingAreaLat`, `pendingAreaLon`, and `defaultAreaSet`. The `AtlasActivity` preference store also contains the JSON array under `pins`. | MapView and supported panel snapshots in the instance bundle. |
| Compass | `guideMode` and `destination`. Reads the Maps pin store directly. | Live heading and GPS fix. |
| Standalone Morse | `speedWpm` in the `morse` preference file, with fallback from `speedIndex`. | Draft, decoded text, spinner position, tab, and repeat flag in the instance bundle. |
| Intercom | `pttVolumeKey` in activity preferences. | Peer links, PIN, messages, audio streams, and decode history in memory. |
| MapLibre | Offline resources and metadata such as `3 km` in library-managed local storage. | Download progress and active callbacks. |

Coordinate and camera doubles in preferences are encoded as long bits. Keep pin coordinates in GeoJSON order and preserve existing preference keys or provide a migration when changing their formats. Filter bits and checkbox positions form a persisted contract.

GPS requires precise location. Nearby requests fine location on Android versions below API 31, Bluetooth permissions from API 31, and the nearby Wi-Fi permission from API 33. Microphone capture uses a separate permission request. After a successful Nearby grant the activity retries the chosen host or discovery action. After a microphone grant Intercom reports readiness and waits for another user action.

UI updates belong on the main thread. The code uses cancellation signals for one-shot GPS, generations for asynchronous search and discovery results, and worker or stream identity for audio. Check the owning lifecycle when adding a callback or resource. Offline tiles require an initial download, and city lookup depends on the device's geocoder. Pins are local to the device. Nearby range and transport depend on the handset and environment. The optional PIN controls admission, and Morse is a signal encoding.
