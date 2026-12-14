# DOCVERSE — Phase 0 Master Blueprint

> **Tagline:** *Your Documents. Your Space. Your Control.*  
> **Core Promise:** **100% Free** • **Zero Ads** • **Zero AI** • **Offline-First** • **Shareable With Anyone**  
> **Target Platforms:** Android • iOS • Windows

![DOCVERSE Brand Logo](C:/Users/RAVADA KHAGESWAR RAO/.gemini/antigravity/brain/13c3a450-b9e6-4e95-99c1-e4a09cd454c4/docverse_logo.jpg)

---

## 0. Brand & "Free + Shareable" Design Principles

1. **Logo & Favicon Asset Usage:**
   - **Full Banner (`docverse_logo.jpg`, 1024×682):** Used on the **Splash Screen**, **Desktop Sidebar Header**, and **About / Share App** card.
   - **Cropped Emblem (`D` + Electric Blue/Violet Orbital Ring):** Centered and exported as square `512×512` / `1024×1024` icons for Android adaptive launcher icon, iOS AppIcon, Windows `.ico`, and web/app favicon—keeping icons crisp at small sizes without tiny unreadable text.
2. **Simple & 100% Free for Everyone:**
   - Zero paywalls, zero subscriptions, zero ads, and zero telemetry trackers.
   - **Guest Mode by Default:** Users can open DOCVERSE and immediately use the Private Vault, PDF Reader, Studio tools, Backups, and Offline Nearby Sharing **without creating an account**.
   - **Zero AI:** Deterministic, predictable tools only—no LLMs, no chatbots, no surprise cloud uploads.
3. **Shareable App Distribution ("Share DOCVERSE"):**
   - Built-in **"Share DOCVERSE"** button inside **Home**, **Connect**, and **Settings**:
     - **Android:** Shares the signed universal `.apk` installer directly from the device (`FileProvider` + Android Share Sheet / Bluetooth / Nearby) so friends can install DOCVERSE completely offline without an app store.
     - **Windows / iOS:** Shares clean direct installer links / QR code (`EXE` / `MSIX` / Store link) + project release page.

---

## 1. System Architecture Diagram

```mermaid
flowchart TD
    subgraph Client["DOCVERSE Cross-Platform App (Flutter: Android / iOS / Windows)"]
        UI["7-Tab Responsive UI\n(Home, Vault, Studio, Connect, Schedule, Workspace, Settings)"]
        SEC["App Lock & Crypto Layer\n(AES-256-GCM, PBKDF2/Argon2id, Biometrics, Recovery Key)"]
        VAULT["Offline Vault Engine\n(Private Encrypted Files + SQLite Metadata)"]
        STUDIO["PDF Studio Engine\n(PDFium Reader/Render, Image/Text->PDF, Compress, QPDF Merge/Split, Scan)"]
        CONN["Connect & Schedule Orchestrator\n(5-Min IDs, QR, Local Queue, Time-Lock)"]
        ADAPT["Platform Networking Adapters\n(Wi-Fi HTTP+mDNS | Android Nearby/BT | iOS Multipeer | Windows LAN)"]

        UI --> SEC
        UI --> VAULT
        UI --> STUDIO
        UI --> CONN
        VAULT --> SEC
        CONN --> ADAPT
        CONN --> SEC
    end

    subgraph Nearby["Offline Nearby Channel (No Internet)"]
        PEER["Nearby DOCVERSE Device\n(Local Wi-Fi / Hotspot / Bluetooth / BLE)"]
    end

    subgraph Backend["DOCVERSE Backend (Go + Docker)"]
        API["Go REST + WebSocket API\n(Auth, 5-Min Sessions, Schedule, Workspace, Sync)"]
        PG["PostgreSQL\n(Accounts, Devices, Workspaces, Sync Metadata)"]
        RD["Redis\n(5-Min Ephemeral Transfer IDs, Rate Limits, Nonces)"]
        S3["S3-Compatible Ephemeral Object Store\n(Encrypted Relay Blobs & Scheduled Time-Locks)"]
        RTC["WebRTC Signaling & TURN/STUN Relay\n(Direct Encrypted P2P Fallback)"]

        API --> PG
        API --> RD
        API --> S3
        API --> RTC
    end

    ADAPT <-->|"Encrypted Local Socket / BT RFCOMM"| PEER
    CONN <-->|"TLS 1.3 + E2EE Payloads"| API
    CONN <-->|"DTLS/E2EE DataChannel"| RTC
```

