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
go build -mod=readonly -trimpath -buildmode=c-archive \
    -ldflags '-s -w -buildid=' \
    -o "$BUILT_PRODUCTS_DIR/libnuvio_ios_vpn.a" .
