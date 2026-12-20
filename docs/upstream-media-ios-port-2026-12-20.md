# iOS NuTube and Music port

This note records the iOS port completed against the `upstream-dev-integration-20261215`
candidate.

## Upstream audit

The fork's `origin/dev` tip `0695878ece42418b4d29c5f9258ac007fe12c309` was merged into this
candidate by `d3df1a738` before the final media port. The build therefore includes the current fork
dev baseline as well as the targeted upstream Mobile changes below.

Compared upstream snapshot `6173a63d1d8d4e0854beb35a0371d99e5bf93be3` through the current upstream
`dev` head `e92fba10fb8b7139cd495e3e8d0584115311cae0`. PR #139 was merged as `5108486f4` and its
follow-up UI/localization changes are included or adapted as follows:

- `dcc1a9c57` adds real fullscreen NuTube playback and double-tap seeking. The iOS player already
  had its platform-specific landscape fullscreen and seek gestures; those remain available.
- `42c878b9a` and `0a54486d3` refine optional media pages and the Android phone More menu. iOS keeps
  the selected navigation design: enabled NuTube/Music follow the saved tab order, and the native
  tab controller puts overflow after five items in More. Existing settings switches control whether
  each item appears. Settings stays separate.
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
- `3336659fb` avoids opening YouTube's activation link in the YouTube app. iOS presents the link in
  `SFSafariViewController`, keeping device-code polling active in the app.
- `c0c4340e4` collapses On Demand and add-on copies of a title in Continue Watching and removes the
  hidden copies when the visible card is removed. This shared fix is ported.
- `e92fba10f` makes the Android Music palette use the app theme, presents Now Playing full screen,
  and translates the touch media surfaces. iOS Now Playing is already a full-screen Compose dialog
  and now reads the app Material color scheme. The ported touch-media strings are available in the
  iOS Compose resource bundles for Arabic, German, Spanish, French, Italian, Dutch, Polish,
  Portuguese, Russian, and Turkish; other locales use the English fallback.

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
- Settings, Live TV, Home, and other NuTube/Music entry points now select the enabled native tab
  when the native tab controller is present. The full-screen overlay remains a fallback for hosts
  without native tab navigation. This avoids the old Settings-only modal path.

## PR #139 touch media port

Reviewed [NuvioPlusIPTV-Mobile PR #139](https://github.com/homelessbrian/NuvioPlusIPTV-Mobile/pull/139)
at head `5621438f69dc5baff0561617358339e32232b614`. The PR is an Android `mobile-media` rewrite
adapted from Nuvio One M under GPL-3.0. The iOS implementation ports its user-facing behavior
through Compose and the existing MPV player instead of copying Android UI or Media3 code:

- NuTube feed cards now show available video artwork. The player has an Actions panel for rating,
  subscribing, comments and replies, saving to YouTube playlists, copy-link, local Saved/Watch
  later, downloads, and available quality choices.
- Added a Shorts feed with portrait fill playback, vertical swipe navigation, page continuation,
  and loop-on-end behavior. Live entries are excluded when YouTube marks them as live.
- Autoplay shows an Up Next card for the final 12 seconds and resolves the next source up to 45
  seconds ahead. One fresh stream lookup is attempted after a playback error containing HTTP 403,
  410, or 416, preserving the seek position.
- Added a playback information panel using MPV's reported video/audio codec, dimensions, frame
  rate, bit depth, sample rate, channel count, and HDR transfer data. The values come from the
  active player and exclude signed URLs and account data.
- Music playback now opens a full-screen Now Playing view with artwork, synced or plain lyrics,
  queue editing/selection, repeat, shuffle, favorites, local/provider playlist selection, active
  stream information, a sleep timer, and a YouTube Music video view that returns to the matching
  song position.
- Lyrics are fetched from LRCLIB when the Lyrics view opens using the track title and artist, with
  album and duration when available. Synced lines follow the current playback position.

## iOS adaptations and limits

- The iOS player supports Auto adaptive playback and manual progressive MP4 choices returned by
  the resolver. HLS-to-file conversion, Android Media3 track selection/codec preferences, decoder
  identity, and display HDR capability are not exposed by this iOS MPV bridge.
- Android seek storyboard extraction needs a second video/image pipeline. The iOS player bridge
  does not expose storyboard frames and the existing iOS seek-thumbnail platform remains disabled;
  NuTube scrubbing shows time and seek controls without preview images.
- NuTube supports local Saved and Watch later, account comments/ratings/subscriptions, and saves to
  returned YouTube playlists. InnerTube is an undocumented web client, so YouTube can reject or
  change these authenticated operations. Playlist edits can also fail for playlists the account
  does not own.
- Media3 notifications, Android media-session/launcher actions, phone/tablet Android layouts, and
  hardware decoder/HDR diagnostics are Android-only. iOS uses the app-hosted MPV surface and its
  existing background audio setup.
- The Music Info panel reports audio codec, sample rate, and channel count when MPV provides them.
  iOS does not expose the Android equalizer, device output rate, bit-perfect status, or hardware
  decoder identity through this player bridge.
- Music video playback uses the iOS MPV YouTube resolver and pauses the audio stream while video
  plays. There is no separate Android-style Media3 video session or native picture-in-picture
  implementation in this port.
- Lyrics requests send the current track title and artist to LRCLIB only when the Lyrics view is
  selected. Imported local audio stays on device; its title, artist, and album are extracted from
  ID3/MP4 tags where present, but embedded cover art is not extracted.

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

## Existing account, storage, and playback notes

- NuTube/Music tab visibility follows the existing videos/music feature switches. Settings › Menu &
  Features controls visibility and ordering of optional root tabs; the iOS tab controller exposes
  overflow destinations through More. Live TV and Sports keep their existing visibility controls.
- YouTube, Navidrome, and WebDAV credentials use Keychain. Local libraries and playback lists are
  keyed by app profile and cleared by app-account sign-out, including imported files and source
  credentials. Imported audio files are copied into the app's Documents music folder.
- The YouTube account path uses the same TV device-code flow as Android and reads account data with
  authenticated InnerTube requests. YouTube's web client configuration and response schema are not
  a stable public API, so service changes can require updates.
- NuTube account feeds, remote watch-later, and history are read-only; NuTube saved/watch-later
  actions and video history are stored locally. YouTube ratings, subscriptions, comments, and
  playlist writes use authenticated InnerTube calls when YouTube accepts the request. Local Music
  favorites/playlists and Navidrome favorites/playlists remain writable through their providers.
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
