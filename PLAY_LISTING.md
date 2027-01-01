# Play Store listing — Port Pilot

Ready-to-paste listing content. Suggested assets: use screenshots from your own phone
(Hosts list, terminal, SFTP, tunnels, settings) — Play wants real UI captures.

---

## App title (30 chars max)

```
Port Pilot — SSH & SFTP Client
```

## Short description (80 chars max)

```
Fast, private SSH terminal, SFTP files, tunnels & key manager. No account needed.
```

## Full description

```
Port Pilot is a fast, privacy-first SSH client for Android. Manage servers, run commands, and move files — all from your phone. No account, no tracking: everything stays on your device.

■ TERMINAL THAT FEELS RIGHT
• Multiple live sessions with tab switching — keep every host open at once
• Direct keyboard input with Ctrl, arrows, Home/End, PgUp/PgDn and an extra-keys toolbar — nano, vim and htop just work
• Scrollback search with highlighted matches
• 8 color schemes, adjustable font size, keep-screen-on
• Save or share the full terminal transcript as text

■ SFTP FILE MANAGER
• Browse, upload, download, rename, delete, change permissions
• Starts in your real home directory; clear error messages when a server refuses a transfer

■ SECURITY FIRST
• Generate Ed25519 SSH keys on-device (optional passphrase, real OpenSSH format)
• Key manager with copyable public key, export, and one-tap use in connections
• PuTTY .ppk import and key file picker
• Host key verification with a known-hosts manager
• Passwords & keys encrypted with Android Keystore (AES-256-GCM)
• App lock with fingerprint/PIN and auto-lock

■ POWER FEATURES
• Local (ssh -L), remote (ssh -R) and dynamic SOCKS5 (ssh -D) port forwarding
• Jump hosts (bastion) and SOCKS/HTTP proxies
• Snippets: save commands with variables, run anywhere
• Multi-server execution: run one command on many hosts at once
• Auto-reconnect and keep-alive

■ MONITORING & MORE
• Live server stats: CPU, RAM, disk, load, network
• Docker container & image management
• Alert rules with thresholds
• Encrypted backups: export/import everything as an encrypted file
• Import ~/.ssh/config and PuTTY setups

■ OPEN & HONEST
• Open source: https://github.com/KohirLyakajiNikhil/port-pilot
• No ads, no analytics, no account required

Get your servers in your pocket. Download Port Pilot now.
```

## Data safety answers (Play Console)

- Data collected: **No** (no analytics/crash reporting SDKs are included)
- Data shared: **No**
- Security practices: data encrypted in transit (SSH), no data deleted on uninstall needed to declare (all local)
- Privacy policy URL: host `docs/privacy-policy.md` (e.g. enable GitHub Pages, or paste the raw GitHub URL)

## Content rating

Questionnaire: Utilities/Tools, no user-generated content, no ads → Everyone / 3+.

## Release setup checklist

1. Play Console → Create app → Internal testing track
2. Upload `app-release.aab` from the latest-dev release
3. Enroll in **Play App Signing** (recommended when Play asks; keep the upload keystore safe)
4. Store listing: paste title/descriptions, add screenshots + 1024×500 feature graphic
5. App content: privacy policy URL, data safety, content rating, target audience
6. Roll out to internal testers first, then closed → production
