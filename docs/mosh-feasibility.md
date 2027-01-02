# Mosh support — feasibility research

_Status: research only, January 2027. No code has been written for this feature._

## Why Mosh matters

[Mosh](https://mosh.org) (mobile shell) is built for exactly Port Pilot's audience — phones
on mobile networks:

- Survives roaming (Wi-Fi ↔ LTE), IP changes, and long sleeps without dropping the session.
- Instant local echo prediction makes typing feel responsive even on 300+ ms RTT links.
- UDP-based session stays alive for days; SSH is only used for a ~2 second bootstrap.

Both market leaders have it: Termius includes Mosh in its free tier, and ConnectBot added
Mosh support. This is Port Pilot's single biggest parity gap.

## How Mosh works (and why it's a big lift)

1. **Bootstrap over SSH** — the client runs `mosh-server new` on the remote host via a
   normal SSH session; the server replies with a session key and a UDP port (default
   60000–61000).
2. **SSP protocol over UDP** — the real session then runs over UDP between the mosh client
   and mosh-server, encrypted with the session key (AES-128, OCB or AEAD). SSH is no longer
   involved.
3. **Prediction engine** — the client speculatively echoes keystrokes locally.

The client is native C++ (needs protobuf, OpenSSL, ncurses). There is no JVM/Android
implementation of SSP.

## Options considered

### Option A — bundle a natively-compiled mosh client (recommended path)
- Cross-compile `mosh` 1.4.0 with the Android NDK (aarch64 + x86_64). This is proven:
  Termux ships exactly this build; build recipes exist (OpenSSL, protobuf, ncurses all have
  NDK-friendly builds).
- Ship the client as a bundled executable (jniLibs `libmosh.so` + exec wrapper) and drive it
  from a PTY bridge into Port Pilot's existing `TerminalModel` — the renderer/parser we
  already have is the hard part and it's done.
- SSH bootstrap can reuse our existing sshj `executeCommand` (`mosh-server new …`), so the
  flow is: connect via SSH → run `mosh-server new` → parse `MOSH CONNECT <port> <key>` →
  spawn bundled mosh client pointed at the UDP port → pipe its stdin/stdout into the
  terminal model.
- **Licensing:** mosh is GPL-3.0. Port Pilot's repo is public, so shipping the unmodified
  binary with source links + license notice is compliant.
- **Server requirement:** the user must have `mosh` installed on the host (same as Termius)
  and UDP 60000–61000 open. We detect `mosh-server` absence and show a clear message.
- **Effort estimate:** 2–4 weeks. Hard parts: NDK build matrix in CI (adds ~10 min/build,
  needs NDK caching), the exec-bundle mechanics on Android 10+ (W^X: executables must live
  in `jniLibs`, not `files/`), and prediction-latency tuning of the PTY bridge.

### Option B — implement SSP in Kotlin
- No native code, cleanest integration… but SSP + OCB/AEAD + state synchronization is
  a multi-month protocol reimplementation with real security risk. **Not viable.**

### Option C — hybrid: keep SSH, add roaming-friendly resilience only
- Cheaper "80%" alternative: more aggressive keep-alive, TCP reconnect with shell restore
  (tmux/screen hints), which we partially have (auto-reconnect). Doesn't survive network
  switches mid-session. **Not a substitute, but already shipped.**

## Phase 0 result: PASSED (2027-01-02)

`scripts/build-mosh-android.sh` + `.github/workflows/mosh-spike.yml` (manual dispatch)
cross-compile **mosh-client 1.4.0 for aarch64** in CI. Verified output:

```
ELF 64-bit LSB pie executable, ARM aarch64, interpreter /system/bin/linker64,
for Android 26, built by NDK r30 — 12.3 MB unstripped (strip → ~4 MB)
```

Recipe notes (all captured in the script):
- OpenSSL `android-arm64` target requires `ANDROID_NDK_ROOT` exported (it otherwise
  looks for the removed gcc wrappers).
- protobuf 3.21.12 cross-built via CMake toolchain file; host `protoc` (apt) generates
  mosh's messages. The GitHub release tarball is named `protobuf-cpp-3.21.12.tar.gz`
  (not `protobuf-cpp-21.12…`).
- ncurses 6.4 widec: headers land in `include/ncursesw/` (flatten for mosh's plain
  `<curses.h>`), the termlib is `libtinfow` (alias to `libtinfo`), and
  `install.libs install.includes` is the safe install target (full `make install`
  strips cross binaries with the host `strip` and fails).
- mosh needs `-llog` at link time (protobuf's default log handler uses
  `__android_log_write`).
- The continuation gate is OPEN: the remaining plan is Phase 1 (exec-bundle via
  jniLibs + PTY bridge into TerminalModel behind a per-host "Use Mosh" toggle,
  bootstrap via our sshj `executeCommand`: `mosh-server new` → parse
  `MOSH CONNECT <port> <key>` → spawn mosh-client with `MOSH_KEY`) and Phase 2
  (fallback to SSH, flaky-network QA, size/battery tuning).
