# Port Pilot – Release Notes

## Release `latest-dev` (rolling)

`latest-dev` is a rolling release tag. Every push to `main` rebuilds and republishes the APKs under this same tag, so the latest successful CI run is always what you download.

---

## Port Pilot v1.3.1 (build 5) — latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Startup crash in v1.3.0** — `AppViewModel.loadSettings()` was called from `init` before the `_settings` `MutableStateFlow` field was initialized, throwing a `NullPointerException` on app launch. The settings flow is now declared with the other state flows.
- **Theme setting now applies immediately** — the saved Theme setting (System / Light / Dark) is read from ViewModel settings instead of being hardcoded to `"System"` in `MainActivity`.

### Changed

- **Version bump** — `versionCode = 5`, `versionName = "1.3.1"`.

---

## Port Pilot v1.3.0 (build 4) — latest-dev [commit `940cd03`]

**CI run:** success  
**Assets:** app-debug.apk, app-release.apk

### New: Functional Settings

- Theme, terminal font size, connect timeout, keep-alive interval, auto-reconnect, host key checking, and default terminal type are wired to `AppViewModel` and persisted in DataStore
- Settings load on app start
- Version display in About updated

### New: Real Interactive Terminal (VT100 / xterm-256color)

The terminal now uses a real PTY-backed interactive shell instead of exec-per-command. Full-screen terminal apps (`vim`, `nano`, `htop`, `tmux`, `less`, `top`) work correctly.

- **VT100/ANSI parsing** — 16-color, 256-color, and true-color SGR support, cursor positioning, scroll regions, line wrapping
- **PTY shell** — persistent interactive shell via `sshj` `session.startShell()` with PTY allocation and `TERM=xterm-256color`
- **Scrollback** — lines that scroll off-screen are retained and can be navigated
- **Shortcut toolbar** — ESC, TAB, Backspace, Delete, arrow keys, Page Up/Down, CTRL+C/D/L/Z
- **Command input bar** — send keystrokes to the shell with local echo
- **Cursor** — visible blinking block cursor at current position
- **Connection status** — shows connected/disconnected state and terminal dimensions

### New: Secure Encrypted Backup

Backups now actually serialize and encrypt all your data instead of simulating:

- **Full data export** — connections, snippets, alert rules, and AI configuration are serialized to JSON
- **Password-based encryption** — PBKDF2 (100,000 iterations) + AES-256-GCM encryption with random salt and IV
- **Portable format** — encrypted backup string can be saved to a file and restored on any device
- **Backup history** — tracks backup timestamp, file size, encryption status, and checksum
- **Restore from payload** — paste an encrypted backup string to restore all data

### Fixed

- **SSH key loading errors** — clear error messages for truncated/incomplete private keys (including "Last unit does not have enough valid bits"), missing passphrases, and unsupported formats
- **Terminal key reuse** — LazyColumn items use stable keys to prevent wrong item recycling
- **Unused imports/variables** — cleaned up across all modified files

### Changed

- **Version bump** — `versionCode = 4`, `versionName = "1.3.0"`
- **CI per-version releases** — versioned Git tags (`v1.3.0`) and dedicated GitHub releases with APKs and release notes, in addition to the rolling `latest-dev` tag
- **Removed duplicate `ui/TerminalScreen.kt`** — dead code removed; `terminal/TerminalScreen.kt` is the single source


## Port Pilot v1.2.0 (build 3) — latest-dev [pending CI run #51596463326]

**Commit:** `e9e43b2` — "Add AI assistant with multi-provider support, encrypted API keys, and safety layer"

### New: AI Assistant (opt-in, provider-agnostic)

Port Pilot now includes an optional AI assistant you can configure with any of four providers:

- **OpenAI** — `api.openai.com`
- **Google Gemini** — `generativelanguage.googleapis.com`
- **Anthropic Claude** — `api.anthropic.com`
- **NVIDIA NIM** — `integrate.api.nvidia.com`

### AI settings (bottom nav → Settings)

- **Enable AI Assistant** — master toggle; nothing is sent to any provider unless this is on
- **Provider** — choose OpenAI, Gemini, Claude, or NVIDIA NIM
- **Model** — e.g. `gpt-4o-mini`, `claude-3-5-sonnet-20241022`, `gemini-1.5-pro`
- **Base URL** — provider default used if left blank
- **API Key** — show/hide toggle; encrypted at rest with Android Keystore AES-256-GCM before being written to DataStore
- **Read-only mode** — destructive commands (rm, shutdown, reboot, docker rm/rmi, kubectl delete, etc.) are blocked even if you approve them
- **Temperature / Max tokens** — sampling controls
- **System prompt** — full control over assistant behavior; reset to default anytime

### AI chat (new screen)

- Conversation history with your server context (hostname, current CPU/RAM/disk/load)
- Proposed commands shown with explanation before execution
- Explicit **"Run"** approval required — AI never silently executes anything
- Command output displayed inline after approval
- Read-only destructive commands blocked with a clear message

### Safety guarantees

