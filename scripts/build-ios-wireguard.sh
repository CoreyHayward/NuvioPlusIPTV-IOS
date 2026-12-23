#!/usr/bin/env bash

set -euo pipefail

repo_root="$(cd "$(dirname "$0")/.." && pwd -P)"
expected_go="go1.27.3"
actual_go="$(go env GOVERSION)"
if [[ "$actual_go" != "$expected_go" ]]; then
    echo "Expected Go $expected_go for the pinned WireGuard stack; found $actual_go." >&2
    exit 1
fi

configured_archs=" ${ARCHS:-arm64} "
if [[ "$configured_archs" != *" arm64 "* ]]; then
    echo "The iOS WireGuard library requires arm64 in ARCHS; Xcode configured: ${ARCHS:-unset}." >&2
    exit 1
fi
printf 'Building the iOS WireGuard library for arm64 (CURRENT_ARCH=%s; ARCHS=%s).\n' \
    "${CURRENT_ARCH:-unset}" "${ARCHS:-unset}"

if [[ -z "${SDKROOT:-}" || -z "${SDK_NAME:-}" || -z "${BUILT_PRODUCTS_DIR:-}" ]]; then
    echo "Run this script from the iOS app's Xcode build phase." >&2
    exit 1
fi

sdk="$(xcrun --sdk "$SDK_NAME" --show-sdk-path)"
clang="$(xcrun --sdk "$SDK_NAME" --find clang)"
minimum="${IPHONEOS_DEPLOYMENT_TARGET:-16.1}"
case "$SDK_NAME" in
    iphoneos*) target="arm64-apple-ios${minimum}" ;;
    iphonesimulator*) target="arm64-apple-ios${minimum}-simulator" ;;
    *) echo "Unsupported iOS SDK: $SDK_NAME" >&2; exit 1 ;;
esac

mkdir -p "$BUILT_PRODUCTS_DIR" "${DERIVED_FILE_DIR:-$BUILT_PRODUCTS_DIR}/nuvio-go-cache"
export GOOS=ios GOARCH=arm64 CGO_ENABLED=1
export CC="$clang"
export CGO_CFLAGS="-target $target -isysroot $sdk"
export CGO_LDFLAGS="-target $target -isysroot $sdk"
export GOTOOLCHAIN=local
export GOCACHE="${DERIVED_FILE_DIR:-$BUILT_PRODUCTS_DIR}/nuvio-go-cache"
export GOMODCACHE="${GOMODCACHE:-$HOME/Library/Caches/nuvio-go-modules}"

cd "$repo_root/vpn-android/native"
# Two Go c-archives in one Mach-O can share cgo symbols while initializing
# separate runtimes. Link both C APIs from a single Go main package.
if [[ "${NUVIO_IOS_DISTRIBUTION:-appstore}" == full ]]; then
    work="$(mktemp -d "${DERIVED_FILE_DIR:-$BUILT_PRODUCTS_DIR}/go-media.XXXXXXXX")"
    trap 'rm -rf "$work"' EXIT
    # Source commit of the usenet-ios-7aa1cabcf859a259 headers.
    revision=aaaf67ef1fd08db4c8e6202816f7a2d51ae10452
    git init -q "$work/usenet"
    git -C "$work/usenet" fetch -q --depth 1 https://github.com/NuvioMedia/nuvio-usenet-engine.git "$revision"
    git -C "$work/usenet" checkout -q --detach "$revision"
    mkdir "$work/vpn"
    cp -R go.mod go.sum internal ./*.go "$work/vpn/"
    sed -i '' 's/^package main$/package vpn/' "$work"/vpn/*.go
    echo 'package main
import _ "nuvio-vpn-http"' > "$work/usenet/cmd/nuvio-usenet-ios/vpn.go"
    (
        cd "$work"
        go work init ./vpn ./usenet
        cmake -S usenet/third_party/rapidyenc-native -B yenc -G "Unix Makefiles" \
            -DCMAKE_SYSTEM_NAME=iOS -DCMAKE_OSX_SYSROOT="$sdk" -DCMAKE_OSX_ARCHITECTURES=arm64 \
            -DCMAKE_OSX_DEPLOYMENT_TARGET="$minimum" -DTARGET_ARCH=arm64 \
            -DCMAKE_TRY_COMPILE_TARGET_TYPE=STATIC_LIBRARY -DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
            -DCMAKE_BUILD_TYPE=Release -DDISABLE_SHARED=ON -DDISABLE_TOOL=ON -DDISABLE_CRC=ON
        cmake --build yenc --target rapidyenc_static --parallel 4
        yenc="$work/yenc/rapidyenc_static/librapidyenc.a"
        export CXX="$(xcrun --sdk "$SDK_NAME" --find clang++)"
        export CGO_CXXFLAGS="$CGO_CFLAGS"
        export CGO_LDFLAGS="$CGO_LDFLAGS $yenc"
        go build -trimpath -buildvcs=false -buildmode=c-archive -ldflags '-s -w -buildid=' \
            -o "$work/libgo.a" ./usenet/cmd/nuvio-usenet-ios
        xcrun libtool -static -o "$BUILT_PRODUCTS_DIR/libnuvio_ios_vpn.a" "$work/libgo.a" "$yenc"
    )
else
    go build -mod=readonly -trimpath -buildmode=c-archive \
        -ldflags '-s -w -buildid=' \
        -o "$BUILT_PRODUCTS_DIR/libnuvio_ios_vpn.a" .
fi

# Build the same pinned OpenVPN 3 core as Android, with an iOS packet adapter.
# Keep the Go cross compiler environment out of CMake's C++ toolchain checks.
(
    unset CC CGO_CFLAGS CGO_LDFLAGS
    build="${DERIVED_FILE_DIR:-$BUILT_PRODUCTS_DIR}/openvpn-ios"
    cmake -S "$repo_root/vpn-android/openvpn" -B "$build" -G "Unix Makefiles" \
        -DCMAKE_SYSTEM_NAME=iOS -DCMAKE_OSX_SYSROOT="$sdk" \
        -DCMAKE_OSX_ARCHITECTURES=arm64 -DCMAKE_OSX_DEPLOYMENT_TARGET="$minimum" \
        -DCMAKE_BUILD_TYPE=Release -DCMAKE_TRY_COMPILE_TARGET_TYPE=STATIC_LIBRARY
    cmake --build "$build" --target nuvio-openvpn --parallel 3
    xcrun libtool -static -o "$BUILT_PRODUCTS_DIR/libnuvio_openvpn.a" \
        "$build/libnuvio-openvpn.a" "$build"/mbedtls-build/library/libmbed*.a \
        "$build"/mbedtls-build/3rdparty/*/lib*.a
    mkdir -p "$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/OpenVPN-Licenses"
    cp "$repo_root"/vpn-android/src/main/assets/vpn-licenses/openvpn/* \
        "$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/OpenVPN-Licenses/"
)
