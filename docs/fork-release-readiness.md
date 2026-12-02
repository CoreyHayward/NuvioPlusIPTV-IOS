# Fork release readiness

This branch prepares local, fork-safe iOS distribution files. It does not create a GitHub repository, change a remote, or publish a release.

## Build and download path

Run **Build unsigned iOS IPA** by hand from a trusted branch. It needs the fork's `NUVIO_BACKEND_URL`, `NUVIO_BACKEND_KEY`, and `LIVETV_APP_KEY` secrets. It checks generated config without printing values, builds the full iOS app without signing, checks the bundle ID and arm64 slice, and saves a seven-day Actions artifact with:

- the unsigned IPA and `SHA256SUMS`;
- the GPL `LICENSE` and `THIRD_PARTY_NOTICES.md`;
- a ZIP of third-party license files found in this checkout.

For a stable download page, use a GitHub Release. The workflow has a separate `publish-release` job, and it only runs when both `publish_release` and `license_review_complete` are checked at dispatch. The build job keeps `contents: read`; only the release job gets `contents: write`. The release job checks the SHA-256 file and required notice assets, and blocks publication while `CFBundleShortVersionString` is not three numeric dot-separated parts. This local workflow has not been run against GitHub.

The current third-party notice inventory is incomplete for the iOS binary. Do not check `license_review_complete` until the release owner has completed the dependency and license review and confirmed any source obligations.

## Feather source template

[`feather-source-template.json`](feather-source-template.json) follows [AltStore's source format](https://github.com/altstoreio/FAQ/blob/main/developers/make-a-source.md), which Feather [supports](https://github.com/claration/feather). Replace `OWNER/REPO`, the `main` branch path if needed, and the developer name, then update the version, build, size, and release URL from each published IPA. Host the JSON at one stable URL in the fork (for example, `https://raw.githubusercontent.com/OWNER/REPO/main/docs/feather-source-template.json`) and put the newest entry first so Feather can find updates.

This is only a metadata and download feed. It cannot install or sign the IPA. Feather signs with Apple Developer Program certificates. Users need their own signing identity and a matching profile; Apple's [development profile setup](https://developer.apple.com/help/account/provisioning-profiles/create-a-development-provisioning-profile/) calls for an App ID, development certificate, and registered device. The current template has no `appPermissions` inventory: Feather's [parser treats these fields as optional](https://github.com/claration/feather/blob/main/AltSourceKit/Sources/AltSourceKit/Models/ASRepository.swift), but AltStore Classic requires a complete list of entitlements and privacy usage strings that match the IPA. Audit the app and its widget before adding those fields or claiming AltStore Classic support. No Feather or AltStore install was tested.

For installation, each user still needs a trusted signing app and a valid signing identity and provisioning profile that match the app ID, device, and entitlements. Updates also need a compatible signing identity and a higher build number. A static JSON feed does not remove those requirements.

## Version and bundle ID

The current built app has marketing version `1.1.0-beta.3`, build number `161`, and bundle ID `com.nuvio.app`; its widget ID is `com.nuvio.app.DownloadsWidgetExtension`. Apple's [`CFBundleShortVersionString` reference](https://developer.apple.com/documentation/BundleResources/Information-Property-List/CFBundleShortVersionString) requires three numeric components. Keep the current values in this local build record, but normalize the marketing version to a value such as `1.1.0` before a release build. Mark beta releases as pre-releases on GitHub and in the release notes. Continue to raise the numeric build number for each release.

Keep `com.nuvio.app` if this fork is meant to replace or update the same Nuvio app. A different signing identity can prevent an in-place update even when the bundle ID matches; Apple documents app identity and upgrade checks in its [bundle identifier](https://developer.apple.com/documentation/xcode/changing-the-bundle-identifier) and [upgrade troubleshooting](https://developer.apple.com/documentation/bundleresources/diagnosing-issues-with-entitlements) notes. A separate fork that must coexist with another Nuvio install needs its own bundle ID and matching widget ID before release; it installs as a separate app and does not inherit the other app's private data. No collision with a specific existing app was checked, so make that choice only after deciding whether this fork is an update or a separate product.

## Before a fork publishes

1. Choose whether the fork will update Nuvio or coexist as a separate app. If it must coexist, select a fork-owned app and widget bundle ID before building releases.
2. Change the release version to three numeric components and advance the build number.
3. Audit every dependency shipped in the exact iOS build. Complete `THIRD_PARTY_NOTICES.md`, check GPL and other license terms, and provide corresponding source where required. The Release workflow includes the existing `LICENSE`, notice file, and license-file ZIP; those do not replace this review.
4. Set the verified fork name, developer name, support route, privacy policy, and release page. Those values remain unknown and are not guessed here.
5. Review data flows and decide which optional service settings the fork owns. The workflow includes only the Nuvio backend and Live TV settings listed above; other optional settings may be absent.
6. Inspect the app and widget entitlements and every privacy usage string. Fill `appPermissions` before using the source with AltStore Classic.
7. Test a signed install and update on supported devices. Confirm Profile navigation and the reported post-profile-creation startup issue before describing those flows as tested.
8. After publication, verify the uploaded `SHA256SUMS`, the license assets, and the stable Feather source URL.

The removed test-build workflows inherited secrets and sent APKs to the original owner's private test repository. They remain removed from this fork-prep branch.
