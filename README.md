# CP-E35Q Live Studio — Professional Phone-Free YouTube Streaming for CP Plus CP-E35Q

> **Direct Downloads (v2.0.0)**
> - **Android App (Signed Universal APK, Android 7–15):** [Download CP-E35Q-Live-Studio-v2.0.0.apk](https://github.com/farooqueserajofficial-crypto/cp-e35q-live-studio/raw/v2.0.0/releases/v2.0.0/CP-E35Q-Live-Studio-v2.0.0.apk)
> - **Headless 24/7 Relay Server (Windows / Linux / Pi / Docker):** [Download CP-E35Q-Relay-Server-v2.0.0.zip](https://github.com/farooqueserajofficial-crypto/cp-e35q-live-studio/raw/v2.0.0/releases/v2.0.0/CP-E35Q-Relay-Server-v2.0.0.zip)

Engineered specifically for the **CP Plus CP-E35Q (3MP 2304×1296 @ 20fps, H.265 video, G.711A audio, 355° Pan / 59° Tilt, 2.4GHz Wi-Fi)** camera.

## Why Standard Apps Fail on CP Plus CP-E35Q (And How This App Fixes Every One)

1. **H.265 + G.711A Incompatible With YouTube RTMP:** The CP-E35Q streams **H.265 (HEVC)** video and **G.711A** audio. Standard YouTube Live RTMP rejects both when copied raw. **CP-E35Q Live Studio** automatically transcodes **H.265 → H.264 (2s GOP @ 20fps)** and **G.711A → AAC 44.1kHz** in `1080p HD`, `720p Fast`, or `Native 3MP`.
2. **Hidden ONVIF & RTSP URLs on CP-E35Q:** On CP-E35Q, ONVIF is hidden on older firmware and ezyKam+ never prints the RTSP URL. This app includes a full **ONVIF SOAP Client** (`GetDeviceInformation` → `GetProfiles` → `GetStreamUri` → `GetSnapshotUri` → `PTZ ContinuousMove`) plus multi-port RTSP fallback probing.
3. **100% Phone-Free 24/7 Operation:** Your Android phone is ONLY a lightweight Connect/Disconnect remote + live snapshot/PTZ viewer. All video encoding runs on the headless relay server (PC, Raspberry Pi, or cloud VPS).
4. **Clean 24-Hour Non-Intermixing YouTube Sessions:** Every 24 hours (or 12h VOD-Safe / Daily 00:00), the relay cleanly finishes the previous recording and starts a brand-new YouTube session so days never mix together.

---

## Step 1 — Enable ONVIF on Your CP Plus CP-E35Q (One-Time)

1. Open the **CP Plus ezyKam+** app and select your **CP-E35Q**.
2. Check **Device Update / Firmware** — update to **`v2.21.051` or newer**.
3. **Important CP-E35Q Quirk:** If you do not see **ONVIF** in camera settings after updating, remove/unpair the camera from ezyKam+ and re-add it on your 2.4GHz Wi-Fi.
4. Open the camera → tap **`⋮` (three dots, top-right)** → **ONVIF** → toggle **ON** → set an ONVIF password.

*(If your CP-E35Q unit does not expose ONVIF, switch to the **Tuya Cloud** tab inside CP-E35Q Live Studio and link via Smart Life / Tuya India `https://openapi.tuyain.com`.)*

---

## Step 2 — Start the Headless 24/7 Relay Server

- **Windows PC (One-Click):** Double-click `relay-server/install-windows.bat`
- **Raspberry Pi / Linux (Runs 24/7 on Boot):** Run `bash relay-server/install-linux-pi.sh`
- **Docker:** `cd relay-server && docker compose up -d --build`

Once started, you immediately have a full **Studio Web Control Center** at `http://<your-pc-or-pi-ip>:8787` (works in any phone or desktop browser!).

---

## Step 3 — Install the Signed Universal Android APK

APK path: `android-app/app/build/outputs/apk/release/app-release.apk`
- Supports **Android 7.0 – Android 15** (`minSdk 24`, `targetSdk 34`)
- Signed with **v1 + v2 + v3 APK Signature Schemes** with adaptive & legacy launcher icons
- Minimal optional permissions only (**Local Wi-Fi Discovery** without GPS, **Notifications**)

### Using the App
1. **CP-E35Q Tab:** Enter your Relay URL (`http://192.168.x.x:8787`), check the **ezyKam+ Consent** box, tap **1. Scan LAN**, enter your ONVIF password, and tap **2. Auto-Probe** — RTSP port, path, firmware, and H.265→H.264 pipeline auto-fill automatically!
2. **YouTube Tab:** Paste your YouTube Stream Key (turn Auto-Start & Auto-Stop ON in YouTube Studio) or sign in via YouTube OAuth API, choose **24 Hours** (or **12h VOD-Safe**), and save.
3. **Live Tab:** Verify live video with **Snapshot**, adjust camera angle with the **355° PTZ pad**, and tap **CONNECT**. You can close the app or power off your phone immediately!
