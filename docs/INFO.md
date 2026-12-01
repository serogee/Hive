# Hive Technology and Architecture 

A concise reference covering Hive's project layout, system architecture, feature implementations across the codebase.

---

## 1. Relevant Project Structure

Hive is a 5-module Kotlin Gradle project sharing one quiz and room engine across Android (local hotspot) and Google Cloud Run (online):

```text
Hive/
├── shared/
│   ├── core/                       # Pure Kotlin models, rules, grading & API contracts
│   │   ├── api/                    # DTOs, RoomEvent, JoinLink (hive://join validator), HiveJson
│   │   ├── editor/                 # StackDraft & StackValidation
│   │   ├── engine/                 # Grading, AnswerMatcher, Timing/SpeedBonus, SessionOrder, Leaderboard, RoomProgression
│   │   ├── model/                  # Stack, Question, Answer, Room, BeeAvatar, Ids
│   │   ├── review/                 # Review (Quiz & Flashcard offline engine)
│   │   ├── sync/                   # StackSync (versioned conflict rules)
│   │   └── transfer/               # CsvStackImport, HiveStackFile (JSON), AiFormattingPrompt
│   └── host/                       # Shared Ktor server logic (used by BOTH phone & Cloud Run)
│       ├── RoomService.kt          # Core room state machine, per-room locks, timers, idempotency
│       ├── RoomRoutes.kt           # /v1/rooms HTTP + WebSocket (/events) routes
│       ├── RoomEventHub.kt         # Per-room MutableSharedFlow live broadcaster
│       ├── RoomStore.kt            # Persistence interface (+ InMemoryRoomStore)
│       └── AccountVerifier.kt      # Auth interface & Tokens (SHA-256 participant tokens)
│
├── client/                         # Native Android app (Jetpack Compose + Material 3)
│   ├── AndroidManifest.xml         # Permissions (INTERNET, FOREGROUND_SERVICE, optional CAMERA, etc.)
│   ├── localhost/                  # Local phone hosting
│   │   ├── HostingService.kt       # Foreground service (CONNECTED_DEVICE) keeping server alive
│   │   ├── LocalHost.kt            # Embedded Ktor CIO server on port 8090 + IPv4 lookup
│   │   └── NearbyRooms.kt          # Android NsdManager (DNS-SD _hive._tcp) LAN discovery
│   ├── audio/                      # HiveAudio (SoundPool SFX + GaplessLoopPlayer AudioTrack BGM)
│   ├── data/
│   │   ├── local/                  # HiveDatabase (Room SQLite), LocalRooms, SyncDao
│   │   ├── remote/                 # HiveApi (Ktor OkHttp HTTP + WebSocket client)
│   │   ├── rooms/                  # RoomRepository, RoomFinder, StaleRooms
│   │   ├── stacks/                 # StackRepository (CRUD + Room persistence)
│   │   ├── review/                 # ReviewRepository (saves/resumes offline reviews)
│   │   ├── auth/                   # AuthRepository, GoogleIdTokens (Credential Manager), SupabaseAuth
│   │   ├── sync/                   # SyncEngine, RoomSyncLocal, ApiSyncRemote, ProfileSync
│   │   ├── server/                 # ServerMonitor, OnlineGate (connectivity status)
│   │   └── updates/                # UpdateChecker, GitHubReleaseSource, AndroidApkDownloadBackend
│   └── ui/
│       ├── home/                   # HomeScreen (code input, QR button, recent stacks)
│       ├── stacks/                 # MyStacksScreen, StackEditorScreen/VM, ImportScreen, StackDetailsScreen
│       ├── review/                 # ReviewScreen, ReviewSetupSheet
│       ├── rooms/                  # HostSetupScreen, LobbyScreen, LobbyViewModel, QuizRoomScreen, QrCode, ScanScreen
│       └── accounts/               # AccountsScreen, SettingsScreen, UpdatesSection, SyncDialogs
│
├── server/                         # Online Google Cloud Run backend (Ktor CIO + PostgreSQL)
│   ├── Application.kt / Main.kt    # Wires Ktor server, Postgres/Caching store, Supabase JWT & Sync
│   ├── postgres/                   # PostgresRoomStore, CachingRoomStore (write-through cache), HikariCP
│   ├── supabase/                   # SupabaseAccounts (Nimbus JOSE JWT via JWKS)
│   ├── sync/                       # SyncRoutes, SyncService, JdbcSyncStore
│   ├── AccountDeletion.kt          # Purges Postgres rows + clears CachingRoomStore
│   └── resources/migrations/       # V1–V8 SQL schema migrations
│
└── evaluation/                     # Automated benchmark & accuracy test harness (`.\run eval all`)
    ├── main/                       # NetworkTrials (R1–R4), ConnectionDrop (firewall drop), BrowserSignIn
    └── test/                       # ImportAccuracyTest, ScoringAccuracyTest, RecordingAccuracyTest
```

