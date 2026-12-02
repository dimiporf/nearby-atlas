# ATLAS

**Prepared maps. Nearby communication. Useful alternatives when the usual network is gone.**

In a crisis, it may not be a dramatic loss of everything at once. It may be a familiar phone with no signal, a damaged connection, a power cut, or a family trying to find its way through an unfamiliar area. When internet access and everyday services cannot be counted on, having essential information already on the device can make a real difference.

ATLAS is being built for that moment. Before heading out, download a map of the area to your phone. Once saved, the map can be opened without mobile data or an internet connection. It shows mapped points of interest—such as medical facilities and other local services where that information is available—and lets you add your own named pins for places that matter to your group: a meeting point, a shelter, a route marker, or a useful landmark.

<p align="center">
  <img src="docs/screenshots/offline-map-poi-selected-dark-portrait.png" alt="Portrait screenshot of the ATLAS offline map in dark woodland theme with the Dr. Cordula Christoph point of interest selected; location permission is granted, but GPS is still acquiring indoors" width="360" />
  <br />
  <sub>Portrait · offline map with a selected point of interest · location permission granted; GPS fix unavailable indoors · dark woodland theme</sub>
</p>

When people are nearby but ordinary communication services are not, ATLAS can host a local Intercom channel. Phones discover one another through Google Nearby Connections, which uses supported local radio links such as Wi-Fi or Bluetooth; an internet provider or fixed broadband connection is not required for a nearby session. The channel is open by default. The person hosting it can choose to set an optional PIN for guests.

The Intercom offers push-to-talk voice and in-channel text. If speaking is inconvenient, a user can send Morse audio through the channel, while another connected phone can listen and translate the tones into text. The standalone Morse screen works independently too: it can listen to audible Morse and decode it, or turn typed text into tones played through the phone speaker.

<p align="center">
  <img src="docs/screenshots/intercom-connected-dark-portrait.png" alt="Portrait screenshot of ATLAS Intercom connected to a nearby station in dark woodland theme" width="360" />
  <br />
  <sub>Portrait · connected Intercom with push-to-talk controls · dark woodland theme</sub>
</p>

<p align="center">
  <img src="docs/screenshots/morse-send-light-portrait.png" alt="Portrait screenshot of the ATLAS Morse send screen with sample text and repeat control in the light desert theme" width="360" />
  <br />
  <sub>Portrait · type a message and play it as Morse, with repeat control · light desert theme</sub>
</p>

### A simple example

Before a trip, a group downloads a map around its destination and checks that the places it may need are mapped. Someone adds a custom meeting point. Later, if the mobile network is unavailable, the saved map and those pins remain on that phone. Nearby group members can create an ATLAS channel, share short updates, use push-to-talk, or exchange Morse audio. Each person can still use the standalone Morse tool when they are not connected to an Intercom.

The goal is straightforward: **prepare useful local information in advance, keep it on your phone, and have more than one way to communicate nearby.**

## Important to know

ATLAS is a **prototype preparedness app**, not an emergency service. It does not replace official instructions, emergency numbers, a dedicated radio, or a tested emergency plan. Map coverage and POI accuracy depend on the underlying map data and should be checked before relying on them. Downloads must be made before going offline, and nearby communication depends on device compatibility, radio conditions, range, and Android permissions.

Morse is a signal format, **not encryption**. Anyone who can hear the tones may be able to decode them. An optional channel PIN controls who may join; it does not provide end-to-end confidentiality for channel messages.

## Use ATLAS

### 1. Prepare your map

1. Open **Maps** while connected to the internet. Map tiles must be downloaded in advance; ATLAS cannot fetch a new area while fully offline.
2. On first setup, choose your current location or enter a city or latitude/longitude. Location access is used only if you choose location-based setup or centering.
3. Choose a radius of **1 km, 2 km, or 3 km** and wait for the download to finish.
4. Open **Map tools → Saved offline maps** to open, resize, or delete saved areas. Downloaded map data is stored locally on the device.
5. Long-press the map to add a named pin. Tap a pin to view it. Pins are private to that installation and are not shared with other phones.

