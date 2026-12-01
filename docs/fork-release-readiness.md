# Fork release readiness

This branch prepares a local path for unsigned iOS test builds. It does not create a public release or set up a fork identity.

## Current local workflow

Run **Build unsigned iOS IPA** by hand from a trusted branch. It requires the fork-owned `NUVIO_BACKEND_URL`, `NUVIO_BACKEND_KEY`, and `LIVETV_APP_KEY` secrets. It checks the generated config without printing values, builds the full iOS distribution without code signing, validates the app bundle ID and arm64 slice, and uploads a seven-day Actions artifact containing:

- the unsigned IPA and `SHA256SUMS`;
- the GPL `LICENSE` and `THIRD_PARTY_NOTICES.md`;
- a ZIP of third-party license files found in this checkout.

The workflow uses `contents: read` and creates no GitHub Release. It does not create or change repository secrets. Its artifact is for private review and testing; the notice inventory is incomplete for the iOS binary, so it is not ready for public distribution.

## Before a fork publishes

1. Audit every dependency shipped in the exact iOS build. Complete the notice inventory and check the GPL and other license terms, including source obligations.
2. Set the fork owner's verified project name, support route, privacy policy, and release page in the README. Those details are unknown here.
3. Review the data flows and decide which optional service settings the fork owns. The workflow includes only the Nuvio backend and Live TV settings listed above; other optional service settings may be absent.
4. Choose a fork-owned release process. Attach the IPA, its checksum file, the GPL license, and the complete third-party notice bundle. Provide the exact source for the build and any corresponding source required by the applicable licenses. Verify the checksum after upload.
5. Review the existing Android `Release to Users` workflow and upstream merge workflow before enabling either on a fork. The former can publish a GitHub Release and has write permission; this branch does not run it.
6. Test a signed build on supported devices and confirm the Profile navigation and reported post-profile-creation startup issue before describing those flows as tested.

The deleted test-build workflows inherited secrets and published APKs to the original owner's private test repository. They are not part of this fork-prep branch.
