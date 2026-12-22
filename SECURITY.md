# Security Audit — Thamb QR v0.2.4

**Audited:** 2026-12-22  
**Scope:** Android manifest, permissions, local database, export/share pipeline, intent handling, floating overlay service, and CI workflow.

## Summary

Thamb QR uses zero third-party analytics or ad SDKs and avoids broad storage permissions. The `INTERNET` permission is declared solely for optional, user-configured **Batch Scan webhooks** (`WebhookEngine.kt`) using Android's built-in `HttpURLConnection`. During this review, three practical hardening gaps were identified and fixed.

## Findings & Fixes Applied

| ID | Severity | Area | Finding | Status |
| --- | --- | --- | --- | --- |
| QQR-01 | Medium | `HistoryExporter.kt` | CSV exports quoted commas/newlines but did not neutralize leading formula characters (`=`, `+`, `-`, `@`, `\t`, `\r`), allowing spreadsheet formula injection from malicious QR payloads. | **Fixed** — prefix formula-leading values with `'` before RFC-4180 quoting. |
| QQR-02 | Medium | `AndroidManifest.xml`, `backup_rules.xml`, `data_extraction_rules.xml` | `android:allowBackup="true"` with template rules allowed automatic cloud/device backup of scanned QR history (which can include Wi-Fi credentials, tokens, or private links). | **Fixed** — set `android:allowBackup="false"` and explicitly excluded `thambqr_database.db` and `datastore`. |
| QQR-03 | Low | `QrSystemActions.kt` | `http`/`https` `ACTION_VIEW` intents lacked `CATEGORY_BROWSABLE`, and exported PNGs in `cacheDir/qr_exports/` were not pruned after sharing. | **Fixed** — added `Intent.CATEGORY_BROWSABLE` for web URLs and 24-hour cache cleanup for `qr_exports/`. |

## Verified Controls

- **Network exposure:** `INTERNET` is used exclusively when a user enables and triggers a webhook in **Batch** mode. `WebhookEngine` restricts URL schemes to `http`/`https`, applies RFC-3986 URL-encoding or JSON-escaping (including control chars) to template placeholders, strips CR/LF from headers, enforces 8s connect / 10s read timeouts, and caps response previews at 2,048 characters. No `WebView`, third-party HTTP SDKs, or telemetry libraries are bundled. `network_security_config.xml` allows plain `http://` in addition to `https://` so any user-configured local, LAN, or custom webhook endpoint works.
- **Secrets:** No hardcoded API keys or credentials in source code.
- **Dynamic code loading:** No `DexClassLoader`, reflection-loaded payloads, or downloaded binaries.
- **SQL injection:** All Room DAO operations use compile-time parameterized queries (`@Query`, `@Insert`); no `rawQuery` or `execSQL`.
- **Component exports:** Only `MainActivity` is `android:exported="true"` (required for the launcher icon). `OverlayService` and `FileProvider` are `android:exported="false"`.
- **PendingIntents:** All notification `PendingIntent` instances use `FLAG_IMMUTABLE`.
- **Storage & media:** Uses zero-permission Android Photo Picker (`PickVisualMedia`) for image decoding and Storage Access Framework (`CreateDocument`) for saving CSV/JSON exports.
- **File sharing:** Scoped strictly to `cacheDir/qr_exports/`, `cacheDir/history_exports/`, and `cacheDir/apk_exports/` via `FileProvider` with temporary read-only URI grants. Previous APK copies are deleted before creating a new one.
- **Clipboard privacy:** Clipboard is read only on explicit user action (tapping **Paste**). Auto-copy runs only after a QR decode when enabled.
- **Overlay safety:** `OverlayService` checks `Settings.canDrawOverlays()` before attaching windows, checks `CAMERA` permission before upgrading foreground service type to `camera` on Android 14+, and tears down CameraX cleanly whenever the scanner overlay closes.

## Known Caveats

- **Debug signing in CI:** `.github/workflows/build-apk.yml` generates an ephemeral `debug.keystore` on runners so anyone can install test APKs directly from GitHub Releases. Do **not** publish debug-signed APKs to Google Play; configure a dedicated upload keystore stored in GitHub Secrets for release signing.
- **Scanned URLs:** Opening a scanned link delegates directly to the system browser/app handler. Users should inspect the decoded text shown in the result sheet/overlay before tapping **Open**.
- **Unencrypted local history & webhook config:** History entries (Room) and webhook templates/headers (DataStore) are stored in app-private storage (protected by Android's sandbox and excluded from cloud backups), not encrypted at rest with SQLCipher. Avoid pasting long-lived admin secrets into webhook headers and use **Clear All** in History if handling highly sensitive tokens.
- **Cleartext HTTP endpoints:** Plain `http://` is permitted via `network_security_config.xml` so self-hosted tools (LAN, localhost, custom APIs) work out of the box. Prefer `https://` for any public internet endpoint or when sending auth headers/secrets.

## Reporting Issues

Report security bugs via [GitHub Issues](https://github.com/mahaditech/quickqr/issues) or reach out via [github.com/mahaditech](https://github.com/mahaditech).