Map area downloads require internet. City lookup also uses Android's geocoder and may require a network connection. Downloaded map coverage and detail depend on the map data available for that area. Keep offline maps up to date and verify critical routes and facilities in person.

### 2. Connect an Intercom channel

1. On one phone, open **Intercom → Host**. Leave the PIN blank for an open channel, or set an optional guest PIN.
2. On each other phone, open **Intercom → Find radio**, select the host, and complete Android's nearby-device permission prompts. An open channel admits guests without a PIN; on a PIN-gated channel, guests enter the host's PIN before joining.
3. Once linked, exchange text in **Messages** or press and hold **Hold to talk** to transmit voice. The host can disconnect a participant; a guest can leave the channel.
4. If preferred, set the three-position volume PTT control to **VOL UP**, **OFF**, or **VOL DOWN**. The selected volume key acts as push-to-talk while the Intercom is active.
5. Open **Morse** in the Intercom to transmit Morse audio over the channel, optionally repeat it, or enable decoding to display received Morse as text. Use **Messages** for ordinary text.

Nearby Connections uses the phones' available local radios and may use Bluetooth or Wi-Fi. The exact transport is selected by Google Play services and device capabilities; ATLAS does not promise a particular radio path or range. Keep the phones close, enable Wi-Fi and Bluetooth, and grant the nearby-device permissions. Voice and Morse transmission also require microphone permission. A live Intercom session is intended to run with its screen open. Messages are for the current session; this build does not provide durable message history or relay messages beyond connected participants.

### 3. Use standalone Morse

1. Open **Morse** from the main menu and choose **Receive** or **Send**.
2. In **Receive**, set a speed close to the sender's speed, grant microphone access, and tap **Start listening**. Place the phone near the audible Morse tone; decoded text appears on screen.
3. In **Send**, type a message and tap **Play Morse**. Use the repeat icon to loop playback; tap again to stop.

Morse tones can be heard by people nearby. Morse encoding does not conceal or encrypt what you send.

## Install and build

### Install a debug APK

ATLAS is currently distributed through build instructions only; no prebuilt APK is published. To build and install the current debug version:

1. Install **JDK 17** and **Android SDK Platform 35**.
2. Clone this repository and connect an Android device with USB debugging enabled, or start an Android emulator.
3. From the repository root, run:

   ```bash
   # Windows
   gradlew.bat assembleDebug

   # macOS / Linux
   ./gradlew assembleDebug
   ```

4. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install it with Android Studio or `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

The app currently targets Android API 35 and declares Android API 29 as its minimum. Intercom discovery depends on Google Play services Nearby Connections. Android will request nearby-device, microphone, or location permissions when the corresponding feature needs them. Permission prompts are controlled by Android and can be declined in system settings.

### Build checks

```bash
gradlew.bat assembleDebug lintDebug
```

## Current limitations

- Offline maps must be downloaded before going offline; the first download and city lookup need internet. The app does not currently ship with a preloaded regional map database.
- Map pins are local to one phone and are not shared through Intercom.
- Nearby range, transport choice, and connection reliability vary by handset, Android version, surroundings, and battery settings. Test the exact devices and area you intend to use.
- ATLAS is a prototype. Do not rely on it as your only emergency communication method. Morse is not encryption, and an optional PIN does not make the channel confidential.

## Map data and attribution

Map rendering uses [MapLibre Native](https://maplibre.org/) and [OpenFreeMap](https://openfreemap.org/). Map data is from [© OpenStreetMap contributors](https://www.openstreetmap.org/copyright) and is available under the Open Database License (ODbL). Interactive map attribution is displayed by the map renderer.

## License

ATLAS is licensed under the [Apache License 2.0](LICENSE).

## Contributing

See the [developer documentation](DOCUMENTATION.md) for the architecture, source files, and feature flows.

For questions, support, or maintainer contact details, visit [porfyro.dev](https://porfyro.dev).

Issues and pull requests are welcome. Please include Android version, device model, steps to reproduce, and logs or screenshots when reporting a problem. Avoid posting private location data, phone identifiers, or other sensitive information.
