# Technology Stack Decision Update (Phase 1)

During Windows toolchain verification, **Smart App Control** on Windows 11 blocked unsigned downloaded `dart.exe` binaries from running. To preserve maximum laptop security (`Smart App Control = On`) while building immediately:

- **Primary Mobile App:** Native Android (**Kotlin + Jetpack Compose + Material 3 + AndroidX Biometric + AES-256-GCM**) at `apps/docverse_android/`.
- **Backend & Future Desktop Services:** **Go 1.27** (`backend/`) + PostgreSQL / Redis / MinIO.
- **Core Architecture Unchanged:** 100% Free, Ad-Free, Zero AI, Guest-Mode Offline-First Vault, AES-256-GCM Encryption + Recovery Key, Lock-on-Exit, and Offline APK Sharing.
