# Port Pilot – Release Notes

## Port Pilot v1.11.0 (build 46) - latest-dev

### Added

- **Jump hosts (bastion) and SOCKS5 proxy support** — the connect engine now dials through another SSH server first (like `ssh -J`) and/or through a SOCKS5 proxy:
  - New **Jump host / proxy** section in the connection editor (under "Jump host / proxy"): jump host + port + username with **password or SSH key auth** (blank fields keep saved secrets when editing), and an optional **SOCKS5 proxy** with optional username/password.
  - The jump host has its own host-key verification: on first connect you verify the **jump host's** fingerprint (the trust prompt names it), and changed keys are rejected like direct connections.
  - **Test Connection** exercises the full path — proxy → jump host → target — so a green test means the whole chain authenticates.
  - Connection/Test-Connection attempts now log the jump/proxy path to the debug log for diagnosis.
- Note: one jump level is supported (target → jump); chains of multiple jumps come later. HTTP CONNECT proxies are not supported yet (SOCKS5 only).

---

## Port Pilot v1.10.3 (build 45) - latest-dev

### Fixed

- **Stop was disabled for running containers** — Docker's status column says "Up 2 minutes" for a running container (never the word "running"), so the running-state check was inverted in practice: Stop stayed disabled, Start was offered for live containers, and plain Remove failed server-side. Running state is now detected from the "Up…" status; Start is only offered for stopped containers, Stop for running ones, and **Remove on a running container proposes `docker rm -f`** (labelled "Force remove") while stopped containers use a plain `docker rm`. Status text is green only while the container is actually up.

---

## Port Pilot v1.10.2 (build 44) - latest-dev

### Fixed

- **Docker Start/Stop/Remove now actually report what happened** — the buttons previously ran the command and threw the result away: no toast, no list update, and `docker rm` on a running container failed silently. Every docker operation now runs with an explicit exit-code check, shows a success/error banner with the server's own message (e.g. "You cannot remove a running container"), disables the buttons while the command runs, auto-refreshes the container and image lists afterwards, and asks for confirmation before destructive actions (Remove container / Remove image).

---

## Port Pilot v1.10.1 (build 43) - latest-dev

### Fixed

- **Crash when opening Docker** — the newly reachable Docker screen used an early `return@Column` inside its composable layout, which corrupts Compose's internal group accounting on (re)composition and crashes with `IndexOutOfBoundsException` (captured in the crash log as `Stack.pop` inside `ComposerImpl.exitGroup`). The screen is rewritten with plain if/else structure, and the connection state is now reactive (the screen updates when you connect/disconnect instead of only when reopened). Same crash could also fire on app start because the last screen was remembered as Docker.

---

## Port Pilot v1.10.0 (build 42) - latest-dev

### Added

- **Session Lock** — Settings → Security → Session Lock: require your device screen lock (biometrics or PIN/pattern/password) when returning to the app after it has been backgrounded (immediately, or after 30 s / 1 m / 5 m). Port Pilot never stores its own password; active SSH sessions keep running in the background while locked. Full-screen unlock gate with biometric prompt and screen-lock fallback.
- **Encrypted backup & restore** — Settings → Data & Storage → Encrypted backup: create a password-protected `.portpilot` backup of hosts (with stored credentials) and snippets via the system file picker, and restore it (replaces current hosts/snippets). The backup password protects the file; device-bound Keystore encryption means credentials must be re-entered after restoring on another phone.
- **Local command suggestions in the terminal** — while typing, matching commands from your own history and snippets appear above the keyboard; tap one to complete the line (the remainder is sent to the shell, nothing executes on its own). Fully on-device rule matching — no AI, no network. Hidden inside full-screen apps (vim/htop) and toggleable in Settings → Appearance → Command suggestions.
- **Docker management screen is now reachable** — Settings → Tools → Docker lists containers and images on the connected server with start/stop/remove actions.

### Removed

- **Dormant AI scaffolding deleted** (AiService, AiConfiguration, AI backup/restore plumbing) — Port Pilot has no AI features by design; nothing changes for users except a cleaner, slightly smaller app.
- **Unwired alert-rule plumbing removed** — the dead AlertRule/Alert backend (never reachable from the UI) is gone; the existing command-finished notifications are unaffected.

### Fixed

- Jump-host/proxy note: connection-model fields exist but the connect engine does not use them yet; they stay out of the UI until the engine support ships (planned next cycle).

---

## Port Pilot v1.9.13 (build 41) - latest-dev

### Added

