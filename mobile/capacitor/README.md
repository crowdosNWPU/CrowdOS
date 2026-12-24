# CrowdOS Worker — Capacitor 6 Native Container (Android & iOS)

This standalone template wraps the CrowdOS v1.6.0 mobile Worker web application (`/worker`) into installable **Android (`.apk`/`.aab`)** and **iOS (`.ipa`)** native apps using **Capacitor 6**. It is completely decoupled from the root Maven reactor and Vite build.

## Prerequisites

- **Node.js 20+** and `npm`
- **Android**: Android Studio Hedgehog+ with JDK 17 and Android SDK 34
- **iOS** (macOS only): Xcode 15+, CocoaPods (`gem install cocoapods`)

## 1. Install Wrapper Dependencies

```bash
cd mobile/capacitor
npm install
```

## 2. Choose Deployment Mode (Live Server vs. Bundled Static Assets)

### Option A — Live CrowdOS Server URL (Recommended for Production Field Ops)

Point Capacitor directly at your HTTPS CrowdOS server's `/worker` route so workers always receive live API updates, SSE pushes, and dynamic forms:

```bash
# macOS / Linux
CROWDOS_SERVER_URL="https://crowdos.example.com/worker" npm run cap:sync

# Windows PowerShell
$env:CROWDOS_SERVER_URL = "https://crowdos.example.com/worker"; npm run cap:sync
```

> **LAN HTTP Development Note**: For local Wi-Fi testing against an HTTP server (never in production), also set `CROWDOS_ALLOW_CLEARTEXT=true` so Android permits non-HTTPS traffic to your LAN IP.

### Option B — Bundled Static `crowdos-web/dist` (Offline-First Shell)

1. Build `crowdos-web` into `crowdos-web/dist`:
   ```bash
   cd ../../crowdos-web
   npm ci
   npx vite build --outDir dist
   ```
2. Copy the built bundle into `mobile/capacitor/www`:
   ```bash
   cd ../mobile/capacitor
   npm run sync:web        # macOS / Linux
   # or on Windows PowerShell:
   npm run sync:web:win
   ```
   *(If `crowdos-web/dist` does not exist, `sync-web` automatically falls back to `crowdos-server/src/main/resources/static` from the default Vite build.)*

## 3. Generate & Package Android (Android Studio)

```bash
npm run add:android
npm run cap:sync
npm run cap:android
```

Inside `android/app/src/main/AndroidManifest.xml`, add the required camera, GPS, and microphone permissions before building a release APK/AAB:

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
<uses-permission android:name="android.permission.CAMERA" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />

<uses-feature android:name="android.hardware.camera" android:required="false" />
<uses-feature android:name="android.hardware.location.gps" android:required="false" />
```

> If testing against a plain HTTP LAN server, temporarily add `android:usesCleartextTraffic="true"` on the `<application>` tag and remove it before Play Store / production release.

In Android Studio, select **Build → Generate Signed Bundle / APK** to package the worker app.

## 4. Generate & Package iOS (Xcode)

```bash
npm run add:ios
npm run cap:sync
npm run cap:ios
```

Inside `ios/App/App/Info.plist`, add the required privacy usage descriptions (App Store submission rejects builds missing these keys):

```xml
<key>NSCameraUsageDescription</key>
<string>CrowdOS Worker uses the camera to capture geotagged field photos and scan QR/barcodes for crowdsensing tasks.</string>
<key>NSPhotoLibraryAddUsageDescription</key>
<string>CrowdOS Worker saves watermarked evidence photos when requested by the user.</string>
<key>NSLocationWhenInUseUsageDescription</key>
<string>CrowdOS Worker uses your GPS location to verify task geofences and record field sensing trajectories.</string>
<key>NSMicrophoneUsageDescription</key>
<string>CrowdOS Worker uses the microphone to measure ambient noise (dB) and record field audio clips.</string>
```

In Xcode, configure your Signing Team under **Signing & Capabilities**, then select **Product → Archive** to distribute via TestFlight or Ad Hoc IPA.

## 5. Offline PWA & Service Worker Notes

- CrowdOS Worker includes an IndexedDB offline submission queue (`crowdos-web/src/utils/offlineQueue.ts`) that buffers field photos, form answers, and sensor readings when cellular signal drops and automatically flushes them once back online.
- Keep `server.androidScheme: 'https'` (default in `capacitor.config.ts`) or serve CrowdOS over **HTTPS** so Web Geolocation, MediaDevices (Camera/Microphone), and Service Worker caching (`sw.js`) run in a secure browser context.