---

## 2. Complete Repository Structure

```text
DOCVERSE/
├── apps/
│   └── docverse_flutter/
│       ├── lib/
│       │   ├── main.dart
│       │   ├── app.dart
│       │   ├── core/
│       │   │   ├── constants/        # Colors, typography, app limits, routes
│       │   │   ├── crypto/           # AES-256-GCM, key derivation, recovery keys
│       │   │   ├── database/         # SQLite schema, DAOs, migrations
│       │   │   ├── network/          # TLS API client, WebSocket, E2EE transfer protocol
│       │   │   ├── platform/         # MethodChannels (BT, Wi-Fi Direct, App Share, Lock)
│       │   │   ├── security/         # Auto-lock lifecycle observer, biometric gate
│       │   │   └── theme/            # Graphite Dark + Clean Light themes
│       │   ├── features/
│       │   │   ├── onboarding/       # Guest setup, password setup, recovery key export
│       │   │   ├── home/             # Dashboard cards, storage meter, quick actions
│       │   │   ├── vault/            # Private folders, tags, search, recycle bin, duplicates
│       │   │   ├── reader/           # High-speed PDF reader, bookmarks, annotations
│       │   │   ├── studio/           # Converter, Compressor, Editor, Camera Scanner, Lock
│       │   │   ├── connect/          # 5-Min Internet ID + QR & Offline Nearby Share
│       │   │   ├── schedule/         # Timed reminders, nearby queue, time-locked delivery
│       │   │   ├── backup_sync/      # .pdfvault encrypted backup & opt-in folder sync
│       │   │   ├── workspace/        # Shared folders, permissions, comments, versions
│       │   │   ├── insights_auto/    # Deterministic automation rules & local insights
│       │   │   └── settings/         # Lock timer, theme, device revocations, Share App
│       │   └── shared/
│       │       ├── widgets/          # Glass cards, progress bars, file tiles, QR modals
│       │       └── utils/            # File size formatters, MIME/magic-byte validators
│       ├── assets/
│       │   ├── branding/             # docverse_logo.jpg, docverse_icon.png, favicon.png
│       │   └── icons/
│       ├── android/                  # Kotlin: FileProvider (APK share), BT RFCOMM, Nearby, Scan
│       ├── ios/                      # Swift: Multipeer Connectivity, PDFKit/VisionKit, Keychain
│       └── windows/                  # C++/WinRT: LAN mDNS, Credential Locker, Window Lock
├── backend/
│   ├── cmd/
│   │   └── server/main.go            # Entry point (HTTP + WebSocket + background cleanup worker)
│   ├── internal/
│   │   ├── config/                   # Env config (no hardcoded secrets)
│   │   ├── auth/                     # JWT + Argon2id + device session tracking
│   │   ├── connect/                  # 5-min ephemeral IDs, approval handshake, WebRTC/Relay
│   │   ├── schedule/                 # Time-locked encrypted blobs & expiry cleaner
│   │   ├── sync/                     # Selective folder delta sync & conflict detection
│   │   ├── workspace/                # Shared folders, RBAC, comments, file versions
│   │   ├── middleware/               # Rate limiter, TLS/CORS, request validation
│   │   └── storage/                  # PostgreSQL, Redis & S3/MinIO adapters
│   ├── migrations/                   # SQL up/down migrations
│   └── tests/                        # Unit & integration tests
├── packages/
│   ├── shared_models/                # Shared JSON/Protobuf contracts & status enums
│   ├── crypto_protocol/              # Shared E2EE envelope & checksum specifications
│   ├── transfer_protocol/            # Chunking, resume, and verification specs
│   └── document_engine/              # Native PDF/image compression & page-ops FFI wrapper
├── infrastructure/
│   ├── docker-compose.yml            # PostgreSQL, Redis, MinIO (S3), Go API, Coturn (TURN)
│   ├── Dockerfile.backend
│   └── .env.example
├── documentation/
│   ├── PHASE_0_BLUEPRINT.md
│   └── TECHNICAL_DECISIONS.md
└── README.md
```

