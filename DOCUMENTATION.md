# ATLAS Developer Documentation

## Start here

| What you want to understand | Where to start |
| --- | --- |
| How a user reaches a screen | [Home and navigation](#home-and-navigation) |
| How areas, pins, and filters work | [Maps](#maps) |
| How the phone points toward a pin | [Position, heading, and Compass](#position-heading-and-compass) |
| How two phones exchange text, voice, or Morse audio | [Intercom](#intercom) |
| How one phone listens for or plays Morse | [Standalone Morse](#standalone-morse) |
| Where settings and temporary data go | [Storage, permissions, and maintenance](#storage-permissions-and-maintenance) |

An **Activity** owns an Android screen and receives lifecycle callbacks when it enters or leaves the foreground. An **Intent** asks Android to open another screen. A **callback** runs when an event arrives or an operation finishes. A **worker thread** does work that can block, such as reading audio, while the main thread keeps drawing and responding to taps. **SharedPreferences** stores small settings across launches. A **Bundle** holds selected UI state that Android can pass back when it recreates a screen.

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

## Home and navigation

[HomeActivity.java](app/src/main/java/org/nearbyatlas/HomeActivity.java) builds the menu in `onCreate()`. Each card uses the same builder with a title, description, icon, and destination class. The click handler creates an explicit intent, and Android adds the destination to the activity stack. Back returns to the previous screen through Android's default navigation.

| Card | Opens | Why it has its own screen |
| --- | --- | --- |
| Maps | `AtlasActivity` | Map rendering, download dialogs, and pin creation share a live map and the same camera. |
| Intercom | `RadioActivity` | Peer discovery, chat, and audio share a live connection session. |
| Morse | `MorseActivity` | Local tone playback and microphone decoding work independently of nearby peers. |
| Compass | `CompassActivity` | A sensor readout and saved pin guidance can work without opening the map renderer. |

The menu uses two columns when the window is both wide and short. A scroll container provides room when controls need more height. A touch delegate expands each button's hit area to its card, and its accessibility label includes the description. Decorative graphics do not duplicate that label.

## Maps

### AtlasActivity

[AtlasActivity.java](app/src/main/java/org/nearbyatlas/AtlasActivity.java) owns the MapLibre view and coordinates map controls, filters, saved areas, and personal pins. It initializes the map asynchronously. The map tools become available when the map is ready, and pin creation and filters become available when the style has loaded.

`showMap()` selects the OpenFreeMap Liberty style and sets MapLibre's connectivity override. Offline mode forces disconnected operation. Online mode clears that override. A style change invalidates the old sources, so the load callback reinstalls POIs, the pin source and its dot, center, and label layers, and the live position source. It then applies the saved filters. The bundled `assets/demo-style.json` is a sample style and is not referenced by this flow.

The camera saves latitude, longitude, zoom, tilt, and bearing. The compass button switches between heading follow and north up. Heading updates defer automatic camera rotation during a map gesture. Recenter uses a fresh GPS fix or prompts for precise location when needed.

On first setup, the activity tries a fresh fix, then a last known GPS fix no older than 120 seconds and no worse than 500 meters in reported accuracy. On API 30 and later it can request a current fix and offer manual selection after eight seconds. The selected center is recorded as pending before attempting the initial 3 km download. A successful download opens the offline region and marks setup complete. Skipping the first picker also marks setup complete. Manual downloads can use the current location, map center, city, or coordinates.

A long press or a tap in Add pin mode opens a naming dialog. The activity rejects blank names and saves each pin as a GeoJSON Point feature with coordinates in longitude, latitude order and a `properties.name` field. It wraps the stored array into a FeatureCollection for rendering. Tapping a rendered POI or pin can show a temporary caption.

The activity forwards Android lifecycle callbacks to MapView. On pause it saves the camera and stops recurring GPS and sensor work. On destruction it cancels location work, stops downloads, and dismisses tracked panels. Saved instance state can reopen a pin draft, area picker, or saved-region detail after recreation.

### Map tools menu

Open **Map tools** once the map instance is ready. The action list routes the selected button to a specific workflow in `AtlasActivity.openMenu()`.

| Menu item | What happens | Why this path exists |
| --- | --- | --- |
| Download around my location | `locate()` checks fine location, then asks the GPS provider for a one-time fix on API 30 or later. Cancel stops the pending request. A valid fix opens the radius chooser. | A saved region needs a fixed center. A cancellable one-time request avoids using a stale camera or waiting for the continuous marker service to supply a fix. |
| Download around map center | Passes the current camera target to `chooseRadius()`. | The user can pan to a destination and save it from elsewhere, even with location denied. |
| Saved offline maps | Lists existing regions, excluding the active download. Rows show the radius and center coordinates. Selecting a row loads its region status. | The radius and center help distinguish multiple areas. Checking status separately keeps opening an incomplete area out of the action list. |
| Online map | Calls `showMap(false)` and clears the offline connectivity override. | The map can fetch resources outside an already downloaded area. |
| Set area by city or coordinates | Opens the area picker. A successful selection opens the radius chooser. | This provides a way to select an exact or distant location without GPS or panning. |

#### City tab

Type a city and choose **Find city**. The search runs on a worker thread because the device's geocoder may perform network work. The UI displays **Searching…** and replaces any prior result rows. A result becomes a button only when it has latitude and longitude. `placeName()` uses the locality, then feature name or typed query as a fallback, and appends the region and country when available. That gives the user context when several results share a city name. No results produce a suggestion to add the country. A failed search offers coordinate entry. An older response can still arrive, so the callback must verify both the search generation and whether the dialog is still open.

#### Coordinates tab

Enter a latitude and longitude, then choose **Use coordinates**. The dialog validates latitude first, focuses the first invalid field, and accepts decimal commas as well as decimal points. Entering a valid center does not guarantee that the region fits. The download checks the entire rectangle after it adds the chosen radius. **Not now** skips initial setup, while **Cancel** closes the picker in the ordinary map-tools flow.

#### Walking area and download progress

The **Walking area** dialog offers 1, 2, and 3 km. The download definition uses a rectangle around the selected center. MapLibre then determines which tiles and supporting resources intersect that rectangle at the configured zoom levels. The activity checks that the current network advertises internet capability before starting and clears the offline connectivity override so the downloader can make requests. The progress dialog displays saved resource count and size. **Cancel** stops the region and dismisses the dialog. The observer also handles resource errors and the SDK tile limit. Calling the completion callback only after MapLibre marks the region complete keeps the map from switching to an unfinished download.

#### Saved area detail

- **Open offline** is available for complete regions. It centers the camera on the saved area, sets zoom 14, and switches to cached resources.
- **Change radius** asks for another radius. Choosing the current radius of a complete region opens it directly. Any actual replacement downloads first and deletes the original only after success, so a failed replacement still leaves the earlier saved region.
- **Delete area** opens a confirmation dialog. If deletion succeeds while the map is offline and the camera target was inside that region, Maps switches back to the online style flow.
- **Back** reopens the list. The dialog also handles cancellation without reopening a sheet during an activity configuration change.

### Map screen controls and readouts

- **Compass button.** Tap to switch between heading follow and north up. In follow mode, sensor updates can rotate the map camera and update the compass icon. The latest heading is held during a touch and applied after the gesture if follow is still active. This keeps the automatic camera movement from competing with the gesture.
- **Center on my position.** This uses the ongoing live location feed. With a fresh fix it moves the camera to the fix. With permission missing it asks for precise location. With permission present and no fresh fix it shows a waiting message. The separate map-tools GPS command starts a one-shot request because its job is choosing a download center.
- **GPS readout.** The text distinguishes missing precise permission, acquiring position, reported accuracy in meters, and a fix without accuracy. The periodic refresh clears expired position geometry even when no new GPS callback arrives.
- **Add pin.** Tap to enter placement mode. The banner tells the user to tap the map, and **Cancel pin** exits without placement. Long press is a shortcut. Selecting a point opens a form with coordinates, a prefilled name, and **Save pin** and **Cancel** actions. Saving trims the name and updates the GeoJSON overlay. An unfinished draft can survive recreation separately from saved pins.
- **Map feature tap.** Outside placement mode the code queries rendered layers at the tap location. The caption uses the feature name first, then subclass or class as a fallback. Using rendered features keeps hit testing aligned with what the user sees.

### Filters panel

The **Map details** panel groups controls for optional POIs, transport and roads, water, safety-related services, and personal overlays. Each checkbox position corresponds to a bit in the saved integer, so adding or moving a row requires checking compatibility with existing saved values.

| Action | Effect |
| --- | --- |
| Apply | Packs the checkbox selections into a bitmask, saves it, and reapplies layer visibility and POI expressions. |
| Hide optional details | Keeps roads, water, personal pin dots, and current position overlays. |
| Restore defaults | Restores roads and water plus hospitals and clinics, pharmacies, drinking water, emergency services, civil protection sites, pins, position, and place names. |
| Cancel | Closes the dialog without saving the draft checkbox selections. |

POI layers have minimum zooms, so a checked category can be absent while zoomed out. The style must also supply the expected source and matching feature classes. The personal-pins setting currently targets the `pin-dots` style layer. Check the center and label layers separately when changing pin visibility behavior.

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

### Compass controls and status

| Control or status | Code path | Why it behaves this way |
| --- | --- | --- |
| **Compass** | `chooseMode(false)` saves the mode, stops GPS, and refreshes the magnetic heading readout. | The rotation sensor can point to magnetic north without a location fix. |
| **Guide to pin** | `chooseMode(true)` starts GPS when the parsed destination list has entries. | Distance and bearing require both the phone's location and a target. |
| **Destination** | Opens the shared `MapPanel.choose()` dialog. Its callback saves the index and redraws immediately. | A list makes saved destinations selectable and keeps the selected name visible. The stored index is clamped after loading, so reordering or removing entries can change which pin it refers to. |
| **Open Maps** | Launches `AtlasActivity` when no saved destination is available. | Maps owns pin creation. Compass reloads the same preferences on resume so a newly saved pin can appear immediately. |
| **Allow location** / **Location settings** | Requests location permission or opens Android location settings, depending on the missing prerequisite. | Permission and GPS availability are separate conditions. Granting access does not turn on the provider. |
| **Waiting for GPS** | `refresh()` runs on location changes and on a one-second timer. | The timer also catches a fix aging out when no new callback arrives. |
| **Within GPS accuracy of pin** | `refresh()` leaves the bearing unset when the range is within the accuracy threshold. | A direction is unstable when the estimated position is already close enough that its uncertainty covers the pin. |

For example, when the phone faces 30° true and the pin is at 90° true, the needle points 60° clockwise from the top. Keeping both inputs in the same north reference avoids mixing magnetic heading with true bearing. The readout still shows a numeric bearing when GPS is available and the compass sensor is missing. In the compact layout the dial is removed while waiting for a pin or fix. The wide layout keeps its space so the controls do not jump sideways.

## Intercom

Start with [RadioActivity.java](app/src/main/java/org/nearbyatlas/RadioActivity.java). It owns the screen, a Nearby Connections client, and the active session. The screen has a radio status area, peer roster, push-to-talk controls, and two tool tabs named **Messages** and **Morse**. A tab changes which panel is visible without starting a new Activity. This lets users move between tools while staying connected. `render()` derives labels, enabled states, and status from current session data, so a connection callback and a button press can refresh the same controls through one method.

### Radio controls and peer roster

| Control | What the user does | Where to read the code |
| --- | --- | --- |
| **Host** | Opens the Host Channel dialog. Leave the guest PIN empty for an open channel, or enter a numeric PIN and tap Start Hosting. Cancel closes the dialog. | `configureHost()` saves the trimmed PIN in memory and calls `begin(true)`. |
| **Find radio** | Starts scanning and shows available radios. Tap **Link** beside a station to request a connection. **Stop search** ends a search. | `begin(false)`, the endpoint discovery callback, and `addAvailablePeers()`. |
| **Stop hosting** | Stops a host session. With linked peers the user confirms first. | The host click listener, `confirmDisconnect()`, and `endSession()`. |
| **Disconnect / Leave** | The host can disconnect an individual peer. A linked guest can leave the channel. The confirmation dialog lets the user keep the link. | `peerControl()`, `confirmDisconnect()`, and `removeLink()`. |
| **More links** | Opens the roster dialog when the summary has additional linked cards. | `renderRoster()`, `showPeerList()`, and `refreshPeerList()`. |

**How linking works.** The app advertises or discovers the service `org.nearbyatlas.radio.v1` with Nearby's `P2P_CLUSTER` strategy. Nearby chooses and manages the underlying transport. Each begin attempt publishes a temporary alias such as `ATLAS-XXXX`. The app tracks the endpoint ID separately from its human-readable alias. It also distinguishes a discovered peer in `peers`, an in-flight connection in `pending`, and an accepted link in `connected`. Discovering a device only makes it selectable. A successful connection result enables tools that require a link. The host limits pending plus connected peers to four, while a guest accepts the host it requested and maintains one link.

Both ends need to accept the Nearby connection. An open host accepts automatically. If configured with a PIN, the **host phone** displays a verification dialog for that guest. A match accepts, a mismatch keeps the dialog open, and Reject or Cancel rejects the link. The guest side accepts the requested host. The PIN check is an app-level admission step.

Discovery and startup failure listeners capture a session generation. Their callbacks can arrive after a user stops searching or starts again, so they check both the active flag and generation before changing state. On disconnect, the app removes the link and closes that peer's incoming streams. If there are no links left, ongoing transmission stops. The host sends each guest a roster of the other guests to fill out its UI. A name from that roster does not create a direct Nearby connection on the recipient's phone.

**Permissions.** `permissionsGranted()` and `requestPermissions()` keep Nearby and microphone requests separate. Nearby discovery uses precise location before API 31, Bluetooth scan, advertise, and connect from API 31, and also the Nearby Wi-Fi permission from API 33. The successful Nearby result retries Host or Find radio. A granted microphone request reports readiness and waits for a new PTT action. Text and generated Morse use their own paths without recording from the microphone.

### Hold to talk and the volume selector

Press and hold **Hold to talk** to send voice to connected peers. Slide down more than 64 dp during transmission to leave the mic open, then tap to close it. The on-screen hint reflects whether transmission is momentary or latched. **VOL UP**, **OFF**, and **VOL DOWN** select which hardware key can start and stop PTT. `VolumeLever` draws a scaled face and lever on a Canvas. The surrounding row handles touch selection and stores it as `pttVolumeKey` in the Activity preferences. Key-down ignores repeat presses, and key-up ends momentary transmission.

`startTransmit()` checks the link and current audio state first. It creates a pipe and sends its input as a Nearby STREAM payload. A worker runs `capture()`, which reads voice with Android `AudioRecord` at 16 kHz, mono, signed PCM16 and writes chunks of up to 640 bytes into the other end. A pipe connects the producer and consumer without building an entire recording in memory. It also gives transmission an explicit close operation. `stopTransmit()` clears the state and closes the writer. The worker releases the recorder and compares its pipe with the current one before posting final UI changes, so an old worker does not reset a replacement stream.

`onPayloadReceived()` checks that the sender is connected and caps active incoming streams. Each incoming stream is keyed by payload ID and played through an `AudioTrack` worker. A host relays audio to its other guests through an additional pipe while also playing it locally. The original sender is excluded to avoid feeding the same stream back. `readPcmFrame()` fills a frame across partial reads. `stopReceiving()` removes the payload from the active map before cancelling and closing it, allowing the worker to stop and release its track and relay. These audio workers perform blocking I/O outside the UI thread.

### Messages tab

**Messages** opens the history and text composer, closes the Morse panel, and clears the unread badge. Opening the panel scrolls to the latest history. Closing it dismisses a focused editor and its keyboard. Incoming messages update history, and when the panel is closed the unread badge increments and Android announces a new message for accessibility. The badge itself opens Messages.

**Send** trims input and requires at least one connected peer. `sendText()` encodes the draft as UTF-8 before checking the 8,000-byte limit. This check uses bytes because encodings for some characters take more than one byte. When sending starts the field clears. The Nearby success listener adds a local “You” entry. If the task fails and the user has left the composer empty, it restores the draft so the user can retry without losing newer text. `appendMessage()` trims old history once it grows large and only follows new entries if the view was already near the bottom. The displayed history is held in the Activity's view and is not stored on disk.

Roster and chat use the same Nearby BYTES payload type. `publishRoster()` prefixes a JSON array with a NUL and `ATLAS_ROSTER_V1:`, and `readRoster()` consumes matching packets before the ordinary text handler. This lets guests update the peer display without showing internal roster data as a chat message. Roster names and voice relay do not imply general chat relay. `sendText()` sends to the current endpoint list.

### Morse tab

| Control | Behavior |
| --- | --- |
| **Decode on/off** | Toggles the decoder for incoming Intercom audio. Listening to the audio itself continues with decoding off. |
| **WPM** | Cycles 10, 12, 15, 20, and 25 words per minute. The initial setting is 15. It determines both the receiver's expected dot duration and the sender's tone timing. |
| **Repeat icon** | Repeats generated Morse while the current stream is still active. The icon exposes its selected state for accessibility. |
| **Message to signal** | Accepts a draft of up to 140 characters. `MorseCode.encode()` validates the alphabet and presents an input error for an empty or unsupported draft. |
| **Transmit / Stop** | Sends generated audio to the linked peers, or stops current Morse transmission. It shares the outgoing pipe slot with voice PTT. |
| **Clear** | Clears the decode display and its history, and steps the decoder generation forward so results from before Clear cannot repopulate it. |

`transmitMorse()` converts WPM to samples per dot and opens a Nearby stream. The worker in `writeMorse()` generates sample buffers from `MorseActivity.tone()`, serializes them as little-endian PCM16, inserts silence for symbol and word gaps, and adds a trailing word gap. For repeat mode it uses the sample count to estimate when a pass ends and periodically checks whether to continue. The receiving end sees ordinary streamed audio, so the existing playback and host audio relay work without a separate Morse payload type.

On receive, `play()` assembles PCM frames and uses a `MorseDetector` for each stream when decoding is enabled. Speed changes, Decode, and Clear advance `decodeGeneration`. A playback worker checks this generation before publishing decode results and rebuilds the detector when it processes the next frame under the new settings. The readout combines active and completed output. The active buffer keeps the last 140 characters per stream, and `MorseHistory` stores up to four completed station entries in memory. When a decoded stream finishes under the current generation, the final decoded text can also appear in Messages. Standalone Morse listens to the phone microphone, whereas this tab feeds the same detector from Nearby stream bytes.

### Lifecycle and debugging

The manifest declares selected configuration changes for this Activity. `onConfigurationChanged()` updates the current layout and dialog sizing instead of constructing a new session on rotation. `onStop()` calls `endSession()`, which closes audio, stops advertising and discovery, disconnects endpoints, and empties the peer and decode state. Only the volume-key preference survives through the Activity preference store. Follow this ownership boundary when adding a callback that opens a dialog or starts I/O.

For a link that never appears, start at `begin()` and check permission state, discovery events, then `pending` and the connection result. For a linked peer with silence, trace `startTransmit()` through mic start and the stream payload callback before checking playback. For incorrect Morse with audible audio, compare the selected WPM at both ends and check which decode generation produced the readout.

## Standalone Morse

[MorseActivity.java](app/src/main/java/org/nearbyatlas/MorseActivity.java) is the independent audio tool opened by the **Morse** tile. Its two tabs share one speed selector and one audio worker. **Receive** analyzes sound reaching the phone microphone. **Send** plays synthesized sound through the phone audio output. Intercom reuses the encoding and detection classes for its own transport.

### Navigation, shared speed, and layout

| Control or behavior | What happens in the code and why |
| --- | --- |
| **Receive / Send** | The buttons call `select()` to swap panel visibility. Changing tabs calls `stopAudio()`, hides the keyboard if the draft owns focus, clears that focus, and resets the scroll position. This lets users switch tasks without leaving microphone capture or playback running behind the other tab. Switching tabs keeps the draft and decoded text in their existing views. |
| **Morse speed** | The spinner offers 10, 12, 15, 20, and 25 WPM. Receive uses the selection to estimate mark and silence duration, so it should match the source. Send uses it to set the timing of the generated signal. The spinner is disabled during an audio operation so the visible speed stays consistent with the value captured at startup. |
| **Responsive panels** | At 560 dp or wider, `addPanels()` places control and readout columns beside each other. Narrow windows stack them in the scroll view. The selected tab has a different visual state and an accessibility state description on API 30 and later. |

The `morse` preference file stores `speedWpm`. Older data stored a `speedIndex` into a four-item list that did not contain 12 WPM. The activity interprets that index using the old list before saving the numeric WPM. This preserves the user's intended speed after the options change. Android instance state separately restores the draft, decoded text, spinner position, active tab, and repeat setting. Active audio is tied to the old activity instance. The readouts and draft do not form a saved message history.

### Receive tab

1. **Start listening** calls `toggleListening()`. If microphone access is missing, Android shows the permission prompt. A grant retries the action if the activity is still in Receive and is not finishing. A denial displays a permission message.
2. **Capture** runs off the UI thread in `capture(wpm)`. It prefers `UNPROCESSED` when Android advertises it, otherwise uses `VOICE_RECOGNITION`, and retries recorder initialization with `MIC` if needed. Processing intended for speech can alter steady tones, so the first choice requests a less processed input where available. Hardware may still affect the recorded signal.
3. **Frame assembly** reads mono 16-bit PCM at 16,000 samples per second. A read may return fewer samples than requested, so the loop fills a 160-sample buffer before calling `MorseDetector.accept()`. Complete frames keep each detector timing step equal to 10 ms.
4. **Decoded text** receives characters through a callback posted to the UI thread. The callback checks the worker token before appending, so a stopped operation cannot overwrite output from a later one. At 4,000 characters or more the next update trims the first 1,000 characters before appending. **Clear** empties the readout without stopping the microphone or resetting the detector.
5. **Stop listening** clears the worker token. The capture loop exits after it next observes the change, and its cleanup block releases the recorder. Standalone capture relies on trailing silence to finish the last character, so stopping immediately after a mark can leave it unprinted.

### Send tab

| Control | Implementation |
| --- | --- |
| **Draft** | The text field limits input to 240 characters. A `TextWatcher` calls `preview()` on each edit. |
| **Morse code** | The selectable preview displays encoded symbols separated by spaces, with `/` as a word separator. Unsupported input displays the encoder's error instead. |
| **Play Morse / Stop playback** | Empty or invalid input disables starting. A running operation remains stoppable. On launch the activity encodes the current draft and captures the selected timing before starting the background worker, so edits do not rewrite tones already being generated. |
| **Repeat playback** | The separate icon toggles a volatile value read by the playback worker. It can be changed while playback is active. The icon exposes the current state to accessibility services on API 30 and later. |

`playback()` precomputes dot and dash samples using the shared 700 Hz `tone()` generator. Its edge envelope softens abrupt transitions. A dot lasts 1.2 seconds divided by WPM, so at 20 WPM it lasts 60 ms or 960 samples. A dash lasts three dots. Gaps within a character, between characters, and between words are one, three, and seven dot units respectively. A slash token triggers the longer gap in the preceding character's branch and emits no tone itself. Repeating adds a seven-unit pause between passes.

The activity streams PCM through `AudioTrack` and requests the built-in speaker if it finds one. The final route remains subject to Android audio routing. The worker checks cancellation between blocking writes of up to 256 samples. On normal completion, it waits until the playback head reaches the total number written before releasing the track, which preserves audio still in the queue.

### Shared encoder and detector

- [MorseCode.java](app/src/main/java/org/nearbyatlas/MorseCode.java) keeps matching arrays of characters and dot/dash patterns. `encode()` uppercases with `Locale.ROOT`, collapses whitespace between words, and reports unsupported characters. `decode()` looks up a completed pattern and emits `?` for an unknown one. Changing table order requires keeping both arrays aligned.
- [MorseDetector.java](app/src/main/java/org/nearbyatlas/MorseDetector.java) checks energy first, then measures how strongly each frame matches frequencies from 250 to 1,800 Hz in 50 Hz steps with Goertzel power. This permits reception of tones other than the app's own 700 Hz. Normalization compares the peak with total frame energy, so the decision is less sensitive to overall volume alone.
- Receive uses the detector's acoustic mode. Its dynamic amplitude floor combines an estimate of ambient noise with a fraction of recent tone level. Once a tone starts, a lower score suffices to hold it. This helps the decoder avoid treating brief level changes as separate marks. Intercom uses the simpler fixed-score mode.
- A transition requires two consecutive frames agreeing on the new state. Marks shorter than 0.4 expected dot units are ignored. A mark below two dot units is a dot, and a longer mark is a dash. The symbol buffer holds at most 12 marks. Two silent dot units finish a character, and six mark a pending space that appears only with the next character. These receive thresholds leave margin before the nominal three- and seven-unit transmit gaps.

### Audio ownership and troubleshooting

`startAudio()` installs a volatile `Thread` reference as the current operation token. `stopAudio()` drops the token and restores the controls. Both capture and playback check it, and `onStop()` stops work when leaving the activity. Checking identity rather than a single running flag prevents a late callback from an older worker from stopping a newer one. Recorder and track cleanup run in their respective worker paths. A worker exception reports **Audio unavailable** if that worker still owns the screen.

When diagnosing a bad decode, follow the path in order. Confirm that the selected WPM matches the sender. Check the logged `ATLAS_MORSE_TEST` audio source selection. A blank readout points to the capture, tone, or letter-boundary stages, while question marks mean the decoder assembled a pattern it could not match to the table. The tone frequency sweep, acoustic gates, and timing are in `MorseDetector`, while speaker routing, capture buffering, and permissions are in `MorseActivity`.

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

### Tracing a report from the UI to the code

| Report | Follow this path | What to distinguish |
| --- | --- | --- |
| A saved pin appears in Maps but the Compass cannot guide to it | Follow `AtlasActivity.addPin()` through the `pins` preference, then `CompassActivity.loadPins()` and `refresh()`. | An empty destination list, a missing precise location grant, a disabled GPS provider, and an expired fix are different states. |
| Map controls are disabled after switching mode | Follow the asynchronous style load in `AtlasActivity.showMap()`. | Map readiness gives you the MapLibre map object. Style readiness supplies the sources and layers that buttons need. |
| An old city search reappears after switching tabs | Follow the search generation in `MapAreaPicker` from submission through its completion callback. | A result can be valid data but belong to a superseded request. |
| Two phones find each other but exchange no audio | Follow connection result, `startTransmit()`, the capture worker, and the receiving payload callback. | Discovery, a connected endpoint, microphone permission, and PCM playback are separate stages. |
| A Morse character is missed after stopping | Follow the last PCM frame into `MorseDetector` and check how that caller ends the stream. | The detector needs enough quiet frames to finish a letter unless the caller explicitly flushes it. |

When changing screen behavior, start at the click or selection callback and trace which method owns the state change. Then follow the callback or render method that displays the result. For changes that cross screens, such as pin creation and guidance, follow the shared data format and exercise both readers and writers when verifying the change.
