# ATLAS

**Offline maps and nearby communication for civilian preparedness.**

When mobile data, internet access, or normal communication services are unavailable, ATLAS helps people prepare with a map saved on their phone and simple ways to stay in touch with nearby people. Download a local map before you need it, mark useful places yourself, and use a nearby radio channel for voice, text, or Morse audio.

ATLAS is a **prototype preparedness tool**, not an emergency service. It does not replace official guidance, emergency numbers, a dedicated radio, or a tested emergency plan. Morse is a way to encode a message; it is **not encryption** and should not be treated as confidential.

## Screenshots

<p align="center">
  <img src="docs/screenshots/offline-map-pois-dark.png" alt="Offline map around Paris with nearby points of interest visible in ATLAS dark woodland theme" width="420" />
  <br />
  <sub>Offline map with mapped points of interest · dark woodland theme</sub>
</p>

<p align="center">
  <img src="docs/screenshots/intercom-messages-dark.png" alt="ATLAS Intercom messages in dark woodland theme" width="480" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/morse-send-dark.png" alt="ATLAS Morse send screen in dark woodland theme" width="480" />
</p>

## What ATLAS can do

- **Prepare an offline map.** Download a 1, 2, or 3 km area while you have internet access. Open saved areas later without a data connection. The first map setup can use your location, a city search, or coordinates.
- **Mark places that matter to you.** Add named pins to the map. Personal pins are stored on that device.
- **Reach nearby ATLAS users.** Host or find a local Intercom channel and exchange short text messages or live push-to-talk audio. Nearby Connections chooses an available local transport; a mobile data connection or internet provider is not required for an established nearby session. Wi-Fi and Bluetooth need to be enabled as requested by Android and supported by the devices.
- **Choose an open or PIN-gated channel.** The host may leave the PIN blank or set one for guests to enter before joining. The PIN is a channel admission check, not end-to-end message encryption.
- **Send or decode Morse.** Use the standalone Morse screen to listen for audible tones and decode them, or enter text and play it as Morse. The Intercom also has a compact Morse tab for sending tones over the live channel or decoding received audio.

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

For questions, support, or maintainer contact details, visit [porfyro.dev](https://porfyro.dev).

Issues and pull requests are welcome. Please include Android version, device model, steps to reproduce, and logs or screenshots when reporting a problem. Avoid posting private location data, phone identifiers, or other sensitive information.
