#!/usr/bin/env bash
# Builds a static arm64 tcpdump for Android from the official tcpdump and libpcap release tarballs.
# Output: app/src/main/jniLibs/arm64-v8a/libtcpdump.so (the .so name makes Android extract it to nativeLibraryDir).
#
# Every tarball must pass at least one check before anything is unpacked:
#   1. its SHA-256 matches a pin in tools/tcpdump-sources.sha256, or
#   2. its detached .sig verifies with gpg against a key already in your keyring
#      (import The Tcpdump Group's release signing key yourself; this script never fetches keys).
#
# Requires: ANDROID_NDK_HOME (r26 or newer), curl, tar, make, sha256sum; gpg for check 2.
set -euo pipefail

TCPDUMP_VERSION="${TCPDUMP_VERSION:-4.99.5}"
LIBPCAP_VERSION="${LIBPCAP_VERSION:-1.10.5}"
API_LEVEL=29
TARGET="aarch64-linux-android"
BASE_URL="https://www.tcpdump.org/release"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PINS="$ROOT/tools/tcpdump-sources.sha256"
OUT="$ROOT/app/src/main/jniLibs/arm64-v8a/libtcpdump.so"

die() { echo "build-tcpdump: $*" >&2; exit 1; }

[[ -n "${ANDROID_NDK_HOME:-}" ]] || die "set ANDROID_NDK_HOME to an Android NDK (r26 or newer)"
[[ "$TCPDUMP_VERSION" =~ ^4\.99\.[0-9]+$ ]] || die "TCPDUMP_VERSION must be 4.99.x"
[[ "$LIBPCAP_VERSION" =~ ^1\.10\.[0-9]+$ ]] || die "LIBPCAP_VERSION must be 1.10.x"

case "$(uname -s)" in
    Linux) HOST_TAG="linux-x86_64" ;;
    Darwin) HOST_TAG="darwin-x86_64" ;;
    *) die "unsupported build host $(uname -s)" ;;
esac
TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST_TAG"
[[ -x "$TOOLCHAIN/bin/clang" ]] || die "no NDK clang under $TOOLCHAIN"

export CC="$TOOLCHAIN/bin/${TARGET}${API_LEVEL}-clang"
export AR="$TOOLCHAIN/bin/llvm-ar"
export RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
export STRIP="$TOOLCHAIN/bin/llvm-strip"

WORK="$(mktemp -d)"
trap 'rm -rf -- "$WORK"' EXIT

sha256_of() {
    if command -v sha256sum >/dev/null; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi
}

# Downloads one tarball and its signature, then refuses to continue unless a pin or the signature checks out.
# @param $1 file name, e.g. tcpdump-4.99.5.tar.xz
fetch_verified() {
    local name="$1" file="$WORK/$1" actual pinned
    curl --fail --silent --show-error --location --proto '=https' --tlsv1.2 -o "$file" "$BASE_URL/$name"
    curl --fail --silent --show-error --location --proto '=https' --tlsv1.2 -o "$file.sig" "$BASE_URL/$name.sig" || true
    actual="$(sha256_of "$file")"
    pinned="$(grep -E "^[0-9a-f]{64}  $name\$" "$PINS" 2>/dev/null | cut -d' ' -f1 || true)"
    if [[ -n "$pinned" ]]; then
        [[ "$pinned" == "$actual" ]] || die "$name SHA-256 $actual does not match the pin $pinned"
        echo "build-tcpdump: $name matches its pinned SHA-256"
    elif command -v gpg >/dev/null && [[ -s "$file.sig" ]] && gpg --batch --verify "$file.sig" "$file" 2>/dev/null; then
        echo "build-tcpdump: $name signature verified; consider pinning: $actual  $name"
    else
        die "$name is unverified (SHA-256 $actual). Pin it in tools/tcpdump-sources.sha256 or import the release key for gpg."
    fi
}

fetch_verified "libpcap-$LIBPCAP_VERSION.tar.xz"
fetch_verified "tcpdump-$TCPDUMP_VERSION.tar.xz"

cd "$WORK"
tar -xJf "libpcap-$LIBPCAP_VERSION.tar.xz"
tar -xJf "tcpdump-$TCPDUMP_VERSION.tar.xz"
# tcpdump's configure looks for a built libpcap in a sibling directory named libpcap.
mv "libpcap-$LIBPCAP_VERSION" libpcap

JOBS="$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 2)"

(
    cd libpcap
    ./configure --host="$TARGET" --with-pcap=linux --disable-shared --enable-static \
        --disable-usb --disable-netmap --disable-bluetooth --disable-dbus --disable-rdma --disable-remote \
        --without-dag --without-septel --without-snf --without-turbocap --without-libnl
    make -j"$JOBS" libpcap.a
)

(
    cd "tcpdump-$TCPDUMP_VERSION"
    # Static so it runs from nativeLibraryDir with no other libraries; no crypto or SMI to keep it small.
    LDFLAGS="-static" ./configure --host="$TARGET" --without-crypto --without-smi --without-cap-ng
    make -j"$JOBS" tcpdump
    "$STRIP" tcpdump
    file tcpdump 2>/dev/null | grep -q "statically linked" || echo "build-tcpdump: warning: could not confirm a static binary" >&2
    mkdir -p "$(dirname "$OUT")"
    cp tcpdump "$OUT"
)

echo "build-tcpdump: wrote $OUT"
echo "build-tcpdump: SHA-256 $(sha256_of "$OUT") (baked into BuildConfig.TCPDUMP_SHA256 on the next build)"