- AI never silently executes commands — every proposal requires explicit user approval
- Destructive commands always warned about; blocked entirely in read-only mode
- Never send passwords, private keys, SSH keys, or API keys to the assistant
- API keys encrypted at rest (Android Keystore), never logged, never in crash reports
- AI is a pure opt-in layer; disabling it means no provider is ever contacted

---

## Port Pilot v1.1.0 (build 2) — latest-dev [commit `be53340`]

**CI run:** #51582317450 — success  
**Assets:** app-debug.apk (13,898,675 bytes), app-release.apk (10,452,064 bytes)

### Fixed

- **SFTP tab crash** — `listFiles` now returns a `Result<List<SftpFile>>` with loading, error, and retry states. Request-ID deduplication and path normalization prevent state corruption on rapid tab switches. No silent exceptions escape.
- **Bottom-nav label wrap** — Items renamed to **Hosts / Terminal / Monitor / Files / Tunnels**; all labels use `maxLines = 1, softWrap = false` so the trailing "s" no longer wraps onto a second line.
- **`no such algorithm: X25519 for provider BC`** — New `SshCrypto` registers the app's bundled BouncyCastle 1.76 under a unique provider name (`PortPilotBC`) appended to the JCA provider list. Android's legacy platform `BC` provider is left untouched. sshj is pinned to `PortPilotBC`, and a live X25519 key-agreement self-check runs before any connection.

### Changed

- **Edit saved connections** — Tap the pencil icon on a connection to edit it. Leave credential fields blank to keep the existing secret. Saving disconnects and reconnects the session so changes apply. Edit + delete confirmation dialogs added.
- **Strict host key verification** — Replaces `PromiscuousVerifier` (trust everything). Trust-on-first-use: first connection prompts you to compare and save the server's SHA-256 fingerprint. A changed fingerprint is rejected with an explicit old-vs-new comparison dialog. Never silently trusted.
- **Encrypted credentials at rest** — `CredentialCipher` encrypts passwords, private keys, and passphrases with Android Keystore AES-256-GCM (`enc:v1:` prefix) before writing to DataStore. Legacy plaintext records from v1.0.0 are decrypted and re-encrypted on first load.
- **Connection reliability** — Connect attempts are cancellable; a new attempt cancels any previous in-flight attempt so stale sessions can't resurrect. Command output is drained via concurrent stdout/stderr reader threads with a 256 KB cap to avoid pipe-buffer deadlocks.
- **Version bump** — `versionCode = 2`, `versionName = "1.1.0"`.

---

## Port Pilot v1.0.0 (build 1) — latest-dev [commit `4eb1772`, superseded]

**CI run:** #51573618821 — success  
**Assets:** app-debug.apk (13,848,925 bytes), app-release.apk (10,418,736 bytes)  
**Status:** Superseded by v1.1.0; `latest-dev` tag now points to the newer build.

### Features

- Connections: save SSH servers with password or SSH key auth (paste OpenSSH private key or pick key file via system file picker), optional key passphrase
- Terminal: interactive command prompt with scroll-back history, monospace output, keyboard-sticky input bar
- Background sessions: foreground service keeps SSH sessions and tunnels alive while app is backgrounded
- Server stats: CPU line chart, RAM/disk donut charts, load average, uptime, hostname, kernel, process count (5s refresh)
- SFTP browser: remote directory listing, folder navigation, parent directory
- Port forwarding: local tunnels (`127.0.0.1:local → remote:remote`) via sshj

### Known issues (fixed in v1.1.0)

- SFTP tab could crash on some devices (BouncyCastle provider collision)
- Bottom-nav "Connections" label wrapped to two lines
- No way to edit saved connections
- Credentials stored plaintext in DataStore
- Host keys silently trusted (`PromiscuousVerifier`)

---

## How to install

1. Go to https://github.com/KohirLyakajiNikhil/port-pilot/releases/tag/latest-dev
2. Download `app-release.apk` (recommended) or `app-debug.apk`
3. On your Android device, enable "Install from unknown apps" for your browser, then open the APK
4. Add a connection: Host `136.109.245.198`, Port `22`, Username `klnikhil0106`, Auth = SSH Key, paste your private key, passphrase empty

### Verified test target (Zero-PC hub)

| Field | Value |
|---|---|
| Host | `136.109.245.198` |
| Port | `22` |
| Username | `klnikhil0106` |
| Auth | SSH key (`zero-pc-hub-v2-key`, no passphrase) |

The private key is **not** in the repository. It resides at `C:\Users\Kohir\.ssh\zero-pc-hub-v2-key` on your machine. Treat it as a sensitive credential — full shell access to your hub VM.

---

## Build & CI

- `.github/workflows/build.yml` builds `assembleDebug` + `assembleRelease` on every push to `main`
- Both APKs are published to the rolling `latest-dev` release (marked latest, `overwrite_files: true`)
- Both build types sign with the checked-in debug keystore (`keystore/port-pilot-debug.jks`, alias `portpilot`, password `android`) — no CI secrets required
- SHA-256 hashes are computed and listed in each release's build info