---

## 2. System Architecture

Hive uses a **hybrid offline-first Client–Server architecture** built around a **shared Kotlin core** and **ports-and-adapters (swappable storage/auth)** design, allowing the **exact same server engine** to run either embedded inside an Android phone (over a Wi-Fi hotspot) or in the cloud (Google Cloud Run).

```text
                    ┌──────────────────────────────────────────┐
                    │       :shared:core (Pure Kotlin)         │
                    │  Models • Grading • Shuffling • API DTOs │
                    └────────────────────┬─────────────────────┘
                                         │
              ┌──────────────────────────┴──────────────────────────┐
              ▼                                                     ▼
┌──────────────────────────────────────┐       ┌──────────────────────────────────────┐
│    :shared:host (Shared Ktor Engine) │       │     :client (Android Compose App)    │
│  RoomService • RoomRoutes • EventHub │◄──────┤  UI/ViewModels • Repositories • Room │
│  Interfaces: RoomStore, AccountAuth  │       │  Offline Self-Review & SyncEngine    │
└──────────┬──────────────┬────────────┘       └──────────────────┬───────────────────┘
           │              │                                       │
   Embedded on Phone   Online on Cloud Run                 Connects via HTTP + WS
           │              │                                       │
           ▼              ▼                                       ▼
┌───────────────────┐  ┌─────────────────────────────┐   Same /v1/rooms API & WS
│ LocalHost (8090)  │  │ :server (Cloud Run Ktor)    │   • Local:  http://<LAN-IP>:8090
│ HostingService    │  │ CachingRoomStore (in-mem)   │   • Online: https://<cloud-run>
│ LocalRoomStore    │  │   └─► PostgresRoomStore     │
│ (Room SQLite)     │  │ SupabaseAccounts (JWKS JWT) │
└───────────────────┘  └─────────────────────────────┘
```

### Architectural Layers