- **Clear intermediate connection status** — tapping Connect now gives immediate feedback instead of looking idle until the attempt finishes:
  - **Hosts**: the host card switches to a highlighted "Connecting…" state with a spinner and a **Cancel** button (plus "Reconnecting…" for automatic reconnects). If an attempt fails, the card shows the actual failure reason (`Connection failed: …`) until you retry or edit the host.
  - **Terminal**: the bottom-left status shows **Connecting…** / **Reconnecting…** / **Starting shell…** with a small spinner before changing to the connected terminal type. While there is no session yet, the terminal area shows a centered spinner with "Connecting to <host>…", the target user@host:port, or the actual failure reason if the attempt fails.
  - Auto-reconnect now shows its progress per host as well, and cancelling an in-flight connection (Cancel / Disconnect / deleting or editing the host) clears the state immediately.

---

## Port Pilot v1.9.12 (build 40) - latest-dev

### Fixed

- **Test Connection works on hosts whose key isn't trusted yet** — in the default "Ask on first connect" mode, testing a never-connected host had its server key rejected, which fell through to the generic "Connection failed" message even though the credentials were fine. Test Connection now accepts the unknown key for that test only (it is not saved or trusted), reports **Connection OK** with a note that the first real Connect will ask you to verify the host key. Changed keys for an already-trusted host are still flagged, and real connection/auth failures show the actual reason instead of a generic label.
- **Stale Test results are cleared** — opening the form, changing any host/credential field, or cancelling an in-flight test resets the result so an old "failed"/"testing" state never sticks to a different connection.
- **Connection and Test Connection results are now written to the debug log** (`Documents/portpilot-debug.log`) with host, auth method, host-key state and the real error, and the SSH manager now uses the same MediaStore-safe log writer as the rest of the app.

---

## Port Pilot v1.9.11 (build 39) - latest-dev

### Fixed

- **Importing connections no longer loses hosts** — importing a file with multiple hosts reported the right count but only kept the last one, because every loop iteration overwrote the store with the original list plus just the current import. All imported connections are now merged into the existing list in one write, so every host in the file appears in Hosts (duplicate ids are assigned fresh ids and credentials still require re-entry).
- Added regression tests covering multi-host import, merging with existing hosts, duplicate-id handling and credential sanitization (149 unit tests total).

---

## Port Pilot v1.9.10 (build 38) - latest-dev

### Fixed

- **Crash on connecting fixed** — connecting to a host could start the foreground service before the SSH session existed; on Android 12+ a foreground-service start that immediately stopped without posting its foreground notification makes the system kill the app. The service now starts only after a session is actually connected, and always satisfies the `startForeground()` contract even if it has to stop right away.
- **Crash stack traces are written to the debug log** — uncaught main-thread crashes are recorded in `Documents/portpilot-debug.log` before the app exits, so any remaining crash can be diagnosed from the log without a PC. Background thread failures are still logged and contained so tunnels don't bring down the app.
- Monitor metric tiles no longer rely on intrinsic row measuring (small layout robustness cleanup).

---

## Port Pilot v1.9.9 (build 37) - latest-dev

### Added

- **Monitor server picker** — the Monitor tab now has an explicit **Server** dropdown listing every connected host (name + user@host). You choose which server to watch instead of getting whichever host happened to be connected or selected last; switching hosts shows that host's own cached stats instantly and starts fresh samples for it.
- **Richer, interactive monitoring** — a health banner flags high CPU/RAM/disk, card tiles show CPU (with load average), memory, disk, swap, live network receive/transmit rates with totals, process count and uptime, and a selectable **CPU / RAM / Disk** history chart tracks up to 60 samples per host. There is also a service status panel (SSH, Docker, nginx, databases, etc.) and an **Auto: On/Off** toggle plus manual **Refresh** with a last-updated timestamp.
- **Clear execution history** — Multi-Server execution history now has a **Clear** button with a confirmation dialog, available both in Settings → Multi-Server and on the Multi-Server execution screen.

### Fixed

- **Foreground notification now tracks real sessions** — disconnecting the last session (from Hosts, connection editing/deleting, or "Disconnect all" in the notification) stops the foreground service and removes the notification instead of leaving it stuck on "Active SSH connection". The notification text now updates as the session count changes, and a failed connection attempt no longer leaves an active notification behind.
- **Monitor stats never mix hosts** — alert checks and the Monitor tab only read statistics fetched for the matching server, never another host's cached values.

---

## Port Pilot v1.9.8 (build 36) - latest-dev

### Improved

