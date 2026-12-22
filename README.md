<div align="center">
  <img src="docs/logo.png" alt="Thamb QR Logo" width="128" height="128" />

  <h1>Thamb QR</h1>

  <p>
    Fast Android QR scanner, creator, floating overlay, and batch webhook tool.<br />
    Zero ads. Zero tracking. Open source under MIT.
  </p>

  <p>
    <img src="https://img.shields.io/badge/version-0.2.4-0B4A97?style=flat-square" alt="Version 0.2.4" />
    <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024%E2%80%9337)-1B66C9?style=flat-square" alt="Android 7.0+" />
    <img src="https://img.shields.io/badge/license-MIT-0D9488?style=flat-square" alt="MIT License" />
  </p>

  <p>
    <a href="../../releases">Download APK</a> ·
    <a href="#features">Features</a> ·
    <a href="#batch-webhook-setup">Webhook Setup</a> ·
    <a href="#build-locally">Build</a> ·
    <a href="SECURITY.md">Security</a>
  </p>
</div>

---

**Author:** [Mahadi Hassan](https://github.com/mahaditech)  
**Package:** `com.aistudio.thambqr.mvrktn`

## Features

### Fast QR Scanner
- CameraX + ZXing QR-only center-ROI pass with reusable frame buffers.
- Tap-to-focus, center auto-focus, and inverted fallback for dark-mode QR codes.
- Flashlight toggle and **front / back camera switch**.
- Gallery image scanning via the zero-permission Android Photo Picker (`PickVisualMedia`).
- Direct **Save Contact** button when scanning contact (`vCard` / `MECARD`) or `tel:` QR codes, alongside Copy / Share / Open.
- Optional **auto-clipboard copy** and haptic feedback on decode.

### Batch Scan, Webhooks & Title CSV Export
- Dedicated **Batch** tab for continuous scanning with pause/resume, flash, and camera switch.
- **Batch Title** — set a name before scanning; saved with every record in Room DB v2, shown as badges in History, exported in CSV/JSON, and sent as `${title}` in webhooks.
- **Export Batch CSV by Title** — tap **Export** next to the Batch Title field to pick the **Active** title, any saved batch title, **Untitled**, or **All scanned batches** and **Save CSV** or **Share CSV**.
- **10-minute duplicate guard** — blocks repeat scans and duplicate webhook requests for the same QR code within 10 minutes.
- **2-second `Data submitted · 200 OK` popup** — compact toast-style confirmation shown strictly when the webhook returns HTTP `200`, displaying the submitted data.
- **Flexible webhook engine** — paste any `http://` or `https://` URL or a `curl` command (`-X`, `-H`, `-d`/`--data`/`--data-raw`, line continuations, and smart quotes handled automatically).
- **Safe encoding & transport** — RFC-3986 URL-encoding, full JSON control-char escaping, CRLF header sanitization, 8s connect / 10s read timeouts, and 2,048-char response previews.
- **Clear confirmation dialog** — asks before clearing the current batch session (History records stay untouched).
- Built-in **Help / Hide** guide card, live template preview, **Test** button, and per-item **Retry**.

### Instant QR Creator
- Real-time high-contrast QR generation while you type.
- Quick templates: **Link**, **Text**, **Phone (Contact vCard with Name + Phone fields)**, and **Email**.
- Share generated QR PNGs via `FileProvider`, save to History, or show directly on screen.

### Floating Overlay Bubble
- Draggable bubble over other apps with quick **Scan**, **Create**, **Open App**, and **Stop** actions.
- Built-in overlay camera scanner with flash and result card, plus an instant QR creator textbox.
- Foreground notification controls for fast access while multitasking.

### History & Export
- Local **Room v2** database with search, **All / Scanned / Created** filters, and batch title badges.
- Pin, copy, open, show on overlay, delete, or clear all entries.
- Formula-injection-neutralized UTF-8-BOM **CSV** and structured **JSON** export (Save via SAF or Share via `FileProvider`).

### Theme & Utility
- **Light / Dark / Auto** theme toggle under **Overlay → Appearance**.
- **Share App APK** directly from **Overlay → About Thamb QR** via `FileProvider`.
- Adaptive Material You layout (bottom navigation on phones, navigation rail on tablets/foldables).

## Batch Webhook Setup

Paste a plain URL (GET) or a `curl` command inside **Batch → Webhook**.

```bash
curl -X POST \
  -H 'X-Scan-Key: your-secret-key' \
  -H 'Content-Type: application/json' \
  -d '{"title":"${title}","qr_data":"${data}","format":"${format}","scanned_at":"${iso}","timestamp":${timestamp},"count":${count},"device":"${device}"}' \
  'YOUR_WEBHOOK_URL'
```

| Variable | Description |
| --- | --- |
| `${data}` | Decoded QR text (URL-encoded in URLs, JSON-escaped in JSON bodies) |
| `${title}` | Current **Batch Title** |
| `${raw}` | Unescaped raw QR text |
| `${format}` | Payload type (`URL`, `WIFI`, `TEXT`, etc.) |
| `${iso}` | UTC ISO-8601 timestamp |
| `${timestamp}` | Unix timestamp in milliseconds |
| `${count}` | Sequence number in the current batch |
| `${device}` | Phone manufacturer and model |

> Plain `http://` is enabled in `network_security_config.xml` so self-hosted/LAN tools (such as local PocketBase) work out of the box. Prefer `https://` for public endpoints or auth headers.

## Download APK

Pre-built APKs are published automatically to **[Releases](../../releases)** via GitHub Actions on pushes to `main`/`master` or `v*` tags. You can also download builds from **Actions → Build & Release Thamb QR APK → Artifacts**.

## Build Locally

Requirements: **JDK 21** and **Android SDK (API 37)**.

```bash
chmod +x ./gradlew
./gradlew :app:assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`

> Debug builds use `debug.keystore`. Configure a dedicated upload keystore outside the repository for production store releases.

## Permissions

| Permission | Purpose |
| --- | --- |
| `CAMERA` | Live QR scanning in Scan, Batch, and floating overlay modes |
| `INTERNET` | Sending user-configured Batch webhooks only (no ads, analytics, or background calls) |
| `SYSTEM_ALERT_WINDOW` | Drawing the floating bubble, instant creator, and QR overlay card |
| `FOREGROUND_SERVICE` / `SPECIAL_USE` / `CAMERA` | Keeping the user-initiated floating overlay and in-overlay scanner running |
| `POST_NOTIFICATIONS` | Foreground notification with Scan / Create / Stop actions (Android 13+) |
| `VIBRATE` | Optional haptic confirmation when a QR code is detected |

Thamb QR does **not** request broad storage/media permissions (`READ_MEDIA_IMAGES`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`).

## Tech Stack

- **Kotlin** · **Jetpack Compose** · **Material 3**
- **CameraX** (`core`, `camera2`, `lifecycle`, `view`) & **ZXing Core** (`3.5.3`)
- **Room** (`2.7.0`) + KSP & **DataStore Preferences** (`1.1.7`)
- Lightweight local vector XML icons (no `material-icons-extended` bloat)
- Bundled static typography: Space Grotesk, Inter, JetBrains Mono

## Security

See [SECURITY.md](SECURITY.md) for the security audit, hardening fixes, and known caveats.

## License

Thamb QR is open source under the [MIT License](LICENSE) © 2026 Mahadi Hassan.