* **Shared Core & Host (`:shared:core`, `:shared:host`):**
  * Eliminates duplicated business logic across platforms (replacing an earlier separate C# ASP.NET Core backend plan).
  * `RoomService` acts as a pure room state machine with per-room `Mutex` locks (`withRoomLock`) and coroutine question/deadline timers—independent of HTTP or SQL details.
* **Android Client (`:client`) — Offline-First MVVM + UDF:**
  * **UI (Jetpack Compose + Material 3):** Screens observe immutable `StateFlow` state and emit user events upward.
  * **ViewModels:** Coordinate actions, countdown timers, WebSocket reconnect loops, and sound cues.
  * **Repositories & Local DB:** `Room` (SQLite) + `DataStore` serve as the local source of truth; `SyncEngine` syncs changes in the background when online.
  * **Manual DI:** [`AppContainer`](../client/src/main/kotlin/io/github/serogee/hive/HiveApplication.kt) instantiates and wires singletons once at app startup.
* **Server / Hosting — Ports-and-Adapters ([`Backend`](../server/src/main/kotlin/io/github/serogee/hive/server/Application.kt)):**
  * **Swappable `RoomStore`:** `LocalRoomStore` (Android Room SQLite) on phone hotspots; `CachingRoomStore` wrapping `PostgresRoomStore` (Supabase PostgreSQL via HikariCP) on Cloud Run; `SqliteRoomStore` / `InMemoryRoomStore` for demo/tests.
  * **Swappable `AccountVerifier`:** `null` (guest-only hosting) on phone hotspots; `SupabaseAccounts` (Nimbus JOSE JWT via JWKS) on Cloud Run.
* **Communication — Hybrid REST + WebSocket:**
  * **WebSocket (`/v1/rooms/{id}/events`):** Lightweight push notifications (`RoomEvent`) via `RoomEventHub` (`MutableSharedFlow`)—avoids polling.
  * **HTTP REST:** Authoritative state snapshots (`GET /state`) and idempotent mutations (`POST /commands`, `POST /answers`). Reconnecting always fetches a fresh snapshot to repair missed events.

---

## 3. Features: Codebase Locations & Implementation

### 3.1 Stack Creation, Validation & CSV/JSON Import (Objective 1)
* **Where:**
  * Models & validation: [`Stack.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/model/Stack.kt), [`StackDraft.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/editor/StackDraft.kt)
  * Importers & prompt template: [`CsvStackImport.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/transfer/CsvStackImport.kt), [`HiveStackFile.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/transfer/HiveStackFile.kt), [`AiFormattingPrompt.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/transfer/AiFormattingPrompt.kt)
  * Persistence & UI: [`StackRepository.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/stacks/StackRepository.kt), [`HiveDatabase.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/local/HiveDatabase.kt), [`StackEditorScreen.kt`](../client/src/main/kotlin/io/github/serogee/hive/ui/stacks/StackEditorScreen.kt), [`ImportScreen.kt`](../client/src/main/kotlin/io/github/serogee/hive/ui/stacks/ImportScreen.kt)
* **How it works:**
  * Supports three sealed question formats: `MultipleChoice`, `TrueFalse`, and `Identification` (with configurable `AnswerMatching` rules: case sensitivity, ignore symbols, typo tolerance).
  * `StackValidation.validate()` enforces non-empty titles, prompts, choices, and valid answers before allowing review or hosting.
  * Imported CSV/JSON stacks and manual edits persist directly to **Room (SQLite)** for full offline use.

### 3.2 Local Hotspot Hosting & LAN Discovery (Objective 2)
* **Where:**
  * Embedded server & foreground service: [`LocalHost.kt`](../client/src/main/kotlin/io/github/serogee/hive/localhost/LocalHost.kt), [`HostingService.kt`](../client/src/main/kotlin/io/github/serogee/hive/localhost/HostingService.kt)
  * LAN discovery & storage: [`NearbyRooms.kt`](../client/src/main/kotlin/io/github/serogee/hive/localhost/NearbyRooms.kt), [`LocalRooms.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/local/LocalRooms.kt)
  * Shared routes & service: [`RoomRoutes.kt`](../shared/host/src/main/kotlin/io/github/serogee/hive/host/RoomRoutes.kt), [`RoomService.kt`](../shared/host/src/main/kotlin/io/github/serogee/hive/host/RoomService.kt)
* **How it works:**
  * Choosing *"On this phone"* starts `HostingService` (`START_STICKY`, `FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE` + persistent notification) so Android keeps the server alive when the screen locks or the Host switches apps.
  * `LocalHost` runs an embedded **Ktor CIO** server on `0.0.0.0:8090` mounting the shared `/v1/rooms` routes (`requireAccountToHost = false`, `accountsSupported = false`).
  * `LocalHost.playerAddresses()` inspects `NetworkInterface` entries, prioritizing Wi-Fi/hotspot IPv4 interfaces (`wlan`, `ap`, `swlan`).
  * `NsdNearbyRooms` advertises `_hive._tcp` via Android `NsdManager` (DNS-SD) so Players can join by 6-character code without typing an IP, falling back to QR code or manual host IP if client isolation is active.

### 3.3 Online Cloud Run Hosting & `CachingRoomStore` (Objective 2)
* **Where:** [`Application.kt`](../server/src/main/kotlin/io/github/serogee/hive/server/Application.kt), [`PostgresRoomStore.kt`](../server/src/main/kotlin/io/github/serogee/hive/server/postgres/PostgresRoomStore.kt), [`CachingRoomStore.kt`](../server/src/main/kotlin/io/github/serogee/hive/server/postgres/CachingRoomStore.kt)
* **How it works:**
  * Runs the same `:shared:host` Ktor CIO server as a single always-on Google Cloud Run instance (`asia-southeast1`) backed by **Supabase PostgreSQL** (JDBC + **HikariCP**).
  * `CachingRoomStore` acts as a **write-through in-memory cache**: every mutation commits to PostgreSQL first (preserving restart durability), then updates an immutable `CachedRoom` snapshot in `ConcurrentHashMap`.
  * Hot-path reads (`GET /v1/rooms/{id}/state`, token checks, submissions, results) serve from memory. Ended rooms are bounded by an LRU queue (`DEFAULT_MAX_ENDED_ROOMS = 64`), and `invalidateAll()` purges cached rooms upon account deletion.

### 3.4 Discussion & Asynchronous Modes, Shuffling & Player Limits (Objective 2)
* **Where:** [`RoomProgression.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/engine/RoomProgression.kt), [`SessionOrder.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/engine/SessionOrder.kt), [`RoomRules.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/engine/RoomRules.kt), [`RoomService.kt`](../shared/host/src/main/kotlin/io/github/serogee/hive/host/RoomService.kt), [`HostSetupScreen.kt`](../client/src/main/kotlin/io/github/serogee/hive/ui/rooms/HostSetupScreen.kt), [`RoomSettingsSheet.kt`](../client/src/main/kotlin/io/github/serogee/hive/ui/rooms/RoomSettingsSheet.kt)
* **How it works:**
  * **Discussion mode:** Host controls pacing (`Start`, `NextQuestion`, `CloseQuestion`, `EndRoom`) via `POST /v1/rooms/{id}/commands`.
  * **Asynchronous mode:** Host opens/ends the room while each Player advances their own `AttemptRecord` via `POST /v1/rooms/{id}/attempt`.
  * **Deterministic shuffling (`SessionOrder`):** FNV-1a seed + SplitMix64 Fisher-Yates permutation derived from room/participant IDs so reconnects and restarts always preserve each Player's exact question and choice order.
  * **Player limits (2–500):** Per-room `Mutex` locks (`withRoomLock`) serialize concurrent joins and reject excess participants with `FORBIDDEN`.

### 3.5 Real-Time Events, Idempotent Answers & Reconnect Recovery (Objective 2)
* **Where:** [`RoomEventHub.kt`](../shared/host/src/main/kotlin/io/github/serogee/hive/host/RoomEventHub.kt), [`RoomRoutes.kt`](../shared/host/src/main/kotlin/io/github/serogee/hive/host/RoomRoutes.kt), [`RoomService.kt`](../shared/host/src/main/kotlin/io/github/serogee/hive/host/RoomService.kt), [`Tokens.kt`](../shared/host/src/main/kotlin/io/github/serogee/hive/host/Tokens.kt), [`LobbyViewModel.kt`](../client/src/main/kotlin/io/github/serogee/hive/ui/rooms/LobbyViewModel.kt), [`HiveApi.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/remote/HiveApi.kt)
* **How it works:**
  * `RoomEventHub` broadcasts compact JSON `RoomEvent` updates over WebSocket; receiving `QuestionOpened` triggers `GET /v1/rooms/{id}/state`.
  * **Idempotency:** `LobbyViewModel.submit()` generates a UUID `idempotencyKey` stored in `PendingAnswer` across retries. `RoomService.submitAnswer()` checks `store.findSubmissionByKey(...)` first—same-key retries return the original `AnswerReceipt` without double-scoring, while new-key duplicates return HTTP `409 ANSWER_ALREADY_RECORDED`.
  * **Reconnect recovery:** On WebSocket failure, `LobbyViewModel.follow()` enters `Connection.RECONNECTING`, retries with exponential backoff (starting at `1_000 ms`), re-authenticates using the saved participant token (hashed with SHA-256 on the server), and fetches a fresh room snapshot.

### 3.6 QR Code Generation, Offline Scanning & Link Security (Objective 2)
* **Where:** [`JoinLink.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/api/JoinLink.kt), [`QrCode.kt`](../client/src/main/kotlin/io/github/serogee/hive/ui/rooms/QrCode.kt), [`ScanScreen.kt`](../client/src/main/kotlin/io/github/serogee/hive/ui/rooms/ScanScreen.kt)
* **How it works:**
  * **Generation:** `ZXing Core` (`QRCodeWriter`) encodes `hive://join?code=XXXXXX` (plus `&host=<private-ip>:8090` for local sessions) onto a Compose `Canvas`, with a full-screen dialog using `FLAG_KEEP_SCREEN_ON`.
  * **Offline scanning:** `CameraX` (`ProcessCameraProvider` + `ImageAnalysis`) streams frames to **bundled ML Kit** (`BarcodeScanning`) to decode QR codes fully on-device without internet.
  * **Validation & fallback:** `JoinLink.parse()` accepts only `hive://join` with valid 6-character codes and **RFC 1918 private IPv4** hosts (`10.x`, `172.16–31.x`, `192.168.x`), blocking untrusted redirects. `CAMERA` is optional (`android:required="false"`) with a denial screen offering retry, app settings, and manual code entry.

### 3.7 Offline Self-Review & Shared Grading Engine (Objective 3)
* **Where:** [`Grading.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/engine/Grading.kt), [`AnswerMatcher.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/engine/AnswerMatcher.kt), [`Timing.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/engine/Timing.kt), [`Review.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/review/Review.kt), [`ReviewRepository.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/review/ReviewRepository.kt), [`ReviewScreen.kt`](../client/src/main/kotlin/io/github/serogee/hive/ui/review/ReviewScreen.kt)
* **How it works:**
  * Offline self-review and live rooms share the exact same `Grading.isCorrect()` and `AnswerMatcher.matches()` rules (Unicode NFD accent stripping, case folding, optional symbol ignoring, and Damerau-Levenshtein typo tolerance with strict digit matching).
  * Timed questions award `SpeedBonus` in tenths of a point: `points * 0.5 * (timeLeft / timeLimit)`.
  * `ReviewAttempt` persists questions, order, position, answers, and outcomes into Room JSON so paused Quiz or Flashcard sessions resume across restarts with zero network calls.

### 3.8 Google Sign-In, Offline-First Sync & Conflict Resolution (Objectives 1 & 3)
* **Where:**
  * Client auth: [`AuthRepository.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/auth/AuthRepository.kt), [`GoogleIdTokens.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/auth/GoogleIdTokens.kt), [`SupabaseAuth.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/auth/SupabaseAuth.kt)
  * Server JWT & deletion: [`SupabaseAccounts.kt`](../server/src/main/kotlin/io/github/serogee/hive/server/supabase/SupabaseAccounts.kt), [`AccountDeletion.kt`](../server/src/main/kotlin/io/github/serogee/hive/server/AccountDeletion.kt)
  * Sync & conflicts: [`StackSync.kt`](../shared/core/src/main/kotlin/io/github/serogee/hive/core/sync/StackSync.kt), [`SyncEngine.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/sync/SyncEngine.kt), [`RoomSyncLocal.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/sync/RoomSyncLocal.kt), [`SyncService.kt`](../server/src/main/kotlin/io/github/serogee/hive/server/sync/SyncService.kt)
* **How it works:**
  * **Authentication:** Android Credential Manager requests a Google ID token using a SHA-256 hashed nonce while Supabase receives the raw nonce. Cloud Run verifies JWTs (`ES256`/`RS256`) against Supabase JWKS via **Nimbus JOSE JWT** without exposing the Supabase secret key to the client.
  * **Offline-first sync:** `SyncEngine` observes Room's `pendingCount` (debounced) and `ServerMonitor`'s `ServerState.ONLINE` stream. Offline edits queue in Room and auto-upload when connectivity returns; unreachable servers never clear the user's session.
  * **Conflict resolution:** Optimistic version check (`baseVersion == current.version` in `StackSync.decide()`). First upload wins; conflicting edits trigger `PushOutcome.CONFLICT` and `RoomSyncLocal.saveAsCopy()` saves the local copy as a new stack labeled `"(from this phone)"` so no work is lost.

### 3.9 In-App Update Check & Audio Controls
* **Where:** [`UpdateChecker.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/updates/UpdateChecker.kt), [`GitHubReleaseSource.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/updates/GitHubReleaseSource.kt), [`AndroidApkDownloadBackend.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/updates/AndroidApkDownloadBackend.kt), [`HiveAudio.kt`](../client/src/main/kotlin/io/github/serogee/hive/audio/HiveAudio.kt), [`GaplessLoopPlayer.kt`](../client/src/main/kotlin/io/github/serogee/hive/audio/GaplessLoopPlayer.kt)
* **How it works:**
  * **Updates:** Manual check queries GitHub Releases, downloads via Android `DownloadManager` into app-private storage, and verifies package identity & APK signing keys (`checkApkIdentity`) before launching Android's installer (`REQUEST_INSTALL_PACKAGES`).
  * **Audio:** Independent BGM and SFX toggles stored in DataStore (`AppPreferences`). Uses `SoundPool` for low-latency SFX and `GaplessLoopPlayer` (`AudioTrack` streaming decoded OGG PCM) for gapless looping BGM, respecting `ProcessLifecycleOwner`, AudioFocus, and TalkBack.

---

## 4. Mobile Computing Concepts & Evaluation Summary

Per **Section III (Technical Design)** and **Section IV (Application Testing)** of the project documentation:

| Mobile Computing Concept | How Hive Implements It | Key Files | Verified Test Results |
| :--- | :--- | :--- | :--- |
| **1. Basic Data Communication** | Separates lightweight push events over **WebSocket (RFC 6455)** from authoritative **HTTP POST/GET** state & command transfers. Answer submissions carry application-level **idempotency keys + receipts** so packet-loss retries never double-score. | [`RoomRoutes.kt`](../shared/host/src/main/kotlin/io/github/serogee/hive/host/RoomRoutes.kt), [`RoomEventHub.kt`](../shared/host/src/main/kotlin/io/github/serogee/hive/host/RoomEventHub.kt), [`RoomService.kt`](../shared/host/src/main/kotlin/io/github/serogee/hive/host/RoomService.kt), [`LobbyViewModel.kt`](../client/src/main/kotlin/io/github/serogee/hive/ui/rooms/LobbyViewModel.kt) | **T6 (R3):** 100/100 recorded accurately across localhost, phone host, and Cloud Run; 20/20 same-key resends returned original receipt; 5/5 new-key duplicates refused with HTTP `409`. |
| **2. Wi-Fi (Local Hotspot Networking)** | Host phone creates an **IEEE 802.11** portable Wi-Fi hotspot (WPA2/WPA3) in a **star topology**. Nearby student phones connect directly to the Host's private IPv4 address on **port 8090** (`LocalHost` + `HostingService`) with zero internet required. | [`LocalHost.kt`](../client/src/main/kotlin/io/github/serogee/hive/localhost/LocalHost.kt), [`HostingService.kt`](../client/src/main/kotlin/io/github/serogee/hive/localhost/HostingService.kt), [`NearbyRooms.kt`](../client/src/main/kotlin/io/github/serogee/hive/localhost/NearbyRooms.kt) | **T4 (R1) Phone:** 10/10 joins, median **27 ms**.<br>**T5 (R2) Phone:** 100/100 updates <1s, median **59 ms**.<br>**T7 (R4) Phone:** 10/10 reconnects, median **51 ms**. |
| **3. Cellular Communication & Online Connectivity** | Remote devices connect over **4G/5G cellular** or external Wi-Fi to **Google Cloud Run** (`asia-southeast1`) over **HTTPS & WSS**. Mitigates WAN latency and dropouts via `CachingRoomStore`, automatic WebSocket recovery, and offline-first Room persistence with queued background sync. | [`CachingRoomStore.kt`](../server/src/main/kotlin/io/github/serogee/hive/server/postgres/CachingRoomStore.kt), [`SyncEngine.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/sync/SyncEngine.kt), [`HiveDatabase.kt`](../client/src/main/kotlin/io/github/serogee/hive/data/local/HiveDatabase.kt) | **T5 (R2) Cloud Run:** 10/100 (1,131 ms FAIL) -> **100/100 (299 ms PASS)** after adding `CachingRoomStore` (PR #54).<br>**T7 (R4) Cloud Run:** 10/10 reconnects after 2s drop, median **397 ms**.<br>**T8:** 100% offline data retained; auto-uploaded within 30s. |

### Permissions, Security & Scope Boundaries
* **Permissions ([`AndroidManifest.xml`](../client/src/main/AndroidManifest.xml)):**
  * *Networking:* `INTERNET`, `ACCESS_NETWORK_STATE`, `CHANGE_WIFI_STATE`.
  * *Foreground hosting:* `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`.
  * *Optional:* `CAMERA` (`android:required="false"`, requested only on Scan QR with manual fallback — **T9**) and `REQUEST_INSTALL_PACKAGES` (only when installing a verified Settings update).
* **Data Protection:** `JoinLink` restricts QR redirects to `hive://join` + private IPv4 addresses; online traffic uses HTTPS/WSS + JWKS-verified JWTs; participant tokens are stored only as SHA-256 hashes; account deletion purges Postgres rows and invalidates `CachingRoomStore`.
* **Known Limitations:** Phone hotspots typically cap around ~10 devices and admit guests only; text-only questions (no images/video); offline edit conflicts create a duplicate `"(from this phone)"` stack instead of a manual merge UI; automated network trials simulated 5 concurrent Players from a Windows 11 laptop rather than 5 separate physical phones.
