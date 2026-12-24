# Port Pilot

A modern Android SSH client built with Kotlin and Jetpack Compose.

## Features

- **Connections** — Save SSH servers with password or SSH key authentication (paste an OpenSSH private key or pick a key file from the device), optional key passphrase, configurable connect timeout and keepalive. Saved connections can be **edited**; credential fields left blank keep the existing secret. Secrets are encrypted at rest with Android Keystore-backed AES-256-GCM via Jetpack DataStore.
- **Host key verification** — Trust-on-first-use: the first connection to a server prompts you to compare and save its SHA-256 host-key fingerprint. A changed fingerprint is rejected with an explicit warning (never silently trusted).
- **Terminal** — Full interactive command prompt with persistent scroll-back history, monospace output, and a keyboard-sticky input bar that keeps focus while sending commands.
- **Background sessions** — A foreground service keeps SSH sessions (and any active tunnels) alive while the app is in the background, with an ongoing notification to return to the app.
- **Server stats** — Live CPU usage over time (line chart), RAM and disk usage (donut charts), load average, uptime, hostname, kernel, and process count, refreshed every 5 seconds.
- **SFTP browser** — Browse remote directories over SFTP with loading, empty, error and retry states; navigate into folders and to parent directories.
- **Port forwarding / tunnels** — Create local port-forwarding tunnels (`127.0.0.1:localPort` → `remoteHost:remotePort`) through the active SSH connection and remove them when done.

## Tech stack

| Component | Version |
| --- | --- |
| Android Gradle Plugin | 8.4.0 |
| Kotlin | 1.9.22 |
| Compose BOM | 2024.02.00 (Material 3 1.2.0) |
| Compose Compiler | 1.5.10 |
| compileSdk / targetSdk | 34 |
| minSdk | 26 |
| SSH | [sshj](https://github.com/hierynomus/sshj) 0.37.0 + BouncyCastle 1.76 |
| Storage | DataStore Preferences 1.1.1 |

## Project layout

```
app/src/main/java/com/portpilot/app/
├── MainActivity.kt              # Entry point (ComponentActivity + Compose)
├── AppViewModel.kt              # UI state, connection/stats/SFTP/tunnel orchestration
├── data/
│   ├── Connection.kt            # Connection, ServerStats, SftpFile, Tunnel, SftpUiState models
│   ├── ConnectionRepository.kt  # DataStore-backed persistence (JSON via org.json), mutex-protected, legacy plaintext migration
│   ├── CredentialCipher.kt      # Android Keystore AES-256-GCM encryption for stored secrets
│   └── HostKeyRepository.kt     # Trust-on-first-use host key store
├── service/
│   ├── SshCrypto.kt             # Bundled BouncyCastle registered under a unique name to avoid the Android "BC" collision
│   ├── SshConnectionManager.kt  # sshj sessions, shell commands, stats parsing, SFTP, tunnels, host-key verification
│   └── SshService.kt            # Foreground service keeping sessions alive
└── ui/
    ├── Theme.kt                 # Dark/light Material 3 color schemes
    ├── AppRoot.kt               # Scaffold, top bar, bottom navigation, connections list, host-key dialog
    ├── Components.kt            # Connection form, password field, metric card, status chip
    ├── AddConnectionScreen.kt   # Add/edit connection form (with key-file picker)
    ├── TerminalScreen.kt        # Terminal output + sticky command input
    ├── ServerStatsScreen.kt     # Metric cards, pie charts, CPU line chart, system info
    ├── SftpScreen.kt            # Remote file browser with loading/error states
    └── TunnelScreen.kt          # Port forwarding form + active tunnel list
```

## Building

Requirements: JDK 17+ and the Android SDK (platform 34, build-tools 34.x) with `ANDROID_HOME` set.

```bash
# Debug APK -> app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleDebug

# Release APK -> app/build/outputs/apk/release/app-release.apk
./gradlew assembleRelease
```

Both build types currently sign with the checked-in debug keystore at `keystore/port-pilot-debug.jks` (alias `portpilot`, store/key password `android`) so CI does not need any secrets.

## Automated builds & releases

`.github/workflows/build.yml` runs on every push to `main` (and can be triggered manually):

1. Sets up JDK 17 and builds `assembleDebug` + `assembleRelease`.
2. Verifies both APKs exist and computes their SHA-256 hashes.
3. Publishes both APKs to the rolling **`latest-dev`** GitHub release (marked as the latest release):
   - `app-debug.apk`
   - `app-release.apk`

## Usage tips

- Tap **+** on the Hosts screen to add a server, or tap an existing host to **edit** it, then **Connect**. Once connected, use the bottom navigation for Terminal, Monitor, Files, and Tunnels.
- On first connect to a server, verify its SHA-256 host-key fingerprint before trusting it; a changed fingerprint is rejected until you explicitly confirm it.
- In the terminal, the send button / keyboard Send action submits the command and returns focus to the input so you can keep typing.
- SFTP file listing and server stats load automatically for the selected connection; use the refresh buttons to re-fetch manually.
- Port-forwarded local ports bind to `127.0.0.1` on the phone, so only local apps on the device can reach them.
