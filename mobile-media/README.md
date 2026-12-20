# Android Full media

The Full distribution includes the Android media library. The Play Store and iOS builds exclude it. The app keeps the existing device, WebDAV, Navidrome and offline video pages available without opening an online session.

## Building

The touch screens are adapted locally from Nuvio One M. See [MEDIA_CREDITS.md](MEDIA_CREDITS.md) for the source revisions. The shared service engine stays on the account-compatible revision below. The phone app owns its account and profile lifecycle, settings, saved items and download services.

Use the repository's regular Android Full build. The first configuration fetches only MediaServiceCore from the pinned Nuvio One revision. For an offline source checkout pass `-PnuvioOneDir=/path/to/Nuvio-One` with Git HEAD at `54951ad0aca957299fea1d38f13b76e08097ff60`. The checkout must contain the five MediaServiceCore components, including j2v8. Engine build scripts here adapt those modules to Android Gradle Plugin 9 and built-in Kotlin. Never edit a developer-supplied checkout during configuration or compilation.

## Using the features

Enable NuTube and Music under Live TV settings. Open either from the Live TV menu. The top row switches between the offline or personal library and the online service. Horizontal rows scroll sideways.

* Under NuTube, choose **Discover & account**. The Account tab supports device activation, account selection and sign-out. The Settings tab manages filters, tab visibility, quality, compatibility, autoplay, captions, live chat and community services. A separate opt-in Home row reads unfinished videos from this profile without starting an online session.
* For NuTube downloads, use Download in the video controls or More menu. Return to Saved & downloads for progress, playback, export and removal. Downloads require a compatible public audio and video stream. Playback authorization and downloaded file access are separate.
* Under Music, choose **Online music**. Use the Account tab for sign-in. Search, Home, Discover, Explore and Library open songs, artists, albums and playlists. Open Queue for lyrics, music videos, sleep timer, playback order and seeking. Settings contains stream and download quality, equalizer, speed, fade, add-ons and Last.fm. Downloads contains the local sharing and Drive controls.
* NuTube and Music keep separate linked accounts for each app profile. Last.fm requires a personal API key and shared secret. Drive uses a device-flow OAuth client. These optional integrations store user-entered credentials in profile-specific encrypted preferences. They are excluded from settings sync. Do not put client credentials in the repository or APK.
* Party and download sharing start only on request. Anyone able to reach a shared link may have access until sharing ends. Use trusted networks, keep links private and stop the service when finished.

## Lifecycle and privacy

The engine has one active account context. Opening a video session temporarily replaces the online Music context. Closing it restores Music only when the profile still matches. The UI owns its view models. Profile changes close the prior Music runtime and cancel its jobs. The shared preferences and file cleanup follow TV profile naming. The network stack uses provider services. Activation, subscriptions, search, playlists, scrobbling, uploads and streaming depend on provider access and account permissions.

Original authors, licence notices, revision links and the TV implementation history are in [MEDIA_CREDITS.md](MEDIA_CREDITS.md). Android Full packages third-party notices under assets/licenses.
