# iOS NuTube and Music port

This note records the iOS port completed against the integration candidate at
upstream-dev-integration-20261215.

## Upstream audit

Compared upstream dev at 8e7b54e155d4a70c8510d1a293f072a60c439374 with
snapshot 6173a63d1d8d4e0854beb35a0371d99e5bf93be3. The three later commits were:

- dcc1a9c57aee9e400680dc4e29be682dc38c3da6: NuTube fullscreen and 10 second double tap seek.
- ee63611397c44458c022f0e53399985cec4337a2: persist matched EPG logos across app restarts.
- 8e7b54e155d4a70c8510d1a293f072a60c439374: test notes only; no product code to port.

The iOS player now has a landscape fullscreen presentation and left/right double tap seeking
with on-screen feedback. Live TV restores guide logos before drawing saved channels and rematches
once when an EPG-preferred playlist has no saved logo map.

## NuTube

- Added Home quick access for enabled NuTube and Music pages. Existing Home, Search, Library,
  Live TV, and Sports tabs remain the five native tabs; Profile/Settings remains separate.
- Opened NuTube as an app-filling page from Home, Settings, and Live TV, instead of the former
  modal page presentation.
- Added TV device-code sign-in, account and channel-profile selection, refresh, and sign-out.
  NuTube and Music keep separate account sets for each app profile. Refresh tokens and profile
  records are stored in iOS Keychain using the device-only, after-first-unlock accessibility class.
- Added public Home, Trending, Music, Gaming, and Sports feeds, channel browsing, signed-in search,
  subscriptions, account library and playlists, watch-later, and account history. Feed continuation
  tokens load additional rows. Existing local saved videos, local watch-later, local playback
  history, and Downloads remain available.
- Added profile-scoped playback preferences for autoplaying the next visible result, opening in
  fullscreen, and choosing the double-tap seek interval. Fullscreen locks to landscape and shows
  left/right seek feedback.
- Switching or signing out of a YouTube identity clears account-derived search, feed, and playlist
  results before the next request; asynchronous playlist and search results are ignored if the
  selected account changed while the request was running.

## Music

- Added YouTube Music device-code accounts, profile switching, refresh, and sign-out using a
  separate Keychain scope from NuTube.
- Added YouTube Music home, Liked Music, library songs, account playlists, and catalogue search.
  Search combines local library matches, Navidrome results, and signed-in YouTube Music results.
- Kept Files import and HTTPS URL import, and added WebDAV and Navidrome setup, browsing, search,
  album and playlist playback, and Navidrome favorite updates.
- Added local favorites, recently played tracks, editable local playlists, Navidrome playlist
  create/add/remove/delete actions, queue save/restore, duplicate-safe queue editing, shuffle,
  repeat, seek, and app-hosted playback.
- Added account, source, refresh, and Music settings controls. The existing browsing and background
  playback switches are available on the page and in Settings. The iOS app declares the audio
  background mode.

## iOS adaptations and limits

- YouTube, Navidrome, and WebDAV credentials use Keychain. Local libraries and playback lists are
  keyed by app profile and cleared by app-account sign-out, including imported files and source
  credentials. Imported audio files are copied into the app's Documents music folder.
- The YouTube account path uses the same TV device-code flow as Android and reads account data with
  authenticated InnerTube requests. YouTube's web client configuration and response schema are
  not a stable public API, so service-side changes can require updates.
- YouTube account pages are read-only for remote subscriptions, likes, and playlist contents.
  NuTube save/watch-later actions and Music favorites/playlists are stored locally; Navidrome
  favorites and playlists are writable through its Subsonic API.
- Files import currently uses the filename as the title. iOS file-tag extraction for embedded
  artist, album, and artwork metadata is not implemented; metadata returned by YouTube Music and
  Navidrome is retained and displayed.
- iOS video playback resolves a playable stream from a YouTube URL. Restricted or private videos
  that require account cookies may not play through that resolver.
- Fullscreen video uses landscape presentation, while the existing iOS player system-bar hook does
  not explicitly hide the status bar or home indicator for this Compose player.
- NuTube downloads require a direct progressive MP4. HLS-to-file conversion is not available in
  this iOS path, so videos without a progressive MP4 cannot be downloaded.
- Remote Music sources stream on demand; only files imported from Files are guaranteed to remain
  available offline.
