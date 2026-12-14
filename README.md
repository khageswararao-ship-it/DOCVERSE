# DOCVERSE

> **Your Documents. Your Space. Your Control.**

Created by **Ravada Khageswar Rao** — DOCVERSE is a 100% free, ad-free, offline-first mobile document workspace, PDF studio, default PDF & file reader, and secure sharing application.

## Repository Structure

- `apps/docverse_android/` — Native Android app (**Kotlin + Jetpack Compose**)
- `backend/` — Go API & relay server (5-minute Connect IDs, scheduled delivery, auth/devices, selective sync, workspaces)
- `packages/` — Shared protocol specifications
- `infrastructure/` — Docker Compose setup
- `documentation/` — Architecture blueprint & technical stack notes
- `branding/` — Master logo, adaptive icons, and Windows banner assets

## Modules Implemented

1. **Onboarding & Security:** Scrollable Rules & Default Reader Agreement, Name-only login (5-friend referral unlock for name editing), password/PIN + hardware biometrics + Recovery Key, brute-force cooldown lockout, Auto-Lock timer (`Off`, `Immediate`, `15s`, `30s`, `1m`), and screen capture protection (`FLAG_SECURE`).
2. **All Mobile Files & Private Vault:** Whole-phone browser (`PDF`, `Docs & Text`, `Photos`, `Videos`, `Archives & APK`) with direct reading and permanent deletion, plus an encrypted Private Vault with nested folders, tags, favorites, duplicate detection, and 30-day Recently Deleted recovery.
3. **DOCVERSE Studio:** Image/Camera/Text-to-PDF Converter, Low/Medium/High Compressor, PDF Editor (merge, split, rotate, reorder, markup, signatures, watermark), Camera Edge Scanner + offline OCR, and individual PDF password lock/unlock.
4. **Quick Share & Connect:** One-tap Quick Share anywhere via Android Quick Share/Bluetooth, DOCVERSE Offline Bluetooth & Local Wi-Fi Direct, Internet 5-Minute Temporary IDs & QR, and Saved Frequent Contacts.
5. **Schedule, Backup & Sync:** Scheduled reminders & offline time-locked delivery packages (`.dvlock`), encrypted `.pdfvault` archive backup/restore/verification, optional account registration & device revocation, and selective folder sync.
6. **Workspaces, Automation & Insights:** Shared collaboration folders with Owner/Editor/Viewer roles, comments/annotations & version history, dry-run previewed workflow rules, and local-only storage/transfer Insights.

## Build & Verify (Windows PowerShell)

```powershell
# Verify Go backend
cd D:\Projects\Apps\DOCVERSE\backend
go vet ./...
go build ./...

# Run Android unit tests + build signed obfuscated Release APK
cd D:\Projects\Apps\DOCVERSE\apps\docverse_android
$env:JAVA_HOME = "C:\Program Files\Java\jdk-25.0.2"
.\gradlew.bat testDebugUnitTest assembleRelease
```

Release APK output: `apps/docverse_android/app/build/outputs/apk/release/app-release.apk` (copied to `DOCVERSE_Release.apk`).