---

## 3. Technology & License-Safe Dependency Selection

> [!IMPORTANT]
> Every core package below uses **permissive open-source licenses** (**BSD-3, MIT, Apache-2.0, zlib**) or **built-in OS APIs**—avoiding expensive commercial SDKs and restrictive AGPL traps so DOCVERSE remains 100% free and distributable on all stores and via direct APK.

| Layer | Choice | License | Purpose |
| :--- | :--- | :--- | :--- |
| **UI Framework** | Flutter (Dart) + Riverpod | BSD-3 / MIT | Single responsive codebase for Android, iOS & Windows |
| **Navigation** | `go_router` | BSD-3 | Deep links, responsive desktop rail + mobile bottom nav |
| **Local Metadata DB** | `drift` + `sqlite3_flutter_libs` | MIT / Public Domain | Type-safe SQLite with full-text search (FTS5) |
| **Secure Key Storage** | `flutter_secure_storage` | BSD-3 | Android Keystore / iOS Keychain / Windows Credential Locker |
| **Local & E2EE Crypto** | `cryptography` (AES-256-GCM, X25519, Argon2id/PBKDF2) | Apache-2.0 | Encrypts vault files, `.pdfvault` backups, and transfers |
| **App Lock & Biometrics** | `local_auth` + custom `WidgetsBindingObserver` | BSD-3 | Immediate lock on app exit/background + fingerprint/FaceID |
| **PDF Reader & Renderer** | `pdfrx` (PDFium) | MIT + Apache-2.0/BSD | Fast scrolling, text selection, search, thumbnails, page->image |
| **PDF Creation & Text/Image->PDF** | `pdf` (Dart) + `image` | Apache-2.0 / MIT | Multi-image to PDF, text/notes to PDF, watermarks, signatures |
| **PDF Merge/Split/Compress/Lock** | Native OS APIs (`PdfDocument`/`PDFKit`) + **QPDF** FFI / `syncfusion`? *(No Syncfusion — use QPDF!)* **QPDF** | Apache-2.0 | Lossless merge, split, rotate, reorder, stream compression, PDF password encryption |
| **Camera Scanner** | Android ML Kit Doc Scanner / iOS VisionKit / `image` crop fallback | Apache-2.0 / OS | Edge detection, perspective crop, B&W / grayscale / crisp enhance |
| **OCR (Optional Flag)** | Google ML Kit Text Recognition (offline, no GenAI) / Windows OCR | Apache-2.0 / OS | Extracts searchable text from scanned pages 100% locally |
| **QR Display & Scan** | `qr_flutter` + `mobile_scanner` | BSD-3 | 5-Min Connect ID QR generation & camera scanning |
| **Nearby Local Discovery** | `bonsoir` (mDNS) + local HTTP server (`shelf`) + Platform Channels | MIT / BSD-3 | Cross-OS Wi-Fi/Hotspot file drops + Android Bluetooth RFCOMM/Nearby + iOS Multipeer |
| **Internet P2P** | `flutter_webrtc` + Go `pion/webrtc` signaling | BSD-3 / MIT | Direct phone-to-phone encrypted file streams with relay fallback |
| **Backend Runtime** | Go (`chi` or `gin`, `pgx`, `go-redis`, `aws-sdk-go-v2`) | BSD-3 / MIT | High-performance API, WebSocket broker, cleanup workers |
| **Backend Stores** | PostgreSQL + Redis + MinIO (S3-compatible) | PostgreSQL / BSD / AGPL*(self-hosted MinIO/SeaweedFS)* | Account/workspace metadata, 5-min ephemeral IDs, encrypted temp blobs |

