# iOS NuTube and Music port

This note records the iOS port completed against the `upstream-dev-integration-20261215`
candidate.

## Upstream audit

Compared upstream `dev` at `c0c4340e482b06c67d57c7d156d504e2e3c5439e` with upstream
snapshot `6173a63d1d8d4e0854beb35a0371d99e5bf93be3`. Product changes after the snapshot that
apply to iOS are included or adapted as follows:

- `dcc1a9c57` adds real fullscreen NuTube playback and double-tap seeking. The iOS player already
  had its platform-specific landscape fullscreen and seek gestures; those remain available.
- `ee6361139` persists matched guide logos across launches. The candidate already restores this
  cache and only replaces it after a guide update is stored successfully, preserving the last good
  logos when a broken guide is rejected.
- `8663b721b` retries an empty video-format lookup within the existing deadline. The iOS resolver
  now retries its client set once when all clients return no formats, and propagates caller
  cancellation instead of swallowing it.
- `1f7f3a972` adds a video download quality picker with HLS conversion on Android. iOS now offers
  the progressive MP4 qualities returned by YouTube and queues the selected quality.
- `d790d8a72` keeps Android playback alive while crossing the phone/tablet menu breakpoint. iOS
  uses its own root navigation and landscape fullscreen presentation, so this Android breakpoint
  change does not apply directly.
- `0a54486d3` and `42c878b9a` refine Android's custom phone More menu and optional pages. On iOS,
  enabled NuTube and Music are native tabs, and SwiftUI's native tab controller supplies More once
  the bar exceeds its five-item capacity. Existing feature switches govern visibility; Profile/
  Settings stays outside the tab bar.
- `3336659fb` avoids opening YouTube's activation link in the YouTube app. iOS presents the link in
  `SFSafariViewController`, keeping device-code polling active in the app.
- `c0c4340e4` collapses On Demand and add-on copies of a title in Continue Watching and removes the
  hidden copies when the visible card is removed. This shared fix is ported.

The remaining commits in the range only update Android UI strings or test notes, or are merge
commits for the changes above; they do not add separate iOS product behavior.

## Navigation and NuTube

- Added a discoverable Home quick-access row above the hero for enabled NuTube and Music.
- Added NuTube and Music to the iOS native tab list when their existing feature switches are on.
  Live TV and Sports continue to use their visibility preferences. Settings › Menu & Features now
  controls optional tab visibility and order on iOS; enabled destinations after the fifth appear in
  SwiftUI's native More list. Profile/Settings remains a separate top-right control.
- NuTube opens full screen from its native tab, Home quick access, and existing Settings/Live TV
  entry points. Search, Home, Trending, Music, Gaming, Sports, channel browsing, subscriptions,
  library playlists, watch later, account history, continuation loading, and local saved/history
  lists are available.
- Added TV device-code sign-in, YouTube account/channel-profile switching, refresh, and sign-out.
  NuTube and Music use independent Keychain account scopes per app profile. Refresh tokens and
  channel identities never use `NSUserDefaults`.
- Added autoplay-next, initial fullscreen, and configurable double-tap seek preferences. Fullscreen
  locks video to landscape and shows seek feedback.
- Added a download quality picker for available progressive MP4 formats, then starts the selected
  format in the existing Downloads queue.

## Music

- Added YouTube Music device-code accounts, profile switching, refresh, and sign-out using a
  separate Keychain scope from NuTube.
- Added YouTube Music home, Liked Music, library songs, account playlists, and catalogue search.
  Search combines local library matches, Navidrome results, and signed-in YouTube Music results.
- Kept Files import and HTTPS URL import, and added WebDAV and Navidrome setup, browsing, search,
  album and playlist playback, and Navidrome favorite updates.
- Files import now reads available embedded title, artist, and album tags with a filename fallback.
  YouTube Music and Navidrome metadata remain available from their providers.
- Added local favorites, recently played tracks, editable local playlists, Navidrome playlist
  create/add/remove/delete actions, queue save/restore, duplicate-safe queue editing, shuffle,
  repeat, seek, and app-hosted playback.
- Added source, account, refresh, and Music settings controls. The browsing and background playback
  switches are available, and the iOS app declares the audio background mode.
- Added YouTube Music account history, account-backed likes, and create/add/remove/delete actions
  for playlists the signed-in account owns. New playlists are created as private. Local playlists,
  favorites, listening history, and Navidrome playlist/favorite operations remain available.

## iOS adaptations and limits

- NuTube/Music tab visibility follows the existing videos/music feature switches. Settings › Menu &
  Features controls visibility and ordering of optional root tabs; the iOS tab controller exposes
  overflow destinations through More. Live TV and Sports keep their existing visibility controls.
- YouTube, Navidrome, and WebDAV credentials use Keychain. Local libraries and playback lists are
  keyed by app profile and cleared by app-account sign-out, including imported files and source
  credentials. Imported audio files are copied into the app's Documents music folder.
- The YouTube account path uses the same TV device-code flow as Android and reads account data with
  authenticated InnerTube requests. YouTube's web client configuration and response schema are not
  a stable public API, so service changes can require updates.
- NuTube account feeds, remote subscriptions, playlists, watch-later, and history are read-only;
  NuTube saved/watch-later actions and video history are stored locally. YouTube Music likes and
  playlists can be changed through authenticated InnerTube calls when YouTube accepts the request.
  Saved playlists the account does not own may reject edits. Local favorites and playlists remain
  available, and Navidrome favorites/playlists are writable through its Subsonic API.
- YouTube Music history is read from the account. iOS playback does not submit YouTube's private
  playback-tracking requests, so a song played here may not appear in remote YouTube history; the
  app keeps its own recently played list.
- Restricted or private videos that require account cookies may not play through the iOS resolver.
- iOS download quality selection currently supports the progressive MP4 formats returned by
  YouTube. HLS-to-file conversion and its quality-specific muxing path are not supported by the
  current iOS Downloads pipeline; HLS-only videos cannot be downloaded.
- Fullscreen video uses landscape presentation. The existing iOS player system-bar hook does not
  explicitly hide the status bar or home indicator for this Compose player.
- Remote Music sources stream on demand; only Files imports are guaranteed to remain available
  offline. Imported title, artist, and album tags are read where present; embedded cover art is not
  extracted.
