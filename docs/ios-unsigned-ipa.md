# iOS unsigned IPA

This repository can build the Kotlin Multiplatform iOS app as an unsigned arm64 IPA. The build workflow is manual and uploads a seven-day Actions artifact. A separate job can publish a GitHub Release only when the dispatch inputs enable it and the maintainer confirms the license review. The workflow does not sign the app.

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

Feather [supports AltStore-style JSON sources](https://github.com/claration/feather) and signs apps with Apple Developer Program certificates. The local [`feather-source-template.json`](feather-source-template.json) lists a GitHub Release IPA URL, but its owner and repository URLs are placeholders. A static source only exposes release metadata and a download; it cannot install or sign the IPA by itself. Each user needs a signing app and a valid identity and provisioning profile compatible with the app ID, device, and entitlements. Apple's [development profile setup](https://developer.apple.com/help/account/provisioning-profiles/create-a-development-provisioning-profile/) requires an App ID, development certificate, and registered device. To update an installed copy, use a compatible signing identity, keep the app's bundle ID, and increase the build number.

The template omits `appPermissions` because the app and widget entitlements and privacy strings have not been inventoried for the source. Feather's [parser makes those fields optional](https://github.com/claration/feather/blob/main/AltSourceKit/Sources/AltSourceKit/Models/ASRepository.swift), while [AltStore Classic requires the source to list every entitlement and privacy usage string](https://github.com/altstoreio/FAQ/blob/main/developers/make-a-source.md) and rejects mismatches. Complete that audit before claiming AltStore Classic support.

## Versioning and app identity

The separate release build uses app bundle ID `com.nuvio.iptv.app`, widget bundle ID `com.nuvio.iptv.app.DownloadsWidgetExtension`, and the app-specific `nuvioiptv://` scheme. The earlier configured IPA used `com.nuvio.app`. The source version remains `1.1.0-beta.3`, build `161`. Apple's [`CFBundleShortVersionString` reference](https://developer.apple.com/documentation/BundleResources/Information-Property-List/CFBundleShortVersionString) requires three dot-separated numbers, so the current beta suffix is not release-ready. Use a numeric value such as `1.1.0` in the release build, keep the beta label in the GitHub pre-release tag or notes, and raise the build number for each published build. The Release job enforces the numeric short-version format, checks both app and widget IDs, and verifies the uploaded checksum before it publishes.

This release uses a distinct app and widget ID so it can coexist with other Nuvio apps. Its iOS links, auth callbacks, and widget link use `nuvioiptv://`; `nuvio://` remains available for the other Nuvio app, and Android keeps `nuvio://`. Earlier iOS links that use `nuvio://` may now open the other Nuvio app. Apple treats a bundle ID as the app's identity; the exact ID still needs to be available to the signing account. See Apple's [bundle ID guidance](https://developer.apple.com/documentation/xcode/changing-the-bundle-identifier) and [upgrade checks](https://developer.apple.com/documentation/bundleresources/diagnosing-issues-with-entitlements).

Use GitHub Releases for stable downloads. Each release should include the IPA, `SHA256SUMS`, `LICENSE`, `THIRD_PARTY_NOTICES.md`, and `THIRD_PARTY_LICENSE_FILES.zip`. Keep a Feather source JSON at a stable URL in the fork and update it to put the newest release first. The seven-day Actions artifact remains useful for review, but it is not the long-term download page.

## Local verification

The focused iOS XCTest run passed `ProfileRootNavigationTests` (2 tests, 0 failures). The focused Gradle iOS simulator run passed `AppUrlBridgeTest`, `InfusePlaybackTest`, and `SimklAuthV2Test` (11 tests each, 33 total, 0 failures, errors, or skips).

The debug simulator app was installed and launched on the built-in iPhone 18 Pro simulator. I chose “Continue Without Account” and created a local-only profile named “Local Test” without entering credentials. The app process stopped after tapping “Create Profile.” One relaunch through the same T3 device session did not leave the app running, so the main tabs and Profile-to-Settings route could not be checked visually. No provider or stream was opened. The available T3 app log was inactive and empty; the launch console had no app exception or termination reason, so the cause remains unknown.

## Local test build

On 2 December 2026, the full Release archive completed with `CODE_SIGNING_ALLOWED=NO` and the `full` iOS distribution setting. The app and widget are arm64 and unsigned. The app uses `com.nuvio.iptv.app`, the widget uses `com.nuvio.iptv.app.DownloadsWidgetExtension`, and iOS declares `nuvioiptv://`. The source version is `1.1.0-beta.3`, build `161`; update the marketing version to three numeric parts before a public release.

The local artifact is `/tmp/nuvio-ios-full-config-20261202.Iu99vL/Nuvio-iOS-full-unsigned-arm64-20261202.ipa` (74,421,828 bytes, SHA-256 `8be7a0798b8070b585150c2ffedad5508d76e37ebb6dbd1c1664f1c9a2875f09`). The IPA zip passes its integrity check and contains the app and widget. The generated Supabase URL and anon key match the approved native app source; the generated Live TV app key matches the approved local build source. All three values appear in the app executable. Checks printed only pass/fail results, never the values.

The focused checks passed: 7 iOS XCTest cases across `NativeRootTabTests` and `ProfileRootNavigationTests`, 33 Gradle iOS simulator tests, and 33 Android host tests across `AppUrlBridgeTest`, `InfusePlaybackTest`, and `SimklAuthV2Test`. Profile selection clears the Settings path to the root; nested Settings pages still pop back to that root, and the top-level tab list has Sports and Profile without More.

The T3 visual check did not reach the main tabs. After choosing “Continue Without Account,” I made a local profile and the app process stopped after “Create Profile.” One relaunch through the same T3 session still returned “app is not running.” The app log was inactive and empty, and the launch console had no app exception or termination reason. The cause remains unknown; no provider or stream was opened and no credentials were entered.