---

## 4. Platform Compatibility Assessment

| Capability | Android | iOS | Windows | Design Strategy |
| :--- | :--- | :--- | :--- | :--- |
| **Build from Windows PC** | Yes (Direct) | **Requires macOS / Xcode** (or Cloud CI like Codemagic/GitHub Actions) | Yes (Direct) | Build & test Android + Windows locally; use macOS CI for iOS `.ipa`. |
| **Encrypted Private Vault** | App private `filesDir` + Android Keystore | App Sandbox + iOS Keychain | `%LOCALAPPDATA%\DOCVERSE` + DPAPI/Credential Locker | Unified `VaultCryptoService` with AES-256-GCM per-file keys. |
| **Auto-Lock on Exit** | `onPause` / `onStop` + `FLAG_SECURE` (blocks screenshots) | `AppLifecycleState.paused` + blur overlay in app switcher | Window minimize/close/idle lock | Immediate lock option (`0s`) + privacy blur snapshot. |
| **5-Min Internet Transfer** | Full support (WebRTC + Relay) | Full support (foreground; push/local alert when active) | Full support | Identical encrypted chunk protocol across all 3 platforms. |
| **Offline Nearby Transfer** | **Wi-Fi Direct + Local Wi-Fi + Bluetooth RFCOMM** | **Local Wi-Fi (mDNS) + Multipeer Connectivity** *(No raw BT file push to Android)* | **Local Wi-Fi (mDNS) + Hotspot HTTP + Classic BT (where paired)** | **Local Wi-Fi / Mobile Hotspot HTTP+mDNS** acts as universal cross-OS bridge; Android-to-Android also supports direct **Bluetooth RFCOMM** with zero Wi-Fi! |
| **Camera Doc Scanner** | Built-in Camera + Auto Edge Crop | Built-in Camera + VisionKit | File import / Webcam fallback | Scanner tab adapts cleanly to webcam or file import on Windows. |
| **Scheduled Transfers** | `WorkManager` background triggers | Local Notification reminder at scheduled time (iOS blocks silent BT wake) | Background task / system tray runner | Clearly distinguish auto-triggered (Android/Win) vs tap-to-send (iOS) or server-assisted time-lock. |
| **Offline App Sharing** | **Direct APK Share** via Share Sheet / BT | App Store / TestFlight link share | Direct `.exe`/`.msix` installer share | Built-in "Share DOCVERSE" screen tailored per OS. |

---

## 5. Database Schema

### A. Local SQLite Schema (Every Device — Works 100% Offline)

