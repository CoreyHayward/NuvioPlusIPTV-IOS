# iOS unsigned IPA

This repository can build the Kotlin Multiplatform iOS app as an unsigned arm64 IPA. The build workflow is manual and uploads a seven-day Actions artifact. It does not sign the app or publish a GitHub Release.

## Build locally

Use macOS with Xcode, Java 17, and an Android SDK available to Gradle. From the repository root:

```sh
export NUVIO_IOS_DISTRIBUTION=full
./scripts/prepare-ios-dependencies.sh
xcodebuild -project iosApp/iosApp.xcodeproj \
  -scheme iosApp \
  -configuration Release \
  -destination 'generic/platform=iOS' \
  -derivedDataPath "$PWD/build/ios-derived-data" \
  CODE_SIGNING_ALLOWED=NO build
```

The dependency script downloads the pinned Nuvio Engine Apple framework and checks its SHA-256 before use. For a full-config local build, set `NUVIO_SUPABASE_URL`, `NUVIO_SUPABASE_ANON_KEY`, and `LIVETV_APP_KEY` in ignored `local.properties` or the build environment. Keep values private and out of Git. The manual Actions workflow reads the corresponding fork secrets `NUVIO_BACKEND_URL`, `NUVIO_BACKEND_KEY`, and `LIVETV_APP_KEY`, then checks that they reach generated config without printing them.

To package the built app:

```sh
app="$PWD/build/ios-derived-data/Build/Products/Release-iphoneos/Nuvio.app"
out="$PWD/dist/ios"
mkdir -p "$out/Payload"
ditto "$app" "$out/Payload/Nuvio.app"
(cd "$out" && ditto -c -k --sequesterRsrc --keepParent Payload Nuvio-full-unsigned-arm64.ipa)
shasum -a 256 "$out/Nuvio-full-unsigned-arm64.ipa" > "$out/SHA256SUMS"
```

## Sideloading

The IPA is unsigned. Before installing it, sign it with an Apple signing identity and a provisioning profile that covers the device, using a signing method you trust. This repository and its workflow do not provide a signing identity, profile, or signing secret. Follow the chosen signing tool's current instructions.

The current build was compiled and packaged but was not installed or launched. Profile-to-Settings visual routing has not been checked, and a reported startup crash after profile creation remains unresolved because no originating exception was captured.
