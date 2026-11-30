# ATLAS

Free Android prototype for civilian offline preparedness. No account or subscription. MapLibre displays OpenFreeMap data and supports pan, pinch zoom, twist, tilt, compass reset and private pins saved on-device. Long press to add a pin and tap one to read it.

Use **Maps → Map tools → Download around my location** or **Download around map center**, choose 1, 2 or 3 km, and wait until the download finishes. Internet is needed for the first download, through Wi-Fi or mobile data. The rectangular pack covers the selected radius and stores zoom levels 10–16. Reopen it under **Saved offline maps**. Packs remain on this device until app data is cleared or the app is removed. Larger or denser areas can hit provider limits. Place search and walking directions are pending.

Maps follows the phone compass by default. Tap the heading button to switch to north up. The clean basemap shows roads, water and mapped essentials. Filters adds optional POI categories. Long press the map to save a named point locally.

## Build

JDK 17 and Android SDK 35. Use `gradlew.bat assembleDebug` on Windows.

## Roadmap

1. Add a local searchable POI index with provenance and snapshot dates. Keep drinking water separate from bodies of water. Add live GNSS accuracy and timestamp, saved map management, and personal pin editing and export.
2. Build on the existing Nearby radio session by adding a durable outbox, duplicate suppression, delivery receipts and structured pin sharing. Keep the map usable independently of the messaging transport.
3. Add local-only hotspot fallback. Test group size 2–5 before experimental relay or voice notes.

## Device acceptance

### Text and live radio prototype

Open **Intercom** on every phone. In airplane mode, manually enable Bluetooth and Wi-Fi without joining a router. Tap **Find nearby devices** on each phone, then **Pair with** from one side. Compare the displayed verification code and accept on both. Each handset pairs directly with each participant it needs to reach.

1. Send a text message in each direction. The sender's queue indicator does not assert delivery. Verify the received text on the recipient's screen.
2. Enable the microphone on both phones. Hold **Hold to talk** and say a sentence. The other handset should begin playing the live stream before release. Release and reverse roles. Repeat with three phones and verify both listeners receive the same talk burst.
3. Release, cancel a touch, or leave the screen and verify the microphone stops. Check disconnection and repeat pairing after returning.

Google Play Services Nearby handles the encrypted transport. Radio sessions run with the radio screen open. Messages are kept in the session UI. Simultaneous talk bursts can collide, and there is no message relay or shared floor arbitration in this build.

Run on Redmi Note 13 Pro+ and Galaxy S26 Ultra separately. Reboot in airplane mode, open map, pan/zoom/twist/tilt and reset north. Add a pin and check it after restarting. When real region packs exist, repeat for an unvisited neighborhood and verify labels and POI search. For chat, keep cellular off and re-enable Wi-Fi and Bluetooth with no access point, then check pairing, receipts and retry. Neither physical device is verified here.

## Related projects

- OSHI (https://oshi-messenger.com/) is the closest overlap: offline messaging and offline maps.
- Briar (https://briarproject.org/how-it-works/) provides local messaging over Wi-Fi and Bluetooth.
- Organic Maps (https://organicmaps.app/) provides offline maps, search and navigation.