```sql
CREATE TABLE folders (
    id TEXT PRIMARY KEY,
    parent_id TEXT REFERENCES folders(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    color_hex TEXT,
    sync_enabled INTEGER NOT NULL DEFAULT 0,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE TABLE documents (
    id TEXT PRIMARY KEY,
    folder_id TEXT REFERENCES folders(id) ON DELETE SET NULL,
    title TEXT NOT NULL,
    original_filename TEXT NOT NULL,
    mime_type TEXT NOT NULL,
    file_extension TEXT NOT NULL,
    size_bytes INTEGER NOT NULL,
    sha256_hash TEXT NOT NULL,
    encrypted_blob_path TEXT NOT NULL,     -- Relative path inside private vault
    wrapped_file_key BLOB NOT NULL,        -- File DEK wrapped with Vault Master Key
    nonce BLOB NOT NULL,
    page_count INTEGER DEFAULT 0,
    is_favorite INTEGER NOT NULL DEFAULT 0,
    is_trashed INTEGER NOT NULL DEFAULT 0,
    trashed_at INTEGER,
    is_pdf_password_locked INTEGER NOT NULL DEFAULT 0,
    ocr_text TEXT,                         -- Optional local searchable text
    last_read_page INTEGER DEFAULT 1,
    last_opened_at INTEGER,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE VIRTUAL TABLE documents_fts USING fts5(doc_id UNINDEXED, title, tags_text, ocr_text);

CREATE TABLE tags (
    id TEXT PRIMARY KEY,
    name TEXT UNIQUE NOT NULL
);

CREATE TABLE document_tags (
    document_id TEXT REFERENCES documents(id) ON DELETE CASCADE,
    tag_id TEXT REFERENCES tags(id) ON DELETE CASCADE,
    PRIMARY KEY (document_id, tag_id)
);

CREATE TABLE annotations (
    id TEXT PRIMARY KEY,
    document_id TEXT REFERENCES documents(id) ON DELETE CASCADE,
    page_number INTEGER NOT NULL,
    type TEXT NOT NULL,                    -- highlight, underline, draw, note, signature
    payload_json TEXT NOT NULL,
    created_at INTEGER NOT NULL
);

CREATE TABLE transfer_history (
    id TEXT PRIMARY KEY,
    direction TEXT NOT NULL,               -- send | receive
    transport TEXT NOT NULL,               -- internet_p2p | internet_relay | bluetooth | wifi_local
    peer_device_name TEXT,
    file_count INTEGER NOT NULL,
    total_bytes INTEGER NOT NULL,
    message_text TEXT,
    status TEXT NOT NULL,                  -- queued | transferring | delivered | received | rejected | expired | failed
    created_at INTEGER NOT NULL,
    completed_at INTEGER
);

CREATE TABLE scheduled_jobs (
    id TEXT PRIMARY KEY,
    job_type TEXT NOT NULL,                -- sender_reminder | nearby_queue | time_locked_send | time_locked_receive
    document_ids_json TEXT NOT NULL,
    message_text TEXT,
    transport TEXT NOT NULL,               -- internet | bluetooth | wifi_local
    scheduled_for INTEGER NOT NULL,        -- UTC epoch ms
    unlock_at INTEGER,                     -- For time-locked delivery
    status TEXT NOT NULL,                  -- queued | uploading | uploaded | delivered | received | unlocked | expired | failed
    remote_session_ref TEXT,
    created_at INTEGER NOT NULL
);

CREATE TABLE backups (
    id TEXT PRIMARY KEY,
    file_path TEXT NOT NULL,
    file_size_bytes INTEGER NOT NULL,
    doc_count INTEGER NOT NULL,
    checksum_sha256 TEXT NOT NULL,
    destination TEXT NOT NULL,             -- local | pendrive | cloud
    created_at INTEGER NOT NULL
);

CREATE TABLE automation_rules (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    trigger_type TEXT NOT NULL,            -- on_import | on_receive | on_schedule
    condition_json TEXT NOT NULL,
    action_json TEXT NOT NULL,
    enabled INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE security_audit_logs (
    id TEXT PRIMARY KEY,
    event_type TEXT NOT NULL,              -- app_unlock, app_unlock_fail, recovery_used, key_rotated, export_file
    device_info TEXT,
    created_at INTEGER NOT NULL            -- Never store passwords, PINs, or keys here
);
```

### B. Backend PostgreSQL + Redis Schema (Optional Online Features)

- **Redis (Ephemeral, Auto-Expiring):**
  - `connect:id:{code}` → JSON `{receiver_device_id, receiver_pub_key, ws_node, created_at}` (**TTL = 300 seconds / 5 minutes**)
  - `ratelimit:connect:{ip}` → Counter (prevents brute-forcing 5-minute IDs)
  - `nonce:transfer:{id}` → Single-use flag (prevents replay attacks)
- **PostgreSQL (Registered Accounts, Scheduling, Sync & Workspaces):**
  - `users(id, email, password_argon2id, created_at)`
  - `devices(id, user_id, device_name, platform, public_key, revoked_at, last_seen)`
  - `relay_transfers(id, receiver_id_code, sender_meta_json, total_bytes, status, expires_at)`
  - `scheduled_deliveries(id, sender_user_id, receiver_lookup_hash, encrypted_manifest, s3_object_key, deliver_after, expires_at, status)`
  - `sync_folders(id, user_id, name, version, updated_at)` & `sync_files(id, sync_folder_id, encrypted_s3_key, sha256_hash, version, updated_at)`
  - `workspaces`, `workspace_members(role: owner|editor|viewer)`, `workspace_documents`, `workspace_comments`