- **Home-screen widget redesigned** — bigger, easier-to-read host names (16sp) and details (12sp) on card-style rows, a compact header with an **Open** button, and a clear **Connect** / **Open** action on each host. The widget now adapts to its size (content is centered instead of leaving a large blank area), shows the connected state in green, and explains how to add favorites when empty.
- **Widget is now truly interactive** — tapping a host reliably connects from cold start *and* while the app is already open (previously a tap while the app was running was ignored, making the widget feel static). Tapping an already-connected host jumps straight to its terminal tab instead of reconnecting; tapping the header/Open opens Port Pilot.

---

## Port Pilot v1.9.7 (build 35) - latest-dev

### Added

- **SFTP server picker** — the Files tab now has an explicit **Server** dropdown at the top listing every connected host (name + user@host). Switching servers reloads that host's home directory, and the tab no longer inherits whichever host was selected or connected last elsewhere.
- **Copy files between servers** — select files/folders and tap **Copy to…** to send them to any connected server (or another folder on the same server). Choose the destination host from a dropdown and edit the destination folder (pre-filled with that server's home directory); files and folders are streamed through the phone and saved with a result toast.

### Fixed

- **Multi-server execution no longer freezes the app** — running a command on multiple servers used to call `Thread.sleep(2000)` on the UI thread for each host; commands now run concurrently and wait for the real SSH results.
- **Multi-server execution history shows every server's result** — results are no longer trapped in a fixed-height nested list that only showed the first host; each host's name, exit status and full output are listed, and runs are marked completed/failed when all hosts actually finish.

---

## Port Pilot v1.9.6 (build 34) - latest-dev

### Fixed

- **Every connected host now gets its own terminal tab** — sessions were only created when the Terminal screen was shown for a connection, so connecting several hosts from the Hosts screen before opening Terminal left only the last one with a tab. Each successful connection now creates its terminal session immediately (in the background), so all connected hosts appear as tabs and keep accumulating output.

---

## Port Pilot v1.9.5 (build 33) - latest-dev

### Fixed

- **Settings redesign for clarity** — dropdowns now open as overlay menus with their own scroll (no longer expand inline inside the page, so scrolling the options no longer scrolls Settings itself). Cards have proper inner padding and spacing, the duplicated in-page "Settings" heading is gone, and the layout is no longer cramped.
- **Paper White and all terminal colour schemes now change the terminal background** — the terminal renderer had a hard-coded black background behind the text; it now uses the active scheme's background (and the colour-scheme override for per-connection settings applies to the full viewport).
- **SFTP downloads now work and are easy to find** — selecting files/folders shows a clearly labelled **Download** button (with a real download icon), files also get a download icon next to Edit, and folder downloads use the same path. Downloads are written through MediaStore into public `Downloads/` (fixes silent failures caused by Android scoped storage), with a toast reporting files saved or the actual error.

---

## Port Pilot v1.9.4 (build 32) - latest-dev

### Fixed

- **Terminal action row no longer clipped** — on narrow screens A−/A+/Hide keys/SNIP/HIST/keyboard/split all sat in one row, pushing SNIP off the edge and hiding HIST, the keyboard button and split-screen entirely. The status/grid info is now one row and the action buttons are a second horizontally scrollable row, so every control is visible and tappable.

---

## Port Pilot v1.9.3 (build 31) - latest-dev

### Fixed

- **Layout spacing restored** — the Android 15 keyboard fix in v1.9.2 accidentally applied the system-bar/keyboard padding twice on every screen, pushing content down and leaving large blank gaps above the tab strip and below the toolbar. Padding is now applied once, so Hosts, Terminal, Files, Settings and dialogs sit correctly again.
- **Terminal prompt no longer garbled** — bash's window-title escape sequence (`ESC ] 0 ; user@host: ~ BEL`, sent with every prompt) was printed literally as `0;user@host: ~`, making the prompt wrap across multiple lines. OSC/DCS/etc. control strings are now consumed silently like in a desktop terminal, so the prompt renders on one clean line.

---

## Port Pilot v1.9.2 (build 30) - latest-dev

### Fixed

- **Keyboard no longer covers the shortcut keys** (Android 15 / targetSdk 35): edge-to-edge is now enforced by the OS, so the app lifts its content above the keyboard explicitly (`imePadding`). The toolbar and status row stay visible while typing, as before.
- **Keyboard restores reliably** — tapping the terminal (or the keyboard icon) reopens it again; the new URL-tap detector was swallowing taps on terminal text and is now consumed only when a link is actually hit.
- **Pinch-to-zoom works** — the file list's scroll gesture was consuming two-finger events before the zoom detector; zoom is now handled at the initial pointer pass.
- **The ⋮ menu (Save/Share transcript) is reachable again** — a long `user@host:ip` title pushed it off-screen; the title now truncates so all header actions fit.
- **Remote file editor (pen icon) opens** — the editor was laid out as a zero-height child of the SFTP column and never appeared; it is now a proper full-screen dialog (the transfer drawer got the same fix).
- **Notification permission** — `POST_NOTIFICATIONS` was missing from the manifest, so Android 13+ denied the "Notify when commands finish" toggle without ever showing a dialog. The dialog now appears.
- **Troubleshooting log always writable** — if direct writes to `Documents/portpilot-debug.log` fail under scoped storage, the log falls back to a MediaStore-owned file with the same name in Documents (then to app storage), so diagnostics are never silently lost.

---

## Port Pilot v1.9.1 (build 29) - latest-dev

### Fixed

- **Cloud backup re-enabled** — reinstalls now restore your hosts, settings, snippets and history automatically from your Google device backup. Secrets (passwords, private keys) stay encrypted with the phone's Android Keystore, which is wiped on uninstall — so after a restore you re-enter passwords and re-add keys, but the host list itself comes back. (This offsets the data loss caused by the one-time debug→release signing migration; use the in-app encrypted Backup for full-fidelity restore.)

---

## Port Pilot v1.9.0 (build 28) - latest-dev

**Assets:** app-release.apk (signed with the dedicated release key), app-release.aab (Play Store bundle), app-debug.apk

### Added

- **Command history palette (HIST)** — a new HIST button next to SNIP in the terminal: every command you run (typed at the prompt, snippets, multi-server runs, startup commands) is remembered locally, searchable, and re-insertable at the prompt with one tap (nothing executes until you press ENTER). Includes a Clear action; capped at 200 entries, duplicates collapse to the newest.
- **Notification quick action** — the persistent session notification now shows how many sessions are alive and has a **Disconnect all** button, so you can end every SSH session from the notification shade without opening the app.
- **"Command finished" alerts** — opt-in setting (Connection Defaults → *Notify when commands finish*): when a one-shot command, snippet, or multi-server run completes while Port Pilot is in the background, you get a notification with the first line of output. On Android 13+ the toggle requests the notification permission; alerts never fire while the app is on screen.

### Fixed

- **Flaky credential test** — the tampered-ciphertext test now flips a base64 character deterministically instead of relying on the random IV containing the letter "A".

### Testing

- New unit tests: prompt-command extraction (bash/root/mysql/starship prompts, redirects, `$VAR` preservation, edge cases). Full suite: 141 tests, 141 pass.

---

## Port Pilot v1.8.0 (build 27) - latest-dev

**Assets:** app-release.apk (signed with the dedicated release key), app-release.aab (Play Store bundle), app-debug.apk

### Added

- **Home-screen widget** — "Port Pilot Favorites": up to four favorite hosts with one-tap connect (the app opens straight into the terminal and starts the session). The widget refreshes whenever the host list changes.
- **Remote file editor** — every file row in the SFTP browser has an Edit action: loads the file over SFTP into a monospace editor, with unsaved-changes indicator and Save-back streaming. Guards refuse files over 512 KB and binary content instead of showing hex garbage.
- **SFTP folder upload** — new folder icon in the toolbar: pick a folder from your phone and the whole tree uploads recursively (subdirectories created on the server, clear per-batch toasts). Depth and file-count caps (20 / 5000) prevent runaway walks.
- **SFTP folder download** — a per-row download button on directories pulls the whole remote tree into `/sdcard/Download/<name>`; symlinks are skipped so link loops can never recurse forever.
- **Links in the terminal are tappable** — URLs (and `www.` links) are underlined; tapping one asks Open / Copy first, nothing launches without confirmation.
- **Pinch-to-zoom terminal font** — pinch anywhere in the terminal to resize; PTY resizes are debounced so full-screen apps stay stable.
- **Snippets in the terminal** — a SNIP button next to the keys toolbar lists your saved commands, prompts for `{{variable}}` values, and *types* the command at the prompt without executing it (press ENTER to run — destructive commands are always reviewed).
- **Per-connection terminal overrides** — connection editor → Advanced: font size and color scheme per host (leave on Default for the global setting), plus a free-form Notes field.

### Testing

- New unit tests for terminal URL detection (trailing punctuation trimming, scheme normalization, multi-link lines, false positives). Full suite: 130 tests, 130 pass.

---

## Port Pilot v1.7.1 (build 26) - latest-dev

### Fixed

- **All unit tests now pass (123/123)** — the 4 long-standing `CredentialCipher` test failures are fixed. The crypto core (AES-256-GCM, `enc:v1:` format, tamper detection, IV randomization) is now fully JVM-testable: the key source is injectable (production still uses the hardware-backed Android Keystore key) and the class uses `java.util.Base64` (API 26+) instead of the Android stub. The stored format is unchanged — existing encrypted credentials decrypt exactly as before. No app-behavior changes in this build.

---

## Port Pilot v1.7.0 (build 25) - latest-dev

**Assets:** app-release.apk (signed with the dedicated release key), app-release.aab (Play Store bundle), app-debug.apk

### Added

- **Remote port forwarding (`ssh -R`)** — the server listens on a port and forwards connections back to this device. New tunnel type picker in Settings → Tunnels: **Local**, **Remote**, **SOCKS** — with per-type fields, explanations, and clear errors when the server refuses (e.g. GatewayPorts disabled).
- **Dynamic SOCKS5 proxy (`ssh -D`)** — the device port becomes a full SOCKS5 CONNECT proxy tunneled through SSH; point browsers and apps at `127.0.0.1:<port>`.
- **PuTTY `.ppk` import** — picking a `.ppk` file in the connection form now works (sshj loads it directly, passphrases supported).
- **Import OpenSSH config** — Settings → Data & Storage reads a `~/.ssh/config` file and imports every literal host (HostName/User/Port/IdentityFile), skipping wildcards and duplicates. Credentials are added by editing each imported host.
- **Quick Connect** — a one-tap `user@host:port` dialog on the Hosts screen that saves the host and connects immediately.
- **Host search** — the Hosts list has a search bar filtering by name, host, user, group, or tag.
- **Export private keys** — Settings → SSH Keys → Export saves a generated key as a `.pem` file (with a security warning), so identities survive phone changes.

### Play Store readiness

- **Proper release signing** — release builds are now signed with a dedicated RSA-4096 release keystore injected via CI secrets (the debug keystore is no longer used for release).
- **Android App Bundle** — CI now also builds and publishes `app-release.aab` for Play upload.
- **targetSdk 35** — targets Android 15 (current Play requirement).
- **Cleaner permissions** — removed unused `READ_EXTERNAL_STORAGE` and media-read permissions; only INTERNET, network state, WAKE_LOCK, foreground service, and legacy write (≤ Android 9) remain.
- **`allowBackup=false`** — secrets stay out of cloud backups.
- **Troubleshooting log toggle** — the local debug log (Settings → Data & Storage) can now be switched off, and the file is capped at 2 MB.

### Testing

- New unit tests: OpenSSH config parser (aliases, wildcards, defaults, comments) and PuTTY/OpenSSH key-header detection. Full suite: 122 tests, 118 pass; the 4 failures are the pre-existing Android Keystore JVM environment limitations.

---

## Port Pilot v1.6.0 (build 24) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Added

- **SSH key generator + key manager** — Settings → SSH → SSH Keys generates Ed25519 key pairs entirely on-device, with an optional passphrase (bcrypt_pbkdf + AES-256-CTR, the exact `ssh-keygen` format). The key list shows fingerprints, copies the public key for `~/.ssh/authorized_keys`, and deletes keys. Private keys and passphrases are encrypted at rest with the phone's Android Keystore. In the connection form (SSH Key auth), a new **Use saved key** dropdown loads a saved key with one tap — verified against real OpenSSH `ssh-keygen`.
- **Scrollback search** — a search button in the terminal header opens a find bar over the full scrollback + screen: case-insensitive matching, match counter (`2/17`), previous/next navigation with wrap-around, highlighted matches (the active one underlined), auto-scroll to the current match, and a jump that never yanks you away from history.
- **Terminal color-scheme presets** — Settings → Appearance → Terminal color scheme with 8 schemes: Classic Black (unchanged default), Midnight Blue, Dracula, Solarized Dark, Solarized Light, Monokai, Nord, and Paper White. ANSI palettes are remapped per scheme at render time while 256-color and truecolor output stays untouched, and your choice persists.
- **Save & share terminal transcript** — the terminal header's ⋮ menu can save the full transcript (scrollback + screen) as a `.txt` via the system file picker, or share it through the Android share sheet.

### Testing

- New unit tests: SSH key generation round-trips through sshj's OpenSSH parser (unencrypted + passphrase-protected + wrong-passphrase rejection), scrollback search (visible screen, scrollback, wrap-around, alternate screen, resize reset), and color-scheme resolution/rendering contracts. 113 total tests, 109 pass; the 4 failures are the pre-existing Android Keystore JVM environment limitations.

---

## Port Pilot v1.5.2 (build 23) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **SFTP upload "Permission denied"** — the SFTP browser previously opened at `/`, so uploads into folders like `/home` failed because a normal SSH user cannot write there. It now resolves and opens the logged-in user's real home directory (via SFTP `canonicalize(".")`) on first load and after reconnect.
- **Home button in the SFTP toolbar** — jumps back to the SSH user's home directory from anywhere.
- **Clear upload errors** — failed uploads now show the server reason in the toast (for example `Upload failed: Permission denied`) instead of a generic message, and log the resolved home directory and destination path.

---

## Port Pilot v1.5.1 (build 22) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **SFTP upload reported "Upload failed" even when the transfer could have succeeded** — uploads no longer use sshj's `put()` path, which probes the destination and sends a trailing SFTP `SETSTAT` (chmod/utimes) that many servers reject. Files are now streamed directly with `WRITE|CREAT|TRUNC`, without attribute preservation, and the remote size is verified afterwards.
- **SFTP diagnostics** — upload, download, list, mkdir, rename, delete, and document-picker copies now write detailed success/failure lines (with the server error chain) to `/storage/emulated/0/Documents/portpilot-debug.log`, so any remaining server-side rejection is visible.

---

## Port Pilot v1.5.0 (build 21) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Added

- **Multiple terminal tabs (concurrent SSH sessions)** — each host gets its own live terminal session with an independent screen buffer and scrollback. The scrollable tab strip shows every open session with a connection dot and close button; switching tabs keeps background shells running.
- **SFTP upload** — a new upload button in the SFTP toolbar opens Android's document picker, supports multiple files, uploads them to the current remote directory through the existing SFTP client, refreshes the listing, and reports per-batch success/failure.
- **Known Hosts manager** — Settings → SSH → Known Hosts lists every trusted `host:port`, key type, and SHA-256 fingerprint, with per-host removal and a confirmed "remove all" action.
- **Startup command per connection** — set an optional command in the connection's Advanced options (for example `cd /var/www && tmux attach`); it is sent automatically once the interactive shell starts.
- **Keep screen on in terminal** — new Appearance setting prevents the display from sleeping while the terminal is open.

### Testing

- All terminal tests pass, plus new unit tests for multi-session isolation, SFTP upload path handling, startup command persistence, and keep-screen-on settings (89 total tests, 85 pass; 4 pre-existing Android Keystore JVM tests are environment-only).
- `assembleDebug`, `assembleRelease`, and `lintDebug` all succeed.

---

## Port Pilot v1.4.6 (build 20) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Settings subsections feel "too thick" and buggy** - Command Library, Port Forwarding & Tunnels, and Multi-Server Execution are now inline accordion dropdowns inside Settings instead of navigating to separate full pages. Tap a section to expand it inline with a compact up/down arrow; tap again to collapse. Tighter padding, smaller icons, and a subtle highlight color make the expanded sections feel lightweight instead of clunky.

---
## Port Pilot v1.4.5 (build 19) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Files tab crash without active SSH connection** - the SFTP file browser now uses if/else (instead of early return) for Compose slot-table stability, so opening the Files tab without a connected server reliably shows the empty state instead of crashing. All `state.path` accesses are null-safe and SFTP operations are guarded behind connection checks. SFTP content extracted to a separate composable for additional stability.
- **Command Library crash** - settings subsection pages now use if/else instead of early return for Compose slot-table stability.
- **Settings gear icon** - replaced with a clean, recognizable gear/cog icon that renders correctly in the launcher and bottom nav.
- **Modernized settings subsections** - Command Library, Port Forwarding & Tunnels, and Multi-Server Execution pages now use a consistent production-level design system: header cards with descriptions, section cards with rounded corners, filled buttons, status chips, selected-state highlighting, and modern empty states.

---
## Port Pilot v1.4.4 (build 18) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Files tab crash without SSH connection** - the SFTP file browser now shows a friendly empty state instead of crashing when opened without an active connection. All `state.path` accesses are null-safe, and SFTP operations are guarded behind connection checks.
- **Settings gear icon** - replaced with a clean, recognizable gear/cog icon that renders correctly in the launcher and bottom nav.
- **Modernized settings subsections** - Command Library, Port Forwarding & Tunnels, and Multi-Server Execution pages now use a consistent production-level design system: header cards with descriptions, section cards with rounded corners, filled buttons, status chips, selected-state highlighting, and modern empty states.

---

## Port Pilot v1.4.2 (build 16) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Settings gear icon** - replaced with a clean, recognizable gear/cog icon that renders correctly in the launcher and bottom nav.
- **Modernized settings subsections** - Command Library, Port Forwarding & Tunnels, and Multi-Server Execution pages now use a consistent production-level design system: header cards with descriptions, section cards with rounded corners, filled buttons, status chips, selected-state highlighting, and modern empty states.

---

## Port Pilot v1.4.1 (build 15) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Terminal leaves empty space at the top when the keyboard closes** - auto-scroll now re-anchors the cursor to the bottom whenever the terminal viewport size changes (keyboard open/close, rotation, font size), so the screen refills with content instead of stranding lines above the keyboard with a gap above them.

---

## Port Pilot v1.4.0 (build 14) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Changed

- **Settings restructured** - the bottom navigation bar is no longer crowded. Snippets (Command Library), Port Forwarding & Tunnels, and Multi-Server Execution are now inside Settings as clickable section cards, each opening its own page with a back button to return to the main Settings screen.
- **Polished Settings** - professional production-ready look with section cards, consistent rows, dropdowns, switches, copy terminal, export/import connections, clear data, about, and open-source licenses.
- **New app icon** - adaptive terminal-window launcher icon with traffic-light dots, live session indicator, cyan prompt and green cursor block, plus a monochrome themed-icon layer.
- **Version bump** - `versionCode = 14`, `versionName = "1.4.0"`.

---
## Release `latest-dev` (rolling)

`latest-dev` is a rolling release tag. Every push to `main` rebuilds and republishes the APKs under this same tag, so the latest successful CI run is always what you download.

---

## Port Pilot v1.3.9 (build 13) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Added

- **Scrollback history in the terminal** - lines that scroll off the screen are kept (up to 5,000) and rendered above the live screen, so earlier command output is no longer lost. Scroll up to read history; the view stops following new output while you read and shows a "jump to latest" button. New output does not yank you back while reading.
- **Copy terminal** - new copy button in the terminal header copies the whole transcript (history + visible screen); terminal rows are also selectable with long-press.
- **Arrow / Home / End keys** in the shortcut bar (↑ ↓ ← → ESC TAB CTRL+C/D/L/Z BS DEL) as a single compact horizontally scrollable row that can be hidden with "Hide keys".
- **"A−" / "A+" font buttons** replace the confusing icons; terminal rows use a consistent monospace line height.
- **Persistent terminal session** - the terminal model, scrollback and shell now live in the ViewModel, so switching tabs, rotating the device, or backgrounding the app does not destroy the session or lose output; output keeps arriving while you are on another tab. Reconnecting a host automatically restarts its previous terminal session.
- **PTY matches the phone viewport** - the terminal grid and remote PTY are sized to the measured viewport width/rows and resized (SIGWINCH) when the keyboard opens/closes or font size changes, instead of wrapping everything at 80 columns.

### Fixed

- **App icon was blank/empty** - replaced with a new adaptive launcher icon: navy-to-teal gradient background, terminal window with traffic-light dots, live green session indicator, cyan `>` prompt and green cursor block, plus a monochrome layer for themed icons.
- **Hard-to-read ANSI colors on black** - dim ANSI 30-37 colors (dark blue/green/black) are rendered in brighter readable equivalents (parser palette unchanged).
- **Cursor placement** - the cursor is now drawn as an inverted block on the actual cursor cell instead of an absolutely positioned overlay that drifted with scrolling.
- **Enter / Done / Go** on the soft/hardware keyboard submits the typed command.
- **Shortcut key toolbar took two rows** - now a single compact row.
- **Disconnect / edit / delete host / clear data** now close the terminal shell cleanly.

### Changed

- **Version bump** - `versionCode = 13`, `versionName = "1.3.9"`.

---

## Port Pilot v1.3.8 (build 12) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Terminal scrolled the cursor row to the top, hiding command output above it** - auto-scroll now keeps the cursor row at the bottom of the viewport so the echo, command output, and new prompt remain visible.
- **Cramped terminal while typing** - the shortcut key toolbar is hidden while the on-screen keyboard is open, giving the terminal more rows.

### Changed

- **Version bump** - `versionCode = 12`, `versionName = "1.3.8"`.

---

## Port Pilot v1.3.7 (build 11) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Terminal input was sent but never reached the remote shell** - shell writes now run on a dedicated single-thread writer dispatcher instead of the main thread, and write failures are logged instead of being silently swallowed by `runCatching`.
- Added diagnostics for shell send/close/reader end so missing-session or closed-session sends are visible in logcat.

### Changed

- **Version bump** - `versionCode = 11`, `versionName = "1.3.7"`.

---

## Port Pilot v1.3.6 (build 10) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Terminal did not follow new output** - the terminal list always stayed scrolled to row 0, so once the cursor moved below the visible rows (each 80-column row can wrap on a phone screen), new prompt/output appeared off-screen. The terminal now scrolls to keep the cursor row visible as output arrives.

### Changed

- **Version bump** - `versionCode = 10`, `versionName = "1.3.6"`.

---

## Port Pilot v1.3.5 (build 9) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Invisible terminal text in Light theme** - terminal rows used `MaterialTheme.colorScheme.onSurface` as the default foreground, which is near-black in Light theme and was drawn on the black terminal background. Default terminal text is now always the light terminal foreground (`#E2E8F0`) regardless of app theme.

### Changed

- **Version bump** - `versionCode = 9`, `versionName = "1.3.5"`.

---

## Port Pilot v1.3.4 (build 8) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Terminal showed no output and ignored input responses** - `TerminalModel.updateScreen()` published a list of the same mutable `TerminalCell` objects that the parser mutates in place. Because the old and new snapshots compared equal, the `StateFlow` never emitted and the Compose terminal view stayed frozen on an empty screen even though the interactive shell was connected. `updateScreen()` now publishes deep-copied snapshots, and initial screen state is a deep copy as well.
- **Duplicate typed characters** - removed local echo in `TerminalScreen`; the remote PTY already echoes input.

### Changed

- Added `ShellPTY` RX/TX info logs for easier terminal diagnostics.
- **Version bump** - `versionCode = 8`, `versionName = "1.3.4"`.

---

## Port Pilot v1.3.3 (build 7) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Interactive shell stuck on "Not connected"** - the shell reader thread was created with `kotlin.concurrent.thread(...)`, which starts the thread by default, and then `.start()` was called on it again. That threw `IllegalThreadStateException`, which the `startShell` catch block treated as a shell startup failure, removed the live shell session, and reported `onStarted(false)` even though the SSH shell had already started. Removed the duplicate `.start()` call and added cleanup of the started session on any later error.

### Changed

- **Version bump** - `versionCode = 7`, `versionName = "1.3.3"`.

---

## Port Pilot v1.3.2 (build 6) - latest-dev

**Assets:** app-debug.apk, app-release.apk

### Fixed

- **Interactive shell now starts reliably** - removed the redundant `setEnvVar("TERM", ...)` call after PTY allocation. OpenSSH rejects environment requests unless `AcceptEnv` includes `TERM`, which made sshj throw `ConnectionException: Request failed` and the terminal show "Failed to start interactive shell." The PTY request already carries the terminal type, so the shell now starts normally.
- **Terminal input now submits commands** - the keyboard Send action and send button append a carriage return to the entered command; the Enter shortcut sends `\r` instead of `\r\n`.
- **Settings now change real app behavior** (not just persisted values):
  - **Terminal font size** - Small / Medium / Large immediately sets the terminal font size (12 / 14 / 18 pt); the +/- buttons still fine-tune locally.
  - **Default terminal type (TERM)** - passed to the PTY allocation for the interactive shell and to `runCommand`; the terminal status line shows the active type.
  - **Host key checking** - `Ask on first connect` (trust prompt), `Always accept` (auto-trust and remember the key), and `Always reject` (refuse unknown/changed keys) are now enforced by the SSH verifier.
  - **Keep-alive interval** - applied to the sshj connection keep-alive (0 disables), so dead connections are detected and dropped.
  - **Connect timeout** and **Auto-reconnect** - used as defaults for new connections in the Add Connection form; auto-reconnect is also a per-connection switch in the form.
  - **Auto-reconnect actually works** - a watcher detects when the SSH transport drops, shows "Connection lost. Reconnecting.", retries up to the connection's max attempts, reconnects with a fresh client, and restarts stats monitoring. The terminal restarts its interactive shell after reconnecting.
- **Number settings text fields** - typing multi-digit values (for example 30 or 120) no longer gets clamped/reset on each keystroke.
- **Dead Settings actions implemented**:
  - **Export connections** writes a JSON file through the system file picker.
  - **Import connections** restores connections from an exported file (credentials must be re-entered).
  - **Clear all data** asks for confirmation, disconnects sessions, and clears connections, host keys, snippets, alerts, AI configuration, and settings.
  - **Send feedback** opens the project's GitHub Issues page.
  - **Open source licenses** shows the bundled third-party libraries and their licenses.
  - **Version** reads the real build version (`BuildConfig`).

### Changed

- **Version bump** - `versionCode = 6`, `versionName = "1.3.2"`.

---

## Port Pilot v1.3.1 (build 5) - latest-dev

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
