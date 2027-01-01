# Port Pilot — Privacy Policy

_Last updated: January 1, 2027_

Port Pilot is an offline-first SSH client. **We do not collect, transmit, sell, or share any personal data.** There is no Port Pilot account, no analytics, no advertising, and no tracking.

## What the app stores (on your device only)

- **Connections** (host, port, username) and your saved credentials. Passwords, private keys, key passphrases, and proxy/jump credentials are encrypted with AES-256-GCM using a key held in the Android Keystore before they are written to app-private storage.
- **Generated SSH keys**. Keys you create in the app are generated on-device and stored encrypted the same way.
- **Trusted server host keys** and app settings (theme, font, color scheme, etc.).
- **Optional troubleshooting log**. When enabled in Settings → Data & Storage, the app writes a local log file to `/storage/emulated/0/Documents/portpilot-debug.log`. It never leaves your device unless you manually share it.

## What leaves your device

- Only what is technically required for an SSH client to work: your SSH connection to the servers **you** configure. The app connects directly from your phone to your server; no data passes through any server operated by the developer.
- **Optional file transfers and sharing** (exporting a connection backup or a terminal transcript) go only to destinations you choose with the Android file/share pickers.

## Permissions

- **Internet / Network state** — required to connect to SSH servers.
- **Foreground service / Wake lock** — keeps SSH sessions alive while the app is in the background.
- **Legacy external storage (Android 9 and below only)** — used solely for the optional local troubleshooting log.

## Backups

Cloud backups of the app are disabled (`allowBackup=false`). Use the built-in encrypted backup/export features if you want to move data between devices yourself.

## Children

The app is not directed at children under 13 and contains no age-restricted content.

## Contact

Questions about this policy: open an issue at https://github.com/KohirLyakajiNikhil/port-pilot/issues
