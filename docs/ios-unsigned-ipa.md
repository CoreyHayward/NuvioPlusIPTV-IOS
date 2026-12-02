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

The current built IPA has `CFBundleShortVersionString` `1.1.0-beta.3`, `CFBundleVersion` `161`, app bundle ID `com.nuvio.app`, and widget bundle ID `com.nuvio.app.DownloadsWidgetExtension`. The source template records that metadata. Apple's [`CFBundleShortVersionString` reference](https://developer.apple.com/documentation/BundleResources/Information-Property-List/CFBundleShortVersionString) requires three dot-separated numbers, so the current beta suffix is not release-ready. Use a numeric value such as `1.1.0` in the release build, keep the beta label in the GitHub pre-release tag or notes, and raise the build number for each published build. The Release job enforces the numeric short-version format and verifies the uploaded checksum before it publishes.

Keep `com.nuvio.app` if a fork should update the same Nuvio app. Its signing team and profile must still match the installed app closely enough for iOS to accept the update; see Apple's [bundle ID guidance](https://developer.apple.com/documentation/xcode/changing-the-bundle-identifier) and [upgrade checks](https://developer.apple.com/documentation/bundleresources/diagnosing-issues-with-entitlements). Apps with the same bundle ID cannot be installed side by side. If the fork must coexist with another Nuvio app, choose a distinct fork-owned app ID and widget ID before publishing; users then get a separate app container, not the existing app's data. No bundle-ID collision was checked, and this branch does not change either ID.

Use GitHub Releases for stable downloads. Each release should include the IPA, `SHA256SUMS`, `LICENSE`, `THIRD_PARTY_NOTICES.md`, and `THIRD_PARTY_LICENSE_FILES.zip`. Keep a Feather source JSON at a stable URL in the fork and update it to put the newest release first. The seven-day Actions artifact remains useful for review, but it is not the long-term download page.

The current build was compiled and packaged but was not installed or launched. Profile-to-Settings visual routing has not been checked, and a reported startup crash after profile creation remains unresolved because no originating exception was captured.
