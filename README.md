# Nearby Atlas

Free Android prototype for civilian offline preparedness. No account or subscription. This first slice uses an explicitly schematic local demo map, not usable geography. It renders with MapLibre offline and supports pan, pinch zoom, twist, tilt, compass reset and private pins saved on-device. Long press to add a pin and tap one to read it.

## Build

JDK 17 and Android SDK 35. Use `gradlew.bat assembleDebug` on Windows.

## Roadmap

1. Import complete regional maps from a source permitting offline distribution. Package styles, tiles, fonts and sprites, plus a local searchable POI index with provenance and snapshot dates. Keep drinking water separate from bodies of water. Add GNSS accuracy and timestamp, and personal pin editing and export.
2. Add Nearby Connections with mutual verification code, durable outbox, duplicate suppression and delivery receipts. Add sharing a pin as a structured message. Keep the map usable independently of the messaging transport.
3. Add local-only hotspot fallback. Test group size 2–5 before experimental relay or voice notes.

## Device acceptance

Run on Redmi Note 13 Pro+ and Galaxy S26 Ultra separately. Reboot in airplane mode, open map, pan/zoom/twist/tilt and reset north. Add a pin and check it after restarting. When real region packs exist, repeat for an unvisited neighborhood and verify labels and POI search. For chat, keep cellular off and re-enable Wi-Fi and Bluetooth with no access point, then check pairing, receipts and retry. Neither physical device is verified here.

## Related projects

- OSHI (https://oshi-messenger.com/) is the closest overlap: offline messaging and offline maps.
- Briar (https://briarproject.org/how-it-works/) provides local messaging over Wi-Fi and Bluetooth.
- Organic Maps (https://organicmaps.app/) provides offline maps, search and navigation.