---

## 6. API & Transfer Protocol Design

### Connect (5-Minute Internet Sharing) Flow

```mermaid
sequenceDiagram
    participant R as Receiver App
    participant S as Go Server + Redis
    participant X as Sender App

    R->>S: POST /v1/connect/session (ephemeral X25519 pubkey)
    S->>R: 201 Created { code: "DV-849201", expires_in: 300 }
    Note over R: Shows Code + QR + 05:00 Countdown

    X->>S: POST /v1/connect/request { code, sender_pubkey, files_manifest, optional_msg }
    S->>R: WebSocket: INCOMING_REQUEST { sender_device, file_names, sizes, total_bytes, msg }
    Note over R: User reviews & taps ACCEPT or REJECT

    R->>S: POST /v1/connect/respond { session_id, decision: "accept" }
    S->>X: WebSocket: REQUEST_ACCEPTED (WebRTC Offer / Relay Token)

    alt Direct WebRTC P2P succeeds
        X-->>R: E2EE Chunked Stream directly phone-to-phone
    else Carrier NAT blocks P2P
        X->>S: PUT /v1/relay/chunk (AES-256-GCM encrypted chunks)
        R->>S: GET /v1/relay/chunk
        Note over S: Auto-wipes chunks + session ID immediately after download or at 5-min expiry
    end
```

### Core REST + WebSocket Endpoints

| Group | Endpoint | Purpose |
| :--- | :--- | :--- |
| **Auth (Optional)** | `POST /v1/auth/register`, `POST /v1/auth/login`, `POST /v1/auth/refresh`, `POST /v1/devices/revoke` | Registered accounts & device management (Guest mode bypasses these completely) |
| **Connect (5-Min ID)** | `POST /v1/connect/session` | Generate 5-minute single-use ID + QR payload (works for Guest & Registered users!) |
| | `DELETE /v1/connect/session/{code}` | Immediately cancel/invalidate ID |
| | `POST /v1/connect/request` | Sender submits files manifest + message against 5-min ID (rate-limited) |
| | `POST /v1/connect/respond` | Receiver explicitly approves or rejects |
| | `WS /v1/connect/ws` | Real-time approval alerts & WebRTC ICE signaling |
| | `PUT/GET /v1/relay/{transferId}/chunk` | Encrypted temporary relay with SHA-256 chunk verification |
| **Schedule** | `POST /v1/schedule/create`, `GET /v1/schedule/{id}/status` | Server-assisted time-locked encrypted packages + auto-expiry |
| **Sync & Backup** | `GET/POST /v1/sync/delta`, `POST /v1/backup/upload-url` | Selective encrypted folder sync & optional cloud `.pdfvault` backup |
| **Workspace** | `POST /v1/workspaces`, `POST /v1/workspaces/{id}/invite`, `POST /v1/workspaces/{id}/comments` | Shared folders, roles (Viewer/Editor), version history, access revocation |

---

## 7. Security, Encryption & Recovery Design

1. **Two Isolated Security Domains (Zero Mixing):**
   - **Domain 1 — Local Vault Key (Always Offline):** Protects your stored PDFs even if you never create an account.
   - **Domain 2 — Cloud Account Auth (Optional):** Protects sync/workspace logins. Your cloud login password can *never* decrypt your local Vault or cloud-synced files (Zero-Knowledge E2EE).
