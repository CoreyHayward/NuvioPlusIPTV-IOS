# Optional Codemagic IPA backend

GitHub remains the default. Codemagic uses the personal free Mac M2 allowance (500 minutes/month), Xcode 27.1, no publishing or signing.

1. Create a personal account at https://codemagic.io and connect only this repository. Choose the YAML workflow configuration.
2. In Codemagic application environment variables, create the encrypted group `nuvio_ios`: `NUVIO_BACKEND_URL`, `NUVIO_BACKEND_KEY`, `LIVETV_APP_KEY`, and optionally `TRAKT_CLIENT_ID`, `SIMKL_CLIENT_ID`, `MDBLIST_CLIENT_ID`. Use the same app settings as the existing GitHub build. Do not paste keys in public files.
3. In GitHub repository Settings → Secrets and variables → Actions, add secret `CODEMAGIC_API_TOKEN` (Codemagic Account settings → API token) and variable `CODEMAGIC_APP_ID` (Codemagic application settings).
4. Run **Build IPA Artifact** with backend **codemagic**, selecting a branch that contains `codemagic.yaml`. Use the same branch for the workflow and selected source for the initial test. Debug is recommended for the first run to conserve credits.
5. The Ubuntu job prints the remote build URL, waits for the result, checks the IPA archive, and uploads the IPA to the GitHub run. The selected source SHA is verified on the macOS build. No release is created.

The M2 machine has 12 GB RAM, so the Gradle and Kotlin daemon heaps are reduced compared with the GitHub workflow. Release optimization and package verification are retained, but runtime memory/build compatibility must be tested. Existing GitHub release workflow is unchanged. No automatic fallback or paid runner is enabled.
