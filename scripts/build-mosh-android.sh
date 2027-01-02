#!/usr/bin/env bash
# Mosh Phase 0 spike: cross-compile the mosh-client binary for Android
# (aarch64) with the NDK. Kill/continue gate for real Mosh support —
# see docs/mosh-feasibility.md.
#
# Builds, in order: OpenSSL → protobuf → ncurses → mosh, all for aarch64,
# into build/mosh-android/. Produces build/mosh-android/out/mosh-client.
#
# Usage: ANDROID_NDK=/path/to/ndk ./scripts/build-mosh-android.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$ROOT/build/mosh-android"
PREFIX="$WORK/prefix"
OUT="$WORK/out"
mkdir -p "$WORK" "$PREFIX" "$OUT"

NDK="${ANDROID_NDK:-${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}}"
if [ -z "$NDK" ] || [ ! -d "$NDK" ]; then
  echo "ERROR: set ANDROID_NDK to an NDK directory (e.g. \$ANDROID_HOME/ndk/26.x)" >&2
  exit 1
fi
API=26
ABI=arm64-v8a
TRIPLE=aarch64-linux-android
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
CC="$TOOLCHAIN/${TRIPLE}${API}-clang"
CXX="$TOOLCHAIN/${TRIPLE}${API}-clang++"
HOST=aarch64-unknown-linux-android
export CC CXX
export PATH="$TOOLCHAIN:$PATH"
# OpenSSL's android targets locate the NDK toolchain through ANDROID_NDK_ROOT.
export ANDROID_NDK_ROOT="$NDK"

echo "== mosh-android spike: NDK=$NDK ABI=$ABI API=$API =="

fetch() { # url, expected-dir
  local url="$1" dir="$2"
  local tarball="$WORK/$(basename "$url")"
  if [ ! -d "$WORK/$dir" ]; then
    echo "-- downloading $(basename "$url")"
    curl -fsSL -o "$tarball" "$url"
    tar -C "$WORK" -xf "$tarball"
  fi
}

# ---------------------------------------------------------------- OpenSSL
OPENSSL_VER=3.3.1
fetch "https://github.com/openssl/openssl/releases/download/openssl-$OPENSSL_VER/openssl-$OPENSSL_VER.tar.gz" "openssl-$OPENSSL_VER"
if [ ! -f "$PREFIX/lib/libcrypto.a" ]; then
  echo "-- building openssl $OPENSSL_VER"
  (cd "$WORK/openssl-$OPENSSL_VER" &&
    ./Configure android-arm64 -D__ANDROID_API__=$API no-shared no-tests \
      --prefix="$PREFIX" --openssldir="$PREFIX/ssl" >/dev/null &&
    make -j"$(nproc)" build_libs >/dev/null &&
    make install_sw >/dev/null)
fi

# ---------------------------------------------------------------- protobuf
PROTOBUF_VER=3.21.12
fetch "https://github.com/protocolbuffers/protobuf/releases/download/v21.12/protobuf-cpp-$PROTOBUF_VER.tar.gz" "protobuf-$PROTOBUF_VER"
if [ ! -f "$PREFIX/lib/libprotobuf.a" ]; then
  echo "-- building protobuf $PROTOBUF_VER"
  cmake -S "$WORK/protobuf-$PROTOBUF_VER" -B "$WORK/protobuf-build" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=$ABI -DANDROID_PLATFORM=android-$API \
    -DCMAKE_INSTALL_PREFIX="$PREFIX" \
    -Dprotobuf_BUILD_TESTS=OFF -Dprotobuf_BUILD_PROTOC_BINARIES=OFF \
    -Dprotobuf_BUILD_SHARED_LIBS=OFF -DABSL_PROPAGATE_CXX_STD=ON >/dev/null
  cmake --build "$WORK/protobuf-build" -j"$(nproc)" >/dev/null
  cmake --install "$WORK/protobuf-build" >/dev/null
fi

# ---------------------------------------------------------------- ncurses
NCURSES_VER=6.4
fetch "https://ftp.gnu.org/gnu/ncurses/ncurses-$NCURSES_VER.tar.gz" "ncurses-$NCURSES_VER"
if [ ! -f "$PREFIX/lib/libncursesw.a" ]; then
  echo "-- building ncurses $NCURSES_VER"
  (cd "$WORK/ncurses-$NCURSES_VER" &&
    ./configure --host=$HOST --prefix="$PREFIX" --enable-widec --without-cxx \
      --without-cxx-binding --without-ada --disable-db-install \
      --with-default-terminfo-dir=/etc/terminfo >/dev/null &&
    make -j"$(nproc)" >/dev/null &&
    make install.libs install.includes >/dev/null) ||
  { echo "-- ncurses install failed"; ls -la "$WORK/ncurses-$NCURSES_VER/lib" 2>/dev/null; exit 1; }
  # Diagnostics + belt-and-braces: copy static libs straight from the build
  # tree in case install.libs skipped the termlib.
  echo "-- ncurses build-tree libs:"; ls -la "$WORK/ncurses-$NCURSES_VER/lib" 2>/dev/null || true
  for f in "$WORK/ncurses-$NCURSES_VER/lib/"lib*.a; do
    [ -e "$f" ] && cp -f "$f" "$PREFIX/lib/"
  done
  # mosh includes <curses.h> without the ncursesw/ prefix
  cp -f "$PREFIX/include/ncursesw/"*.h "$PREFIX/include/" 2>/dev/null || true
  # Guarantee the plain-name archives mosh links against (-ltinfo).
  if [ ! -e "$PREFIX/lib/libtinfo.a" ]; then
    if [ -e "$PREFIX/lib/libtinfow.a" ]; then
      cp "$PREFIX/lib/libtinfow.a" "$PREFIX/lib/libtinfo.a"
    else
      cp "$PREFIX/lib/libncursesw.a" "$PREFIX/lib/libtinfo.a"
    fi
  fi
  echo "-- prefix libs:"; ls -la "$PREFIX/lib"
fi

# ---------------------------------------------------------------- mosh
MOSH_VER=1.4.0
fetch "https://github.com/mobile-shell/mosh/releases/download/mosh-$MOSH_VER/mosh-$MOSH_VER.tar.gz" "mosh-$MOSH_VER"
echo "-- building mosh $MOSH_VER"
mkdir -p "$WORK/mosh-build"
(cd "$WORK/mosh-build" &&
  PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig" \
  CPPFLAGS="-I$PREFIX/include" \
  LDFLAGS="-L$PREFIX/lib" \
  LIBS="-llog" \
  ../mosh-$MOSH_VER/configure --host=$HOST --prefix="$OUT" --with-crypto-library=openssl \
    > "$WORK/mosh-configure.log" 2>&1) \
  || { echo "-- configure failed; tail of log:"; tail -40 "$WORK/mosh-configure.log"; exit 1; }
# Full top-level build: subdirectory libs (crypto, network) plus generated
# version.h and protobuf sources come from here — building src/frontend
# alone leaves them missing.
make -C "$WORK/mosh-build" -j"$(nproc)" >/dev/null
cp "$WORK/mosh-build/src/frontend/mosh-client" "$OUT/mosh-client"

echo "== result =="
file "$OUT/mosh-client"
ls -la "$OUT/mosh-client"
echo "Spike OK: $OUT/mosh-client"