2. **How Local Vault Encryption Works:**
   - User creates a **Vault Password/PIN** during onboarding.
   - A random **256-bit Vault Master Key (`VMK`)** is generated.
   - Every file imported or created gets its own unique random **256-bit File Key (`DEK`)**, encrypted using **AES-256-GCM** (`nonce` + `auth tag` verified on read).
   - Each `DEK` is wrapped by the `VMK`, and `VMK` is wrapped by:
     1. Key derived from User Password/PIN via **Argon2id** (or PBKDF2-HMAC-SHA256 fallback), stored in hardware-backed `Keystore / Keychain / DPAPI`.
     2. User's **24-word / 32-byte Recovery Key** (shown once during setup with mandatory confirmation/export).
3. **Lock-on-Exit & Privacy Shield:**
   - `WidgetsBindingObserver` listens for `inactive` / `paused` / `detached`.
   - When the user exits or switches apps, DOCVERSE clears decrypted memory buffers, wipes any temporary reader cache files, overlays a branded privacy cover in the Recent Apps switcher (`FLAG_SECURE` on Android), and triggers the Lock Screen immediately (or per configurable lock delay: `Immediate`, `15s`, `1m`).
4. **End-to-End Transfer Keys (Connect):**
   - Each 5-minute session generates a fresh **ephemeral X25519 keypair**. Even if the Relay server fallback is used, the server only sees **AES-256-GCM ciphertext**—it cannot open your PDFs or read your attached message.
5. **Untrusted Input Guard:**
   - All incoming/imported files are checked by **magic-byte headers** (e.g., `%PDF-`), size limits, and sanitized filenames against path traversal (`../`) before entering the Vault.

---

## 8. UI/UX Screen Map (Simple, Clean 7-Section Layout)

```mermaid
flowchart LR
    LOCK["App Lock Screen\n(PIN / Password / Biometrics)"] --> HOME["1. Home\n(Dashboard, Storage, Quick Tools, Share App)"]

    HOME --> VAULT["2. Vault\n(Folders, Tags, Search, Recycle Bin)"]
    VAULT --> READER["PDF Reader\n(Dark Mode, Bookmarks, Annotate)"]

    HOME --> STUDIO["3. Studio\n(Converter, Compressor, Editor, Scanner, Lock)"]

    HOME --> CONNECT["4. Connect\n(Internet 5-Min ID+QR | Offline Nearby/BT)"]

    HOME --> SCHEDULE["5. Schedule\n(Reminders, Nearby Queue, Time-Locked)"]

    HOME --> WORKSPACE["6. Workspace\n(Shared Folders, Roles, Comments)"]

    HOME --> SETTINGS["7. Settings\n(Lock Timer, .pdfvault Backup, Sync, Auto Rules, Insights, Share DOCVERSE)"]
```

- **Desktop (Windows):** Left collapsible navigation rail (`240px`) + Top global search & drag-and-drop dropzone + Main grid/list workspace + Optional right contextual Inspector panel (metadata, tags, file size, quick encrypt).
- **Mobile (Android & iOS):** Clean bottom navigation bar with the **4 daily essentials** (`Home`, `Vault`, `Studio`, `Connect`) + quick drawer/more button for `Schedule`, `Workspace`, and `Settings` so phone screens stay uncluttered and one-handed friendly!
- **Visual Theme:** Deep graphite `#0B0E14` + surface glass `#141923` + electric blue `#3B82F6` + glowing violet `#8B5CF6` accents (matching the uploaded DOCVERSE logo), with an equally crisp **Clean Light Mode**.

---

## 9. Development Roadmap (Phases 1 → 9)

