#!/usr/bin/env bash
# Mosh Phase 1: cross-compile the mosh-client binary for Android
# (arm64-v8a + x86_64) with the NDK, statically linked against libc++,
# stripped, and packaged as jniLib-style libmoshclient.so binaries.
# See docs/mosh-feasibility.md.
#
# Usage: ANDROID_NDK=/path/to/ndk ./scripts/build-mosh-android.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$ROOT/build/mosh-android"
NDK="${ANDROID_NDK:-${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}}"
if [ -z "$NDK" ] || [ ! -d "$NDK" ]; then
  echo "ERROR: set ANDROID_NDK to an NDK directory (e.g. \$ANDROID_HOME/ndk/26.x)" >&2
  exit 1
fi
API=26
export ANDROID_NDK_ROOT="$NDK"

fetch() { # url, expected-dir
  local url="$1" dir="$2"
  local tarball="$WORK/$(basename "$url")"
  if [ ! -d "$WORK/$dir" ]; then
    echo "-- downloading $(basename "$url")"
    curl -fsSL -o "$tarball" "$url"
    tar -C "$WORK" -xf "$tarball"
  fi
}

build_one_abi() {
  local ABI="$1"
  local TRIPLE HOST TOOLCHAIN CC CXX PREFIX OUTABI
  local OPENSSL_TARGET
  case "$ABI" in
    arm64-v8a)  TRIPLE=aarch64-linux-android; HOST=aarch64-unknown-linux-android; OPENSSL_TARGET=android-arm64 ;;
    x86_64)     TRIPLE=x86_64-linux-android;  HOST=x86_64-unknown-linux-android;  OPENSSL_TARGET=android-x86_64 ;;
    *) echo "unsupported ABI $ABI" >&2; return 1 ;;
  esac
  TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
  CC="$TOOLCHAIN/${TRIPLE}${API}-clang"
  CXX="$TOOLCHAIN/${TRIPLE}${API}-clang++"
  export CC CXX
  export PATH="$TOOLCHAIN:$PATH"

  PREFIX="$WORK/prefix-$ABI"
  OUTABI="$WORK/out/$ABI"
  mkdir -p "$PREFIX" "$OUTABI"
  echo "== ABI $ABI =="

  # ---------------------------------------------------------------- OpenSSL
  local OPENSSL_VER=3.3.1
  fetch "https://github.com/openssl/openssl/releases/download/openssl-$OPENSSL_VER/openssl-$OPENSSL_VER.tar.gz" "openssl-$OPENSSL_VER"
  if [ ! -f "$PREFIX/lib/libcrypto.a" ]; then
    echo "-- building openssl $OPENSSL_VER"
    (cd "$WORK/openssl-$OPENSSL_VER" &&
      ./Configure $OPENSSL_TARGET -D__ANDROID_API__=$API no-shared no-tests \
        --prefix="$PREFIX" --openssldir="$PREFIX/ssl" >/dev/null &&
      make clean >/dev/null 2>&1 || true
      make -j"$(nproc)" build_libs >/dev/null &&
      make install_sw >/dev/null)
  fi

  # ---------------------------------------------------------------- protobuf
  local PROTOBUF_VER=3.21.12
  fetch "https://github.com/protocolbuffers/protobuf/releases/download/v21.12/protobuf-cpp-$PROTOBUF_VER.tar.gz" "protobuf-$PROTOBUF_VER"
  if [ ! -f "$PREFIX/lib/libprotobuf.a" ]; then
    echo "-- building protobuf $PROTOBUF_VER"
    cmake -S "$WORK/protobuf-$PROTOBUF_VER" -B "$WORK/protobuf-build-$ABI" \
      -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
      -DANDROID_ABI=$ABI -DANDROID_PLATFORM=android-$API \
      -DCMAKE_INSTALL_PREFIX="$PREFIX" \
      -Dprotobuf_BUILD_TESTS=OFF -Dprotobuf_BUILD_PROTOC_BINARIES=OFF \
      -Dprotobuf_BUILD_SHARED_LIBS=OFF -DABSL_PROPAGATE_CXX_STD=ON >/dev/null
    cmake --build "$WORK/protobuf-build-$ABI" -j"$(nproc)" >/dev/null
    cmake --install "$WORK/protobuf-build-$ABI" >/dev/null
  fi

  # ---------------------------------------------------------------- ncurses
  local NCURSES_VER=6.4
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
    # mosh includes <curses.h> without the ncursesw/ prefix
    cp -f "$PREFIX/include/ncursesw/"*.h "$PREFIX/include/" 2>/dev/null || true
  fi
  # Guarantee the plain-name archive mosh links against (-ltinfo): widec
  # builds name the termlib libtinfow (or merge it into libncursesw).
  if [ ! -e "$PREFIX/lib/libtinfo.a" ]; then
    if [ -e "$PREFIX/lib/libtinfow.a" ]; then
      cp "$PREFIX/lib/libtinfow.a" "$PREFIX/lib/libtinfo.a"
    else
      cp "$PREFIX/lib/libncursesw.a" "$PREFIX/lib/libtinfo.a"
    fi
  fi

  # ---------------------------------------------------------------- mosh
  local MOSH_VER=1.4.0
  fetch "https://github.com/mobile-shell/mosh/releases/download/mosh-$MOSH_VER/mosh-$MOSH_VER.tar.gz" "mosh-$MOSH_VER"
  echo "-- building mosh $MOSH_VER"
  rm -rf "$WORK/mosh-build-$ABI"
  mkdir -p "$WORK/mosh-build-$ABI"
  (cd "$WORK/mosh-build-$ABI" &&
    PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig" \
    CPPFLAGS="-I$PREFIX/include" \
    LDFLAGS="-L$PREFIX/lib -static-libstdc++" \
    LIBS="-llog" \
    ../mosh-$MOSH_VER/configure --host=$HOST --prefix="$OUTABI" --with-crypto-library=openssl \
      > "$WORK/mosh-configure-$ABI.log" 2>&1) \
  || { echo "-- configure failed; tail of log:"; tail -40 "$WORK/mosh-configure-$ABI.log"; exit 1; }
  # Full top-level build: subdirectory libs (crypto, network) plus generated
  # version.h and protobuf sources come from here.
  make -C "$WORK/mosh-build-$ABI" -j"$(nproc)" >/dev/null
  cp "$WORK/mosh-build-$ABI/src/frontend/mosh-client" "$OUTABI/libmoshclient.so"
  "$TOOLCHAIN/llvm-strip" "$OUTABI/libmoshclient.so"
  # Must not depend on libc++_shared.so — the app cannot ship it for exec use.
  if "$TOOLCHAIN/llvm-readelf" -d "$OUTABI/libmoshclient.so" | grep -q "libc\\+\\+_shared"; then
    echo "ERROR: libmoshclient.so depends on libc++_shared.so" >&2
    exit 1
  fi
  echo "-- $ABI done: $(file "$OUTABI/libmoshclient.so" | cut -d, -f1,2)"
}

for ABI in arm64-v8a x86_64; do
  build_one_abi "$ABI"
done

echo "== result =="
ls -la "$WORK"/out/*/libmoshclient.so
echo "Spike OK"
