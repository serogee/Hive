<h1 align="center">
  <img src=".github/assets/hive-header.svg" alt="Hive" width="230" height="80" />
</h1>

<p align="center">
  <a href="#development">
    <img src="https://img.shields.io/badge/Kotlin-7F52FF?style=for-the-badge&amp;logo=kotlin&amp;logoColor=white" alt="Kotlin" />
    <img src="https://img.shields.io/badge/Jetpack_Compose-4285F4?style=for-the-badge&amp;logo=jetpackcompose&amp;logoColor=white" alt="Jetpack Compose" />
    <img src="https://img.shields.io/badge/Material_3-757575?style=for-the-badge&amp;logo=materialdesign&amp;logoColor=white" alt="Material 3" />
    <img src="https://img.shields.io/badge/Ktor-087CFA?style=for-the-badge&amp;logo=ktor&amp;logoColor=white" alt="Ktor" />
    <img src="https://img.shields.io/badge/Android_8.0%2B-3DDC84?style=for-the-badge&amp;logo=android&amp;logoColor=20251C" alt="Android 8.0 and later" />
    <img src="https://img.shields.io/badge/Gradle-02303A?style=for-the-badge&amp;logo=gradle&amp;logoColor=white" alt="Gradle" />
  </a>
</p>

> [!WARNING]
> Yahallow! Hive is still in active development and may contain bugs. Check [known issues](https://github.com/serogee/Hive/issues), and [open an issue](https://github.com/serogee/Hive/issues/new) if anything breaks or feels off. Haven't defined a contribution convention yet, but feel free to do so!

Hive is an offline-first Android app for creating question stacks, reviewing them solo, and hosting multiplayer quizzes over a local network or an online server.

**[Download the latest release](https://github.com/serogee/Hive/releases/latest)** · [Release notes](releases) · [Evaluation benchmarks](evaluation/README.md)

This README describes the current source. Check each release's notes for the features included in its APK.

## 📑 Contents

- [🚀 1. Quick start](#quick-start)
- [📱 2. Demo](#demo)
- [✨ 3. Features](#features)
- [🔒 4. Privacy](#privacy)
- [🛠️ 5. Development](#development)
- [📜 6. License](#license)
- [💬 7. Contact and support](#contact-and-support)

<a id="quick-start"></a>

## 🚀 1. Quick start

1. Download and install the APK from [GitHub Releases](https://github.com/serogee/Hive/releases).
2. Open Hive and tap **Use Hive without an account**, or sign in with Google to sync stacks and host online sessions.
3. Tap **Create Stack** (or **Import File** in **Stacks**) to build a set of questions, then tap **Review** to practice on your own.
4. Tap **Host Quiz** to run a live session on your phone over Wi-Fi or hotspot, or on the online server. Players join by entering the 6-character room code or scanning the lobby QR code.

Hive requires Android 8.0 (API 26) or later. Creating stacks, solo review, hosting on a phone, and joining nearby phones work without an account or internet access. Camera access is optional and used only for scanning lobby QR codes.

<a id="demo"></a>

## 📱 2. Demo

|                                             Home                                              |                                              My Stacks                                               |                                               Quiz Review                                                |                                             Host Lobby                                             |
| :-------------------------------------------------------------------------------------------: | :--------------------------------------------------------------------------------------------------: | :------------------------------------------------------------------------------------------------------: | :------------------------------------------------------------------------------------------------: |
|         <img src=".github/assets/demo-home.jpg" alt="Hive Home screen" width="200" />         |         <img src=".github/assets/demo-stacks.jpg" alt="Hive My Stacks screen" width="200" />         |          <img src=".github/assets/demo-review.png" alt="Hive Quiz Review screen" width="200" />          |        <img src=".github/assets/demo-lobby.jpg" alt="Hive Host Lobby screen" width="200" />        |
| Join by code or QR, toggle local host address, create or host stacks, and browse recent sets. | Create stacks, import files, search or filter your library, and jump straight into Host or Practice. | Solo practice with progress indicators, multiple-choice cards, pause/abandon controls, and audio toggle. | Live room code, scannable QR code, local hotspot/LAN address fallback, and connected players list. |

<a id="features"></a>

## ✨ 3. Features

### Question stacks and import/export

- Create and edit stacks locally in Room storage with three question types: Multiple Choice, True/False, and Identification (with configurable case, symbol, and typo matching rules).
- Import stacks from CSV or JSON files, export stacks as JSON, or use Hive's built-in reusable prompt format to prepare importable stacks from study notes.
- Search, filter, and browse recent stacks from Home and My Stacks.

### Solo review

- Practice any stack offline in **Quiz Review** or **Flashcard Review**.
- Pause and resume sessions in progress, toggle background music, and review finished attempt history.

### Offline and local-network hosting

- Host a multiplayer quiz directly on your phone using an embedded Ktor server — no internet connection or central server required.
- Share a 6-character room code, a scannable `hive://join` QR code, or a local IP address (`host:8090`) over Wi-Fi or a mobile hotspot.
- Runs as a foreground service while active and stops automatically when the quiz ends.

### Online multiplayer and cloud sync

- Host and join **Discussion** (host-paced) and **Asynchronous** (self-paced with deadline) quiz sessions over WebSockets with automatic reconnection.
- Sign in with Google to sync stacks, finished reviews, local quiz results, and online session history across devices.
- Offline changes queue automatically and sync when the server is reachable again. Conflicting edits on two devices preserve the first-arriving copy and save the other as a separate stack with `(from this phone)` appended.

### In-app updates

- Check for new releases from **Account > Settings > Check for updates**.
- Reads public GitHub Releases (`serogee/Hive`, or `hive.updatesRepo` if customized), downloads only `hive-<version>.apk`, and verifies package name, version code, and signing key before opening Android's installer.

<a id="privacy"></a>

## 🔒 4. Privacy

- **Offline-first with no ads or analytics.** Guests keep all stacks, reviews, and local session results strictly on their phone.
- **Optional account sync.** When signed in with Google, your stacks, finished reviews, local quiz results, and online sessions sync with the configured Hive server (Supabase Auth + Postgres).
- **Clear account controls.** First sign-in on a phone with existing stacks asks once whether to upload them or keep them local. **Log Out** asks whether to keep synced stacks on the phone. **Reset Data** lets you clear this phone only or delete synced server data as well. **Unsync and delete account** removes the account from Supabase Auth and deletes server-side records.
- **Updates are requested by you.** Update checks and APK downloads contact GitHub directly without sending personal data or diagnostics.
- **No cloud upload for local hosting.** Quizzes hosted on a phone stay on the local Wi-Fi or hotspot network.

### Permissions

| Permission                                                     | Purpose                                                                                                                                 |
| -------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------- |
| `INTERNET` and `ACCESS_NETWORK_STATE`                          | Connect to the online server, join or host local-network sessions, sign in with Google, and check GitHub Releases for updates.          |
| `CHANGE_WIFI_STATE`                                            | Support local-network discovery and hosting on the device.                                                                              |
| `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Keep the embedded quiz server running reliably while your phone hosts a local session.                                                  |
| `POST_NOTIFICATIONS`                                           | Show the active hosting notification while a local session is running.                                                                  |
| `CAMERA` (optional)                                            | Scan lobby QR codes offline using CameraX and bundled ML Kit barcode scanning. Phones without a camera can type the room code manually. |
| `REQUEST_INSTALL_PACKAGES`                                     | Open Android's package installer for a release APK you downloaded in Settings. Android still requires confirmation.                     |

<a id="development"></a>

## 🛠️ 5. Development

### Repository layout

| Directory      | Contents                                                                                                   |
| -------------- | ---------------------------------------------------------------------------------------------------------- |
| `client/`      | Android app: Jetpack Compose screens, ViewModels, Room database, DataStore, Ktor client, and embedded host |
| `server/`      | Standalone Ktor server for local demos (SQLite) or production (Supabase Auth + Postgres)                   |
| `shared/core/` | Plain Kotlin models, API contracts, and quiz rules with no Android or Ktor dependency                      |
| `shared/host/` | Reusable room service and Ktor room handlers shared by the server and the embedded phone host              |
| `evaluation/`  | Automated reliability and performance benchmark runner (`R1`–`R5`, `P1`–`P3`)                              |
| `scripts/`     | PowerShell helper scripts invoked through `.\run`                                                          |

### Requirements

- Git and Android Studio, or the Android command-line tools.
- JDK 17 or later (set `JAVA_HOME` when building from the command line).
- Android SDK Platform 37 (set `sdk.dir` in `local.properties` or open the project in Android Studio to generate it).
- The included Gradle wrapper. A separate Gradle installation is not required.
- Optional, for Docker, Cloud Run, and GitHub releases: Docker Desktop, [Google Cloud CLI (`gcloud`)](https://cloud.google.com/sdk/docs/install), and [GitHub CLI (`gh`)](https://cli.github.com).

Dependency versions are managed in [gradle/libs.versions.toml](gradle/libs.versions.toml).

### Build and run locally

Clone the repository and build the debug APK:

```powershell
git clone https://github.com/serogee/Hive.git
cd Hive
.\gradlew.bat :client:assembleDebug
```

On Windows, run `.\run` in the repository root to list helper commands, or double-click `run.cmd` for an interactive menu (the same commands are available in VS Code under **Terminal > Run Task**):

- `.\run app build` — runs JVM tests, builds the debug APK, and prints its path.
- `.\run app dev [server URL]` — builds, installs, and launches the debug app on a connected phone or emulator.
- `.\run server dev [--reset]` — starts the local demo server on port `8080` (`--reset` wipes and re-seeds `server/data/hive-demo.db`).
- `.\run server docker [--down | --reset]` — builds the server Docker image and runs it alongside local Postgres via `compose.yaml`. Copy `.env.example` to `.env` to change the port or local database password.
- `.\run server run` — builds and runs the server locally using `server\.env` (copy `server\.env.example` first).
- `.\run app release --setup-key` — generates the release signing keystore once and writes its properties to your user `gradle.properties`.
- `.\run app release <version>` — runs tests, builds a signed APK from `main`, tags `v<version>`, and publishes a GitHub Release.
- `.\run eval all` — runs the local evaluation benchmark suite (see [evaluation/README.md](evaluation/README.md)).

### Checks and common Gradle commands

```powershell
.\gradlew.bat test                     # Run all JVM unit and integration tests
.\gradlew.bat :server:run              # Start the demo server on port 8080
.\gradlew.bat :server:resetDemo        # Reset demo seed data (stop server first)
.\gradlew.bat :client:installDebug     # Build and install debug APK on a connected device
```

On macOS or Linux, replace `.\gradlew.bat` with `bash ./gradlew`. Helper scripts in `scripts/` use PowerShell.

---

### Full production setup (Google, Supabase, Cloud Run, and Gradle)

Stacks, solo review, hosting on a phone, and joining nearby phones work without any cloud setup. To enable **Google sign-in**, **cloud sync**, **online multiplayer**, and **signed releases**, follow these steps in order.

#### Step 1: Create the release signing key and collect SHA-1 fingerprints

Google Sign-In on Android requires SHA-1 certificate fingerprints for both your debug keystore and your release keystore.

1. Generate the release signing keystore once:

    ```powershell
    .\run app release --setup-key
    ```

    This creates `%USERPROFILE%\.android\hive-release.jks`, appends the four `hive.signing.*` properties to `%USERPROFILE%\.gradle\gradle.properties`, and prints the **release SHA-1** fingerprint. Back up both the `.jks` file and your user `gradle.properties` in a private location — without the same keystore, future releases cannot update installed apps.

2. Get your **debug SHA-1** fingerprint (needed for Google Sign-In on debug builds):

    ```powershell
    .\gradlew.bat :client:signingReport
    ```

    Copy the `SHA1` value under `Variant: debug`.

#### Step 2: Configure Google Cloud and OAuth credentials

1. Create or select a project in the [Google Cloud Console](https://console.cloud.google.com).
2. Install the Google Cloud CLI, sign in, and select the project:

    ```powershell
    gcloud auth login
    gcloud config set project <PROJECT_ID>
    ```

3. Enable the required Google Cloud APIs:

    ```powershell
    gcloud services enable run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com secretmanager.googleapis.com
    ```

4. In Google Cloud Console, go to **Google Auth Platform** (or **APIs & Services > OAuth consent screen**) and configure the consent screen (External, app name `Hive`, support email, and test users if still in Testing mode).
5. Create **three OAuth 2.0 Client IDs** under **Clients / Credentials**:
    - **Web application client** (used by Credential Manager on Android and by Supabase Auth):
        - Authorized redirect URI: `https://<YOUR_SUPABASE_PROJECT_REF>.supabase.co/auth/v1/callback`
        - Save the **Web Client ID** (`...apps.googleusercontent.com`) and **Client Secret**.
    - **Android client (debug)**:
        - Package name: `io.github.serogee.hive`
        - SHA-1: your **debug SHA-1** from Step 1.
    - **Android client (release)**:
        - Package name: `io.github.serogee.hive`
        - SHA-1: your **release SHA-1** from Step 1.

#### Step 3: Configure Supabase (Auth and Postgres)

1. Create a project in [Supabase](https://supabase.com/dashboard).
2. In **Authentication > Sign In / Providers > Google**, enable Google and enter:
    - **Client IDs**: your **Web Client ID** from Step 2 (listed first).
    - **Client Secret**: your **Web Client Secret** from Step 2.
    - Turn on **Skip nonce checks** if required by your Android Credential Manager configuration, or leave default if nonce validation is configured end-to-end.
3. _(Optional, for running online evaluation benchmarks)_ In **Authentication > URL Configuration > Redirect URLs**, add `http://localhost:53682/**` so the benchmark runner's browser PKCE sign-in can redirect locally.
4. Collect these four values from Supabase:
    - **Project URL** (`https://<project-ref>.supabase.co`) — **Project Settings > Data API**.
    - **Publishable key** (`sb_publishable_...`) — **Project Settings > API Keys > Publishable key** (safe for the Android client).
    - **Secret key** (`sb_secret_...`) — **Project Settings > API Keys > Secret keys** (server-only; used by the server to delete accounts via the Supabase Admin API).
    - **Session pooler `DATABASE_URL`** — **Connect > Session pooler** (`postgresql://postgres.<ref>:<password>@aws-0-<region>.pooler.supabase.com:5432/postgres`). Percent-encode any special characters in the password.

> [!CAUTION]
> Never put the Google Client Secret, Supabase Secret key, or `DATABASE_URL` in the Android app, `gradle.properties`, or the Git repository.

#### Step 4: Deploy the server to Google Cloud Run

The production server builds from `server/Dockerfile` using `cloudbuild.yaml` and runs on Cloud Run.

1. Create a Docker repository named `hive` in Artifact Registry in your chosen region (default `asia-southeast1`):

    ```powershell
    gcloud artifacts repositories create hive --repository-format=docker --location=asia-southeast1
    ```

2. Store the three server secrets in **Secret Manager** (write each value to a temporary file with no trailing newline, create the secret, then delete the temporary file):

    ```powershell
    gcloud secrets create SUPABASE_URL --data-file=<path-to-supabase-url>
    gcloud secrets create DATABASE_URL --data-file=<path-to-database-url>
    gcloud secrets create SUPABASE_SECRET_KEY --data-file=<path-to-supabase-secret-key>
    ```

3. Grant the Cloud Run runtime service account (by default `<PROJECT_NUMBER>-compute@developer.gserviceaccount.com`) the **Secret Manager Secret Accessor** (`roles/secretmanager.secretAccessor`) role on those secrets or on the project.
4. Build and deploy the server:

    ```powershell
    .\run server deploy
    ```

    Optional flags: `--project <id>`, `--region <region>` (default `asia-southeast1`), `--service <name>` (default `hive-server`), `--repository <name>` (default `hive`), `--min-instances 0|1` (default `1`).

    The deploy script configures Cloud Run with:
    - `--max-instances=1` — Session events and room locks live in one server process; a second instance would split active rooms.
    - `--min-instances=1` — Keeps one warm instance so players never wait on cold starts (pass `--min-instances 0` to scale to zero when idle).
    - `--timeout=3600` — One-hour WebSocket lifetime (the maximum Cloud Run allows); the client reconnects automatically if closed.
    - `--no-cpu-throttling` — Keeps question timers and session deadlines running between HTTP requests.
    - `HIVE_MODE=production` and `--set-secrets` for `SUPABASE_URL`, `DATABASE_URL`, and `SUPABASE_SECRET_KEY`.
    - A startup probe on `/v1/health` so traffic routes only after database migrations and startup finish.

    When finished, the script prints the Cloud Run service URL (for example `https://hive-server-xxxx.a.run.app`). Save it for Step 5.

**Notes on server database and local production runs:**

- The server automatically creates and migrates its Postgres tables on startup in a schema that the publishable key cannot read.
- Without `DATABASE_URL`, sessions stay in memory and end when the server stops.
- Without `SUPABASE_URL`, the server starts and guests can join sessions, but sign-in is disabled.
- Without `SUPABASE_SECRET_KEY`, the server refuses **Unsync and delete account** requests.
- Add `?sslmode=disable` to `DATABASE_URL` **only** for a private local database such as `compose.yaml`; every other connection uses TLS.
- To run the server locally against Supabase, copy `server\.env.example` to `server\.env`, set `HIVE_MODE=production` and the variables above, and run `.\run server run`.

#### Step 5: Configure `%USERPROFILE%\.gradle\gradle.properties`

Put the client build settings in your user Gradle properties file (`%USERPROFILE%\.gradle\gradle.properties` on Windows, `~/.gradle/gradle.properties` on macOS/Linux), outside the repository:

```properties
# Online server and Google sign-in
hive.serverUrl=https://your-hive-server.a.run.app
hive.supabaseUrl=https://your-project.supabase.co
hive.supabaseKey=sb_publishable_your_publishable_key
hive.googleWebClientId=your-web-client-id.apps.googleusercontent.com

# Optional: override the GitHub repository checked by Settings > Check for updates (default: serogee/Hive)
# hive.updatesRepo=owner/repo

# Release signing (written automatically by .\run app release --setup-key)
hive.signing.storeFile=C:/Users/you/.android/hive-release.jks
hive.signing.storePassword=your-store-password
hive.signing.keyAlias=hive
hive.signing.keyPassword=your-key-password
```

- `hive.serverUrl` sets the default server URL embedded in the app. Without it, a release build has no default server and a debug build defaults to `http://10.0.2.2:8080` (the emulator's host machine).
- Google sign-in activates automatically when `hive.supabaseUrl`, `hive.supabaseKey`, and `hive.googleWebClientId` are all set.

| Situation                            | What users see                                                                                          |
| ------------------------------------ | ------------------------------------------------------------------------------------------------------- |
| A sign-in property is missing        | **Continue with Google** is disabled with a lock and _"Sign-in is down right now"_                      |
| Signed out and server is unreachable | Online features are disabled with _"The server is down right now"_ or _"The server is not set up"_      |
| Signed in and server is unreachable  | Online features show a dashed outline and _"Connection is currently unavailable"_; users stay signed in |
| Server runs without `SUPABASE_URL`   | Account-required features are disabled with _"Sign-in is down right now"_                               |

Debug builds also include demo accounts for the local demo server; release builds do not.

#### Step 6: Build and publish a release

1. Make sure you are on a clean `main` branch synced with `origin/main` and signed in to GitHub CLI (`gh auth login`).
2. Optionally write release notes in `releases/<version>.md` (if omitted, the script generates notes from merges on `main` since the previous tag).
3. Run:

    ```powershell
    .\run app release 0.2.2
    ```

    The script runs all JVM tests, builds the signed APK (`build/release/hive-<version>.apk`), asks for confirmation, pushes tag `v<version>`, and publishes the GitHub Release. Installed apps can then update from **Account > Settings > Check for updates** (the repository must be public so phones can check GitHub without signing in; debug builds can check for updates but cannot install a signed release).

---

### Verification walkthroughs

#### Two-phone demo with the local demo server

The demo server stores data in `server/data/hive-demo.db` with two demo accounts (`alex` and `sam`, password `hive-demo`) and three seeded sessions: `NETDSC` (Discussion lobby hosted by Alex), `NETASY` (Asynchronous session hosted by Sam), and `NETEND` (ended session with a tie).

1. Connect the computer and both phones to the same Wi-Fi network and start `.\run server dev` (allow Java through Windows Firewall if prompted). Note the printed LAN address, such as `http://192.168.1.20:8080`.
2. On both phones, tap **Use Hive without an account**, open **Account > Settings**, enter that server address, and tap **Test and Save**.
3. On the Host phone, sign in as `alex` under **Account Sign In**, open **Sessions**, and open the `NETDSC` Discussion session.
4. On the Player phone, stay signed out, enter `NETDSC` on Home, tap **Join**, enter a name, and join as a guest.
5. Start the quiz from the Host phone, submit answers on the Player phone, and step through to the final results.

#### Offline demo without a server

1. Turn off mobile data on both phones, enable the Host phone's hotspot, and connect the Player phone to it.
2. On both phones, choose **Use Hive without an account**. On the Host phone, create a stack and save it.
3. Tap **Host Quiz**, select the stack, keep **On this phone** selected, and tap **Create Session**. The lobby shows the room code, QR code, and local address (such as `192.168.43.1:8090`).
4. On the Player phone, scan the QR code or enter the room code (and the local address if needed) to join as a guest and run the quiz.

<a id="license"></a>

## 📜 6. License

Copyright (C) 2026 [serogee](https://github.com/serogee), [jimuelperez](https://github.com/jimuelperez), [Kemeno01](https://github.com/Kemeno01), and Hive contributors.

Hive is free software. You can redistribute it and modify it under the GNU General Public License, as published by the Free Software Foundation, either version 3 of the License or, at your option, any later version.

See [LICENSE](LICENSE) for the full terms. SPDX identifier: `GPL-3.0-or-later`.

Hive is distributed without any warranty. Third-party components retain their own licenses and notices.

<a id="contact-and-support"></a>

## 💬 7. Contact and support

For bug reports, feature requests, or questions, [open a GitHub issue](https://github.com/serogee/Hive/issues).

For a device or session issue, include your Hive version, phone model, Android version, whether you were hosting locally or using an online server, and reproduction steps. Describe what you expected and what happened.
