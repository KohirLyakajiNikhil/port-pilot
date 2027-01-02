# Port Pilot

A modern, privacy-first Android SSH client built with Kotlin and Jetpack Compose: interactive terminal sessions, SFTP file management, port forwarding, live server monitoring, snippets, multi-server execution and on-device SSH key management — with no account, ads, analytics or tracking.

**Latest dev build (signed release APK):** [Download app-release.apk](https://github.com/KohirLyakajiNikhil/port-pilot/releases/download/latest-dev/app-release.apk)  
**Release history:** [RELEASE_NOTES.md](RELEASE_NOTES.md) · **Privacy policy:** [docs/privacy-policy.md](docs/privacy-policy.md)

_Documented for v1.11.0 (build 46)._

## Features

### Hosts & connections
- Save SSH hosts with password or SSH key authentication (paste an OpenSSH private key, pick a key file, use a generated/saved key, or import a PuTTY `.ppk`), optional key passphrase, configurable connect timeout and keep-alive.
- **Quick Connect** dialog (`user@host:port`) saves and connects in one step, and **host search** filters by name, host, user, group or tag.
- Organize hosts with groups, tags and favorites; add free-form notes, a startup command, and per-connection terminal font size / color scheme overrides.
- **Jump hosts (bastion) & SOCKS5 proxy** — connect through another SSH server first (like `ssh -J`) and/or dial through a SOCKS5 proxy (optional auth). The jump host has its own host-key verification, and Test Connection exercises the whole chain (proxy → jump → target).
- **Test Connection** validates host/credentials before saving — accepts an unknown host key for that test only (reports that the first real Connect will ask to verify it), flags changed keys, and shows the actual failure reason instead of a generic error.
- Immediate **Connecting… / Reconnecting…** states on host cards with a spinner and **Cancel**, plus inline failure reasons when an attempt fails.
- **Auto-reconnect** with configurable attempts/delay when an active session drops.
- Secrets (passwords, private keys, passphrases, proxy/jump credentials) are encrypted at rest with Android Keystore-backed AES-256-GCM via Jetpack DataStore.
- **Host key verification** — trust-on-first-use with SHA-256 fingerprints; changed keys are rejected with an explicit warning. Known Hosts manager in Settings → SSH (view and remove trusted keys). Modes: Ask on first connect (default), Always accept, Always reject.
- **Export / Import connections** as JSON. Import merges *all* hosts in one write, preserves existing hosts, assigns fresh IDs to duplicates and clears credentials so they must be re-entered.
- **Import OpenSSH config** (`~/.ssh/config`) creates hosts from literal Host entries (aliases, wildcards, defaults, comments handled; credentials added afterwards).
- Hosts support edit (leave credential fields blank to keep saved secrets), delete and connection status syncing.

### Terminal
- Full interactive PTY shell with direct keyboard input, ANSI/VT escape-sequence rendering, scrollback history and multi-session tabs (every successful connection gets its own terminal session immediately, so several hosts can stay open at once).
- **Keyboard & extra-keys toolbar** stays visible above the keyboard: Ctrl, arrows, Home/End, PgUp/PgDn, ENTER/TAB/SPACE, DEL/backspace and more — nano, vim and htop are usable from the phone keyboard. Tapping the terminal or the keyboard button reopens the keyboard.
- **Bottom-left status** shows Connecting… / Reconnecting… / Starting shell… (with spinner), then the active TERM type, or the actual connection failure reason; the empty state also shows connection progress.
- **Scrollback search** across the full buffer with case-insensitive matching, match counter, previous/next navigation, highlighted matches and auto-scroll.
- 8 terminal color schemes (Classic Black, Midnight Blue, Dracula, Solarized Dark/Light, Monokai, Nord, Paper White); theme (System/Light/Dark), font size and pinch-to-zoom; optional keep-screen-on.
- **Split-screen** terminal view, tappable URLs/`www.` links (Open / Copy confirmation), copy/paste (bracketed-paste aware), clear and jump-to-latest-output.
- **Snippets (SNIP)** with `{{variable}}` prompts — inserts the command at the prompt without executing it. **Command history (HIST)** remembers recent commands (searchable, one-tap insert, clear; capped at 200).
- **Local command suggestions** — while typing, matching commands from your history and snippets appear above the keyboard; tap to complete the line (the remainder is sent to the shell, nothing executes on its own). Fully on-device rule matching — no AI, no network. Hidden inside full-screen apps (vim/htop) and toggleable in Settings → Appearance.
- **Save or share terminal transcript** as a `.txt` file, and view the current session's user@host:port in the header.

### Sessions, notifications & SFTP
- Foreground service keeps active SSH sessions (and tunnels) alive in the background, with a notification that tracks the real session count and disappears when the last session disconnects. The notification has **Disconnect all**.
- Optional **"Notify when commands finish"** alerts (requests Android 13+ notification permission) for one-shot, snippet and multi-server commands when the app is in the background.
- **SFTP browser (Files)** with an explicit **Server** dropdown listing every connected host; opens the SSH user's real home directory and supports browse, parent/home/refresh, new folder, rename, delete and permissions.
- Upload files or whole folders recursively; download files/folders to public `Downloads/` through MediaStore (with progress toasts and actual server errors surfaced). Select multiple files for batch download/delete/rename.
- **Remote file editor** for text files (monospace, unsaved indicator, Save back over SFTP; binary/oversized files guarded).
- **Copy between servers**: select files/folders and stream them via the phone to another connected server or folder, or copy within the same server.
- Transfer drawer with cancelable transfers and clear error reporting.

### Monitor
- Dedicated **Server** dropdown listing all connected hosts; each host keeps its own cached metrics and CPU/RAM/Disk history so switching is instant and never mixes data.
- Health banner for high CPU/RAM/disk; metric tiles for CPU + load average, RAM, disk, swap, network receive/transmit rates with totals, process count and uptime.
- Selectable **CPU / RAM / Disk** history chart (up to 60 samples per host), service status panel (SSH, Docker, nginx, databases, etc.), **Auto: On/Off** refresh toggle, manual **Refresh** with spinner and last-updated timestamp.

### Port forwarding / tunnels
- Local (`ssh -L`), remote (`ssh -R`) and dynamic SOCKS5 (`ssh -D`) port forwarding through the active SSH connection, with per-type fields, explanations and server error messages (e.g. GatewayPorts restrictions). Add/remove tunnels from Settings → Tools → Port Forwarding & Tunnels.

### Snippets, multi-server execution & snippets library
- **Command Library** (Settings → Tools → Command Library): create/edit/delete snippets with category and variable list, then run one against the connected host with variable substitution.
- **Multi-Server Execution** (Settings → Tools → Multi-Server Execution): choose multiple hosts, run one command concurrently, inspect per-host exit status and full output, keep history (with **Clear** + confirmation), get a finish notification, and see partial results if some hosts fail.

### SSH keys & security
- **SSH Keys** manager (Settings → SSH → SSH Keys): generate Ed25519 key pairs entirely on-device (optional passphrase, real OpenSSH format), view fingerprints, copy the public key for `authorized_keys`, export the private key as `.pem` behind a warning, and delete keys. Private keys/passphrases are encrypted at rest.
- **Known Hosts** manager with remove/clear actions.
- **Session Lock** (Settings → Security): require the device screen lock (biometrics or PIN/pattern/password) when returning to the app after it has been backgrounded — immediately or after 30 s / 1 m / 5 m. Port Pilot never stores its own password; active SSH sessions keep running in the background while locked.
- Host key checking modes: Ask on first connect, Always accept, Always reject; choose default TERM (`xterm-256color`, `xterm`, `vt100`, `ansi`).
- Redacted debug/troubleshooting log at `Documents/portpilot-debug.log` (toggle in Settings → Data & Storage, 2 MB cap, direct-file → MediaStore Documents → app-external fallback). Connection/Test Connection results and uncaught main-thread crash stacks are written there before exit.

### Home-screen widget
- **Port Pilot Favorites** widget shows favorite hosts as readable card rows with larger text; tap a host to connect from cold start or while the app is open, or open its terminal if already connected. The header Open button launches the app; empty state explains how to favorite a host.

### Settings & data
- **Appearance:** theme, terminal font size, terminal color scheme, keep screen on.
- **Connection Defaults:** connect timeout (5–120 s), keep-alive interval (0–600 s), auto-reconnect, notify when commands finish.
- **SSH:** host key mode, default TERM, Known Hosts, SSH Keys.
- **Tools:** Command Library, Port Forwarding & Tunnels, Multi-Server Execution.
- **Data & Storage:** export connections, import connections, import OpenSSH config, **encrypted backup & restore** (password-protected `.portpilot` file containing hosts with stored credentials and snippets), clear all data, troubleshooting log toggle.
- **Security:** Session Lock settings (enable, prefer biometrics, auto-lock delay).
- **Tools** also opens the **Docker** screen (containers/images on the connected server: start/stop/remove).
- **About:** version/build, GitHub feedback link, open-source licenses.
- **Android cloud backup** is enabled (`allowBackup=true`), so the host list/settings can return after reinstall via Google device backup; because Android Keystore keys are device-bound, saved passwords/keys must be re-entered after a reinstall (use the encrypted backup or JSON export for manual moves).
- **Debug log** and **Clear all data** behavior as described above. Port Pilot ships no AI features by design; the former dormant AI scaffolding has been removed from the codebase.

### Known limitations
- **One jump level** — a target reached through a single bastion is supported; chains of multiple jumps are not (yet). HTTP CONNECT proxies are not supported (SOCKS5 only).
- **Mosh** — not supported yet; the Phase 0 cross-build spike lives in `scripts/build-mosh-android.sh` + `.github/workflows/mosh-spike.yml` (research: [docs/mosh-feasibility.md](docs/mosh-feasibility.md)). Auto-reconnect + keep-alive mitigate but do not replace it.

## Tech stack

| Component | Version |
| --- | --- |
| Android Gradle Plugin | 8.6.1 |
| Gradle | 8.9 |
| Kotlin | 1.9.22 |
| Compose BOM | 2024.02.00 (Material 3 1.2.0) |
| Compose Compiler | 1.5.10 |
| compileSdk / targetSdk | 35 |
| minSdk | 26 |
| SSH | [sshj](https://github.com/hierynomus/sshj) 0.37.0 + BouncyCastle 1.76 |
| Storage | DataStore Preferences 1.1.1 |
| Other | AndroidX Core KTX 1.12.0, Activity Compose 1.8.2, Lifecycle 2.7.0, Biometric 1.1.0, Coroutines 1.7.3, OkHttp 4.12.0 |
| Unit tests | JUnit 5 (Jupiter) 5.10.0, kotlin-test-junit5 1.9.22 |

## Permissions & privacy

- **INTERNET / ACCESS_NETWORK_STATE** — SSH/SFTP connections.
- **FOREGROUND_SERVICE / FOREGROUND_SERVICE_DATA_SYNC / WAKE_LOCK** — keep SSH sessions and tunnels alive in the background.
- **POST_NOTIFICATIONS** — runtime permission for the optional command-finished alerts (Android 13+).
- **WRITE_EXTERNAL_STORAGE** — legacy only (Android 9 and below), used by the optional troubleshooting log; all file pickers use SAF and downloads use MediaStore.

No account, analytics, ad or tracking SDKs. Everything stays on the device; traffic only goes directly from the phone to the SSH servers you configure. See [docs/privacy-policy.md](docs/privacy-policy.md).

## Project layout

```
app/src/main/java/com/portpilot/app/
├── MainActivity.kt                  # Entry point (ComponentActivity + Compose), crash logging, widget intent handling
├── AppViewModel.kt                  # UI state: hosts, connection progress/errors, terminal tabs, stats, SFTP, tunnels, snippets, history, multi-server runs
├── data/
│   ├── Connection.kt                # Connection, ConnectionStatus, ServerStats, ServiceStatus, SftpFile, Tunnel, Snippet, MultiServerExecution, BackupRecord, AppSettings…
│   ├── ConnectionRepository.kt      # DataStore/JSON persistence, multi-host import merge, export/import, settings, encrypted backup helpers
│   ├── CredentialCipher.kt          # Android Keystore AES-256-GCM encryption (injectable key source for JVM tests)
│   ├── HostKeyRepository.kt         # Trusted host keys
│   ├── SshKeyRepository.kt          # Generated/saved SSH keys
│   └── CommandHistoryRepository.kt  # Terminal command history (capped)
├── service/
│   ├── SshConnectionManager.kt      # sshj sessions, connect/test, PTY shell, stats, SFTP, tunnels, host-key verifier
│   ├── SshService.kt                # Foreground service; notification tracks real session count / Disconnect all
│   ├── SshCrypto.kt                 # Bundled BouncyCastle under unique provider name
│   ├── SshKeyGenerator.kt           # On-device Ed25519 key generation (OpenSSH format)
│   ├── HostKeyVerifier.kt           # Host key fingerprinting + verification modes
│   ├── FavoritesWidgetProvider.kt   # Home-screen widget (RemoteViews)
│   └── BiometricAuthenticator.kt    # Biometric prompt + device-credential fallback
├── terminal/
│   ├── TerminalScreen.kt            # Terminal UI: tabs, display, input, toolbar, search, snippets/history dialogs, status row
│   ├── TerminalModel.kt             # Screen/scrollback buffer, ANSI/VT parser, resize, transcript
│   ├── TerminalSchemes.kt           # 8 color schemes + palette mapping
│   ├── TerminalPrompt.kt            # Prompt/command extraction for history
│   ├── TerminalSuggestions.kt       # Local, rule-based command suggestions (history + snippets)
│   └── TerminalLinks.kt             # URL detection in output
├── ui/
│   ├── AppRoot.kt                   # Scaffold, top bar, bottom nav, Hosts screen, host-key dialog, Quick Connect, widget handling
│   ├── AddConnectionScreen.kt       # Add/edit host form, Test Connection button, transient test state
│   ├── Components.kt                # Connection form + shared UI components
│   ├── SettingsScreen.kt            # Settings sections + Command Library, Tunnels, Multi-Server pages
│   ├── ServerStatsScreen.kt         # Monitor dashboard with server picker, charts, service status
│   ├── SftpScreen.kt                # SFTP browser, transfers, editor, cross-server copy
│   ├── SnippetsScreen.kt            # Command library UI
│   ├── MultiServerScreen.kt         # Standalone multi-server execution UI
│   ├── TunnelScreen.kt              # Tunnel form/list UI
│   ├── Theme.kt                     # Material 3 light/dark color schemes
│   ├── SftpPaths.kt                 # Remote path helpers
│   ├── DockerScreen.kt              # Docker containers/images on the connected server
│   ├── LockScreen.kt                # Session Lock settings + full-screen unlock overlay
│   └── BackupScreen.kt              # Encrypted backup create/restore
└── util/
    ├── DebugFileLog.kt              # Thread-safe troubleshooting log with fallbacks + 2 MB cap
    ├── CommandNotifier.kt           # "Command finished" notifications
    ├── AppForegroundTracker.kt      # Foreground/background detection
    ├── LogHelper.kt                 # Speech-bubble style debug log helper
    └── SshConfigParser.kt           # OpenSSH config parser

app/src/test/java/com/portpilot/app/   # 155 unit tests: ANSI parser, terminal model/session/search/links/schemes/prompt/suggestions,
                                       # SFTP paths, credential cipher, SSH key generation/format, connection import merge, SSH interop, config parser
```

## Building

Requirements: JDK 17 and the Android SDK (platform 35, build-tools installed) with `ANDROID_HOME` set.

```bash
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_SDK_ROOT="$ANDROID_HOME"

# Unit tests, lint, and release artifacts
./gradlew testDebugUnitTest lintDebug assembleRelease bundleRelease

# Individual builds
./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk
./gradlew bundleRelease     # app/build/outputs/bundle/release/app-release.aab
```

### Signing

- Debug builds use the checked-in debug keystore (`keystore/port-pilot-debug.jks`, alias `portpilot`).
- Release signing uses environment variables (CI injects the dedicated RSA release keystore from GitHub secrets):
  - `RELEASE_STORE_FILE` — path to the release keystore
  - `RELEASE_STORE_PASSWORD`
  - `RELEASE_KEY_ALIAS`
  - `RELEASE_KEY_PASSWORD`
- If `RELEASE_STORE_FILE` is not set, a local `assembleRelease` falls back to the debug key so it still produces an installable artifact. CI verifies the release APK is signed by the release key (`OU=Port Pilot`) before publishing.

### Tests

The JVM unit test suite runs with `./gradlew testDebugUnitTest` (currently 149 tests). It covers the ANSI/VT parser, terminal screen/scrollback/session/search/links/schemes/prompt extraction, credential encryption, SSH key generation and OpenSSH format interop, SFTP path handling, OpenSSH config parsing, and connection import merging/sanitization. UI/RemoteViews behavior is compile/lint/CI-verified plus on-device testing.

## Automated builds & releases

`.github/workflows/build.yml` runs on every push to `main` (and `workflow_dispatch`):

1. Reads `versionCode` / `versionName` from `app/build.gradle.kts`.
2. Decodes the release keystore secret and builds `app-debug.apk`, `app-release.apk`, and `app-release.aab`.
3. Verifies all artifacts exist and the release APK is signed with the dedicated key (`OU=Port Pilot`), and records SHA-256 hashes.
4. Generates release notes from `RELEASE_NOTES.md` plus a changelog since the previous version tag.
5. Creates the versioned tag/release `v<versionName>` and moves the rolling **`latest-dev`** tag/release to the current commit with all three assets:
   - `app-release.apk` — signed release build (install this)
   - `app-release.aab` — Play Store bundle
   - `app-debug.apk` — debug build

Download the latest build (phone-friendly):
`https://github.com/KohirLyakajiNikhil/port-pilot/releases/download/latest-dev/app-release.apk`

### Release checklist
1. Bump `versionCode` / `versionName` in `app/build.gradle.kts`.
2. Prepend a release-notes entry to `RELEASE_NOTES.md`.
3. **Update this README if user-facing features, screens, settings, tech versions or build/release steps changed.**
4. Run `./gradlew testDebugUnitTest lintDebug assembleRelease bundleRelease` locally.
5. Commit and push to `main`; wait for the GitHub Actions run to finish.
6. Verify the `latest-dev` release assets, APK badging (`versionCode`/`versionName`) and release signature.

## Usage tips

- **Add a host** with **+** on the Hosts tab, or tap **Quick** for a one-step `user@host:port` connection. For bastions, open **Jump host / proxy** on the form: fill the jump server (password or key), and optionally a SOCKS5 proxy — Test Connection validates the full chain. Tap **Connect** — the card immediately shows **Connecting…** with a spinner and **Cancel** while the attempt runs. Edit/delete icons are on each host card; **Test Connection** is on the add/edit form.
- **First connect** to a server prompts you to verify its SHA-256 host-key fingerprint; a changed key is rejected until you explicitly replace it. Manage trusted keys in Settings → SSH → Known Hosts.
- **Terminal:** close a tab with its **×**; use **A−/A+** for font size, **Keys/Hide keys** for the extra-keys toolbar, **SNIP** for snippets, **HIST** for command history, the keyboard icon to bring back the keyboard, the split icon for split-screen, the search icon for scrollback search, and **⋮** to save/share the transcript. The bottom-left indicator shows Connecting…, Reconnecting…, Starting shell…, the active TERM type, or the failure reason.
- **Files (SFTP):** choose the server from the **Server** dropdown at the top. Select files/folders to reveal batch actions (Download, Copy to…, Rename, Delete). Use the toolbar icons for Home, Refresh, Parent, Upload files, Upload folder and New folder. Downloading writes to public `Downloads/` via MediaStore.
- **Monitor:** pick a connected host in the **Server** dropdown, toggle **Auto** refresh, tap **Refresh**, and switch the history chart between CPU, RAM and Disk. Each host has its own cached history.
- **Tunnels:** configure Local (`ssh -L`), Remote (`ssh -R`) or SOCKS5 (`ssh -D`) in Settings → Tools → Port Forwarding & Tunnels while connected. Local/SOCKS ports bind on the phone's `127.0.0.1`, so only apps on the device can reach them.
- **Multi-server:** Settings → Tools → Multi-Server Execution lets you run one command on several hosts concurrently, inspect each host's result, and clear history. If a transfer or command fails, the actual server error is shown.
- **Docker:** Settings → Tools → Docker (with a connected server) lists containers and images; start/stop/remove with one tap. If Docker isn't installed on the server you'll see the command's error.
- **Backup & restore:** Settings → Data & Storage → Encrypted backup. Pick a strong password — the file is useless without it. Restoring replaces all hosts and snippets; credentials encrypted with the original phone's key must be re-entered on a new device.
- **Session Lock:** Settings → Security → Session Lock. The next time the app comes back from the background after your chosen delay, a full-screen unlock gate asks for your fingerprint (or device PIN).
- **Home-screen widget:** add the **Port Pilot Favorites** widget and favorite hosts in the connection editor; tap a favorite on the widget to connect or open its terminal.
- **Debugging:** if something goes wrong, open `Documents/portpilot-debug.log` on the phone (toggle in Settings → Data & Storage). It includes the `=== session start: v<version> (build <n>) ... ===` stamp and any uncaught main-thread crash stack trace.