| Phase | Milestone | Key Deliverables |
| :--- | :--- | :--- |
| **Phase 1** | **Foundation, Branding & App Lock** | Flutter workspace (Android/iOS/Win), cropped Logo/Favicon integration, Graphite Dark + Light theme, Guest onboarding, Recovery Key setup, AES-256-GCM key vault, Lock-on-exit + Biometrics, built-in **Share DOCVERSE (APK/Link)** card. |
| **Phase 2** | **Private Vault & PDF Reader** | Encrypted file import, folders/nested folders, tags, FTS5 search, duplicate SHA-256 detector, recycle bin/restore, smooth PDF Reader (zoom, last page, dark reading mode, bookmarks, text copy). |
| **Phase 3** | **DOCVERSE Studio** | Multi-image/Camera/Text→PDF converter, PDF→PNG/JPG, Low/Med/High Compressor with before/after preview, QPDF Merge/Split/Rotate/Reorder/Delete, Signature/Highlight/Watermark, Camera Edge Scanner (+ optional offline OCR toggle), Per-PDF password lock. |
| **Phase 4** | **Connect – Internet (5-Min ID + QR)** | Go backend + Docker (Postgres/Redis/MinIO), 5-min single-use IDs + QR, Receiver Accept/Reject prompt, WebRTC P2P + Encrypted Relay fallback, multi-file progress & SHA-256 verification. |
| **Phase 5** | **Connect Nearby (Offline) & Schedule** | Universal Local Wi-Fi HTTP+mDNS adapter (Android/iOS/Win) + Android Bluetooth RFCOMM / iOS Multipeer adapters, Scheduled sender reminders, Nearby auto-queue, Time-locked encrypted delivery & honest status states. |
| **Phase 6** | **Backup & Selective Sync** | `.pdfvault` encrypted backup export/restore (local/pendrive/optional cloud), verification checksums, opt-in folder sync with conflict detection & device management. |
| **Phase 7** | **Workspace & Collaboration** | Optional registered accounts, shared folders, Viewer/Editor roles, comments, version history, revoke access. |
| **Phase 8** | **Automation & Private Insights** | Deterministic workflow rules (auto-naming, auto-folder on import/receive, backup & expiry reminders) + local storage/activity analytics dashboard (**Zero AI**). |
| **Phase 9** | **Security Audit & Public Release** | Penetration/edge-case tests (expired/reused IDs, low storage, crash recovery, real multi-device BT/Wi-Fi tests), signed universal Android APK, Windows installer, iOS cloud CI build. |

---

## 10. First-Release (v1.0) Acceptance Criteria

- [ ] App opens directly into **Guest Mode** with zero forced sign-in, zero ads, and zero paid locks.
- [ ] Exiting or switching apps locks the Vault per the configured timer (`Immediate` default) and hides preview thumbnails.
- [ ] Imported PDFs are stored encrypted (`AES-256-GCM`) inside private app storage; unencrypted copies are never left behind.
- [ ] Recovery Key successfully restores vault access after simulated app reset / forgotten PIN.
- [ ] Studio produces valid compressed, merged, split, and password-protected PDFs without corrupting originals.
- [ ] 5-minute Connect ID expires strictly at `05:00`, rejects unauthorized/reused IDs, requires explicit receiver **Accept**, and transfers multiple files with matching SHA-256 hashes.
- [ ] Offline Nearby transfers work cleanly without internet across supported adapters (with clear connection label).
- [ ] **Share DOCVERSE** lets any Android user send the working offline `.apk` directly to a friend.
- [ ] Zero decorative dead buttons across all 7 sections.

---

## Technical Decisions to Confirm Before Phase 1 Coding

1. **Where to save the project on your PC:** Do you want the new `DOCVERSE` folder at **`D:\Projects\DOCVERSE`** (next to your other projects) or in the default scratch folder?
2. **Offline OCR in Scanner:** Should we include **100% offline text recognition (OCR)** in the Camera Scanner (pure text extraction to search scanned PDFs, **no AI assistant/chat**), or skip OCR too?
3. **Mobile App Layout Simplicity:** On mobile phones, putting **4 core tabs** on the bottom bar (`Home`, `Vault`, `Studio`, `Connect`) + a clean **"More"** menu for `Schedule`, `Workspace`, and `Settings` keeps the screen spacious and easy for anyone to use—while Desktop shows all 7 in the left sidebar. Sound good?
4. **Toolchain Setup Next:** Since **Go** and **Java** are already on your PC, we will need to install **Flutter SDK** before building Phase 1 (and **Docker** later in Phase 4). Ready for beginner step-by-step Flutter install instructions + creating the Phase 1 skeleton next?
