# iOS NuTube and Music port

This note records the iOS port completed against the `upstream-dev-integration-20261215`
candidate.

## Upstream audit

The fork's `origin/dev` tip `0695878ece42418b4d29c5f9258ac007fe12c309` was merged into this
candidate by `d3df1a738` before the final media port. The build therefore includes the current fork
dev baseline as well as the targeted upstream Mobile changes below.

Compared upstream snapshot `6173a63d1d8d4e0854beb35a0371d99e5bf93be3` through the refreshed upstream
`dev` tip `7734d10bc52fe043c983210bf903f9fcec69ba16`, including PR #139 (merged as `5108486f4`) and
the media commits through `a67d9dec8`. The audit and iOS adaptations are:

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
- `6170508ee` orders search results like YouTube, adds All/Videos/Shorts/Channels/Live filters, and
  shows one channel result only when its name or handle matches the query. iOS now has the same
  filter choices, uses the corresponding YouTube search parameters, preserves result order, places
  a matching channel first, parses channel and Shorts cards, and groups consecutive Shorts into a
  horizontal portrait-card shelf. Load-more remains an explicit iOS button.
- `7531b373` keeps the NuTube player fullscreen when switching videos, enters fullscreen when a
  phone rotates to landscape, and avoids immediately re-entering after the user exits while still
  sideways. iOS keeps fullscreen across video changes, uses its app orientation coordinator for
  landscape, and waits for portrait before auto-entering fullscreen again. This automatic behavior
  is limited to phone-sized windows.
- `4d4f3ad2` moves subscribed channels into the Subscriptions page, adds channel selection and new
  activity markers, filters for All/Videos/Shorts/Live/Unwatched, and adds an all-channel list with
  sorting and unsubscribe management. iOS reads every channel tab returned in the TV page, shows the
  channel strip and its filters, uses account/local watch progress for Unwatched,
  and supports A–Z/activity sorting and unsubscribe actions. Selecting a channel carries through the
  original tab browse endpoint and params, using the selected account context for uploads and
  continuation. Request failures remain visible in the page; iOS does not add another nested
  channel-detail screen. Runtime verification of the signed-in channel feed is still required.
- The TV InnerTube request carries the pinned engine's browse context (TV user agent, screen,
  visitor data, locale fields, TV app flags, and safety flags). Subscriptions parsing now follows
  the pinned engine's selected-tab path through `tvSurfaceContentRenderer.content.sectionListRenderer`,
  then falls back to root TV grid/list and selected-tab video renderers. Channel entries follow the
  pinned `BrowseHelper.getTabs()` collection and thumbnail-plus-browse-ID filter used by Android's
  `SubscriptionsPage`, with a TV secondary-navigation fallback for alternate payloads. iOS no longer
  makes a separate `FEchannels` request that could return a generic placeholder.
- `84f46a466` shares NuTube and Music options between each page's settings and Settings › NuTube/Music,
  adds the Music app switches to its page settings, and translates the settings labels. The iOS Settings
  pages now render the same platform-supported controls as the page settings. Music autoplay and
  playback speed are saved per app profile; NuTube autoplay, fullscreen, and seek preferences remain
  shared across both settings entry points. Labels use upstream translations for the ten locales
  supplied by the upstream media module.
- `dc13d682` only removes old test-build notes; it contains no application change to port.

The prior media audit point `9984c8b772078abc2ca633cc0ae1ece5ff7797dc` was compared read-only with
the iOS candidate. Since the
previous audit point `cba13cfa4c37dacc16c49442066bf5e9e16d584e`, the media changes are:

- `28b0e171da3014237f645a39c660e8de2139c236` adds Music collection downloads that follow all
  continuation cursors and show progress. The iOS port resolves audio-only M4A streams, queues
  available tracks through the shared Downloads repository, exposes single-track and collection
  actions, reports aggregate progress from the shared Downloads state, and plays completed files
  through the app-hosted Music player. It stops on cancellation or a repeated cursor.
- `37adb3a8eff3b7547f914ae1b430d3a361e07106` translates Download all labels; these are ported in
  the iOS Compose resources for the same ten locales.
- `cb4563524f3293e6b384fcc3c40538ab79d2e3a7` fixes an Android Compose weight scope and has no iOS
  counterpart.
- `f201fcf3f` spaces the Music player actions and keeps the source readable against artwork. iOS
  uses evenly distributed controls and shows a separate “Playing from” source line below track
  metadata.
- `b87a03dc9` avoids repeated account-library requests and reserves Android's spinner for manual
  refresh. iOS restores the selected account's cached likes/playlists immediately, refreshes the two
  feeds in parallel with a persisted 10-minute cache window, and reports independent errors for each
  feed.
- `a30ad2654` saves named offline Music collections. iOS persists collection names and stable folder
  names, stores files under `Documents/nuvio_downloads/Music/<collection>/`, prunes references when
  files are removed, and opens completed items in the Music player. Android's public Music-folder
  and removable-folder destinations are platform-specific and are not the iOS storage location.
- `7bb03b3f7` adds NuTube card bylines and channel photos. iOS resolves missing channel ids from
  player details, loads channel metadata lazily, caches successful lookups, and leaves incomplete
  results retryable.
- `bfbac0ca2` loads Liked Music by its account playlist id without depending on the Home feed. iOS
  requests the account's `VLLM` playlist directly, then falls back to the likes feed and playlist
  listing if YouTube changes that endpoint.
- `b316bd1c9` retries refused YouTube Music download links with another client and adds failure
  diagnostics. iOS retries one 403/410 transfer at a time, excludes each refused client, persists
  the retry state, and reports the final failure in Downloads.
- `a67d9dec8` opens the account library from saved data and refreshes likes/playlists together. iOS
  restores profile-and-account-scoped data before network refresh, keeps each playlist's browse
  endpoint/params for opening private playlists, and publishes the first likes page while
  continuation pages load.
- `adad82086` adds an Android translation for removing a shared downloaded collection. iOS removes
  downloads individually and prunes each removed item from saved collections, so it has no matching
  multi-download confirmation operation or string.
- `9532c4a31`, `e05855957`, `0388b777c`, and `9984c8b77` change private-test workflows, test notes,
  or README/release notes only; there are no additional media behavior changes after `a67d9dec8` in
  the current upstream tip.

The upstream `dev` tip was refreshed to `7734d10bc52fe043c983210bf903f9fcec69ba16`. The earlier
changes `c50a91e98`, `589b1333a`, `9c6477841`, `a5784243e`, and `b7912a480` are also ported where iOS
has an equivalent capability. The port keeps platform-specific storage, navigation, and player
integrations; the remaining differences are listed below.

## Navigation and NuTube

- Added NuTube and Music to the iOS native tab list when their existing feature switches are on.
  Live TV and Sports continue to use their visibility preferences. Settings › Menu & Features now
  controls optional tab visibility and order on iOS; enabled destinations after the fifth appear in
  SwiftUI's native More list. Profile/Settings remains a separate top-right control.
- NuTube opens from its native tab and existing Settings/Live TV entry points. Search, Home,
  Trending, Music, Gaming, Sports, channel browsing, subscriptions,
  library playlists, watch later, account history, continuation loading, and local saved/history
  lists are available.
- Added TV device-code sign-in, YouTube account/channel-profile switching, refresh, and sign-out.
  NuTube and Music use independent Keychain account scopes per app profile. Refresh tokens and
  channel identities never use `NSUserDefaults`.
- Added autoplay-next, initial fullscreen, and configurable double-tap seek preferences. Fullscreen
  locks video to landscape and shows seek feedback.
- NuTube playback progress remains profile-scoped, but the Home Continue Watching carousel and its
  setting are removed at the user's direction. Videos resume from NuTube's own history and player
  controls; no NuTube or Music quick-access cards are inserted into the app Home screen.
- Added YouTube-style search filters for All, Videos, Shorts, Channels, and Live. Results retain
  YouTube's order; All may add one matching channel card at the top. Consecutive Shorts render in a
  horizontal portrait-card shelf.
- Added the YouTube-style Subscriptions channel strip, Shorts shelf, All/Videos/Shorts/Live/Unwatched
  feed filters, per-channel Videos/Shorts/Live filters, new activity markers, full channel list,
  sorting, and unsubscribe management.
- Fullscreen stays active when the next or previous video starts. On phone-sized windows, landscape
  rotation enters fullscreen and leaving it while sideways waits for portrait before re-entry.
- Added a download quality picker for available progressive MP4 formats, then starts the selected
  format in the existing Downloads queue.
- Settings, Live TV, and other NuTube/Music entry points now select the enabled native tab
  when the native tab controller is present. The full-screen overlay remains a fallback for hosts
  without native tab navigation. This avoids the old Settings-only modal path.
- Settings › NuTube and Settings › Music show the same iOS-supported playback controls as the
  corresponding page settings. Music's page settings also include the shared play-while-browsing and
  background-play switches.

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
- Lyrics use the upstream provider chain: BiniLyrics, BetterLyrics, LRCLIB, then authenticated
  YouTube Music catalogue lyrics and transcript fallback. The iOS parser handles synced LRC,
  enhanced word timing, QQ/YRC karaoke data, and TTML with backing-vocal and duet tracks.
  Synced lines follow the current audio or music-video position.

## iOS adaptations and limits

- The iOS player supports Auto adaptive playback and manual progressive MP4 choices returned by
  the resolver. HLS-to-file conversion, Android Media3 track selection/codec preferences, decoder
  identity, and display HDR capability are not exposed by this iOS MPV bridge.
- NuTube now reads the signed YouTube storyboard recipe on the first seek and shows its sprite-sheet
  preview while scrubbing. This uses the iOS Ktor/Coil image path instead of Android's cached
  `BitmapRegionDecoder` pipeline. IPTV seek-thumbnail extraction remains disabled because the iOS
  player bridge does not expose IPTV frame extraction.
- NuTube supports local Saved and Watch later, account comments/ratings/subscriptions, and saves to
  returned YouTube playlists. InnerTube is an undocumented web client, so YouTube can reject or
  change these authenticated operations. Playlist edits can also fail for playlists the account
  does not own.
- Media3 notifications, Android media-session/launcher actions, phone/tablet Android layouts, and
  hardware decoder/HDR diagnostics are Android-only. iOS uses the app-hosted MPV surface and its
  existing background audio setup.
- The Music Info panel reports audio codec, sample rate, and channel count when MPV provides them.
  iOS does not expose device output rate, bit-perfect status, or hardware decoder identity through
  this player bridge. Its Music equalizer is a software MPV/FFmpeg five-band approximation of
  Android's device-specific equalizer curves.
- Ported Android Music's stream/download bitrate limits, skip-silence, fade, and equalizer settings
  to the iOS MPV player. YouTube Music bitrate limits apply when a track is resolved; downloads
  retain the chosen limit during an expired-link retry. Skip-silence uses FFmpeg's silence-removal
  filter, fade ramps player volume at track boundaries, and EQ presets use fixed software bands.
  Other providers supply their own stream quality. YouTube Music downloads still require a direct
  M4A stream; WebM-only streams cannot be saved. Navidrome, WebDAV, direct HTTPS, add-on, and imported
  files can use the shared iOS Downloads pipeline. Add-ons requiring BitChord authentication or
  lossless-only playback are not enabled. Settings only show controls supported by the iOS player.
- Music video playback uses the iOS MPV YouTube resolver and pauses the audio stream while video
  plays. There is no separate Android-style Media3 video session or native picture-in-picture
  implementation in this port.
- Lyrics requests run only when the Lyrics view is selected. Public providers receive title and
  artist metadata; the YouTube Music fallback uses the signed profile account and video ID. The
  iOS decoder ports Android's timed LRC/YRC/TTML presentation without Android's Media3 subtitle
  renderer. Imported local audio stays on device; iOS now extracts title, artist, album, duration,
  and embedded ID3/MP4 cover art when present. Tag reading is bounded to the first and last 8 MiB
  for large files, and embedded art larger than 8 MiB is skipped.

## Music

- Added YouTube Music device-code accounts, profile switching, refresh, and sign-out using a
  separate Keychain scope from NuTube.
- Added YouTube Music home, Liked Music, library songs, account playlists, and catalogue search.
  Search combines local library matches, Navidrome results, and signed-in YouTube Music results.
- Kept Files import and HTTPS URL import, and added WebDAV and Navidrome setup, browsing, search,
  album and playlist playback, and Navidrome favorite updates.
- Files import reads available embedded title, artist, album, duration, and cover art with filename
  fallback. The parser handles common ID3 APIC/PIC and MP4 `covr` metadata; unsupported tag formats
  still fall back to the filename and provider metadata remains unchanged.
- Added local favorites, recently played tracks, editable local playlists, Navidrome playlist
  create/add/remove/delete actions, queue save/restore, duplicate-safe queue editing, shuffle,
  repeat, seek, and app-hosted playback.
- Added source, account, refresh, and Music settings controls. The browsing and background playback
  switches are available, and the iOS app declares the audio background mode.
- Ported Music's Google Drive uploader with user-configured OAuth client credentials, device-code
  sign-in, profile-scoped Keychain storage, a private `Nuvio Music` folder, upload de-duplication,
  per-file progress, disconnect, and token revoke. It uploads imported Files audio and completed
  Music downloads; it does not mirror changes or remove Drive copies.
- Drive uploads run while the iOS app is active and cap each file at 256 MB because the current iOS
  implementation buffers one audio file before its resumable upload request. iOS may suspend an
  upload if the app is backgrounded. Users provide their own Google OAuth client ID and secret.
- Added the upstream HTTP JSON Music add-on protocol, including manifest discovery, per-source
  enable/quality settings, catalogue search, stream resolution, and source preference. The iOS port
  does not load provider code; it declines add-ons that require BitChord authentication or an
  unsupported lossless-only path.
- Added profile-scoped Last.fm sign-in, secure session storage, enable/disable, now-playing
  announcements, and scrobbling after half the track or four minutes (for tracks at least 30
  seconds long). Scrobbling errors do not interrupt playback.
- Added per-profile Music autoplay and playback-speed preferences. Both are applied by the app-hosted
  MPV player, including when it prepares the next queue item.
- Added YouTube Music account history, account-backed likes, and create/add/remove/delete actions
  for playlists the signed-in account owns. New playlists are created as private. Local playlists,
  favorites, listening history, and Navidrome playlist/favorite operations remain available.
- Added single-track and Download all actions for YouTube Music songs, local collections, and
  available music shelves. Playlist Download all follows continuation pages, skips downloads that
  are already active or complete, and reports unsupported audio formats. Completed songs appear in
  the shared Downloads page and the Music Downloaded songs list; opening them uses the background
  Music player.
- Named offline collections are persisted per app profile and mirrored into nested Music folders
  in the app's managed iOS Downloads area. Deleting a download prunes it from any collection.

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
- NuTube account feeds, remote watch-later, and history lists are read-only; NuTube saved/watch-later
  actions and playback progress are stored locally. While signed in, iOS also best-effort reports
  video position to YouTube's private playback-tracking endpoints so account history can sync.
  YouTube may reject or change that protocol. Ratings, subscriptions, comments, and playlist writes
  use authenticated InnerTube calls when YouTube accepts the request. Local Music favorites and
  playlists remain writable through their providers.
- YouTube Music history is read from the account. Music track playback does not submit YouTube's
  private music playback-tracking requests, so a song played here may not appear in remote YouTube
  Music history; the app keeps its own recently played list.
- Restricted or private videos that require account cookies may not play through the iOS resolver.
- The Unwatched filter uses InnerTube account progress and iOS's saved playback progress where
  available; if YouTube omits progress data, the video is treated as unwatched. The channel strip
  comes from the Subscriptions result tabs returned by the pinned browse helper, like Android's
  `SubscriptionsPage`; YouTube schema changes can still make channel details incomplete.
- iOS download quality selection currently supports the progressive MP4 formats returned by
  YouTube. HLS-to-file conversion and its quality-specific muxing path are not supported by the
  current iOS Downloads pipeline; HLS-only videos cannot be downloaded.
- Fullscreen video uses landscape presentation and persists across NuTube track changes. Phone
  rotation auto-enters fullscreen; iPad-sized windows do not use that automatic rule. The existing
  iOS player system-bar hook does not explicitly hide the status bar or home indicator for this
  Compose player.
- YouTube Music M4A downloads and Files imports remain available offline. Other remote Music sources
  stream on demand. iOS background URLSession continues downloads already queued, but the app must
  remain active while a large collection is being resolved and queued; if iOS terminates the app
  during that preparation, tracks not yet queued must be requested again. Imported tags, duration,
  and embedded art are read where present; large-file tag reads are bounded to the first and last
  8 MiB, and embedded images larger than 8 MiB are skipped.
- Music collection downloads require an audio-only M4A stream from YouTube. The App Store
  distribution deliberately disables this YouTube extractor; this download feature is available in
  the full distribution used by the authorized Debug IPA workflow.

## Remaining differences from upstream Mobile `dev`

- Android offers an optional NuTube Continue Watching row on Home. iOS intentionally removes that
  row as well as NuTube/Music quick-access cards from Home, following the user's UI direction.
  NuTube and Music remain discoverable as optional, reorderable native tabs; iOS puts overflow
  after five items in More and keeps Profile/Settings separate.
- The iOS Music Home follows Android's reorderable row set: Jump back in, Quick picks, Made for you,
  Recently played, Your playlists, Because you listened to, New releases, Music Videos, and the
  YouTube Music service feed. Row visibility/order and recommendation cache are profile scoped.
  Curation uses the local play counts, favorites, recent tracks, playlists, YTM radio results, and
  artist pages to build Daily Mixes, On repeat, Rediscover, Discover Weekly, Release Radar, and Fans
  also like. Daily/weekly picks use a taste fingerprint; cached recommendations are restored on
  launch and rebuilt when local taste changes or the six-hour cache expires. YouTube Music track
  bylines retain linked artist and album browse IDs in profile libraries and curation caches. Artist
  pages use linked IDs directly, with a title-matched search fallback for older or unlinked rows;
  Now Playing artwork opens its linked album, or the artist when no album link exists. Radio results
  retain YouTube's audio/video marker so Music Videos is a separate Home row. Discover is an iOS Music
  Library folder containing Discover Weekly, Release Radar, and Fans also like; Android presents
  it as a dedicated Music tab. Home also reads the independent New Releases/Explore supplements
  and can request further Home continuation pages. Music Explore exposes Android's Mood & Genres
  categories, New Releases, Charts, and each category's shelf browse endpoints.
- YouTube Music search supports Songs, Videos, Albums, Artists, and Playlists filters. Browse
  results open as provider-backed pages. The iOS curator now follows Android's artist taste weights,
  qualified listening history, seeded rotations, deduplication, and mix groupings; the exact order
  of remote YouTube shelves can still differ when iOS receives different browse metadata.
- Curator listening history is profile-scoped and records a YouTube track only after 30 seconds of
  actual playback, or half of a shorter track. Music-video playback and audio share one listen
  session, so switching between them cannot count the same listen twice. The existing local
  “Played” sort remains based on play starts for compatibility with older library data; those
  older counts are not migrated into qualified listening history because their playback time is
  unknown.
- Music Library has All/Playlists/Songs/Albums/Artists filters, source filters, pinned Liked songs,
  Downloaded and History entries, sort/grid controls, album save and artist follow. “Recently
  added” uses the current provider/list order because iOS does not persist a uniform added timestamp
  for provider tracks.
- Now Playing can start a YouTube Music radio from the current song. The iOS player uses the
  returned queue in its app-hosted MPV player; it does not attach Android Media3's persistent session
  or notification controls to that radio.
- Music Local combines imported Files tracks, completed and active downloads, playlists, and
  connected servers. iOS cannot enumerate the Apple Music system library through this KMP surface;
  “On this device” means files the user imports through Files.
- Ported Android's tokenized Music Local sharing page with browse/search, web playback, per-track
  downloads, and a browser-generated ZIP. The iOS server uses app-owned imported/downloaded files,
  stops when the active app profile changes, and requires Nuvio to remain foregrounded. It serves
  files in bounded 128 MiB HTTP ranges; building the ZIP happens in the receiving browser and needs
  enough client memory. The page is currently English-only. Android's server can continue outside
  the foreground UI and streams a server-generated compressed ZIP.
- The app-wide Music mini-player and collapsible NuTube player are implemented with the existing iOS
  Compose/MPV host. Android Media3 notification/session integration, decoder selection, IPTV frame
  extraction, HDR diagnostics, and native picture-in-picture have no equivalent in the current iOS
  player bridge.
- NuTube uses Android's active TV browse IDs for Home and the Live, Music, Gaming, Sports, and News
  feeds. Trending is retired upstream. The Playlists page also reads `FEplaylist_aggregation` for
  account playlists alongside the library response. Per-profile settings include remembered tab,
  hide/reorder controls, feed filters, region, auto captions, and a preferred video height. When a
  height is selected, iOS uses a matching progressive MP4 if available and falls back to its normal
  resolver otherwise. The default NuTube tab order follows Android's Home, Subscriptions, History,
  Playlists and category feeds, with Search retained as an iOS page. A profile-scoped compatibility
  setting now prefers H.264 and requests video up to 1080p; when YouTube exposes no matching lower
  stream, the resolver can still fall back to an available format. Android's device-specific codec
  and hardware-decoder profile selectors have no equivalent in the iOS resolver/player bridge.
- Music audio-quality, skip-silence, fade, and EQ choices are stored per app profile. iOS resolves
  YouTube audio at the selected bitrate cap and applies its effects in MPV; the software EQ curve is
  an iOS adaptation rather than the Android device equalizer. Device output-rate and bit-perfect
  indicators remain unsupported.
- Ported Music LAN Party with the upstream guest page and JSON protocol, shared playback queue,
  track search, lock and approval controls, guest-owned queue removal, and skip voting. The host is
  an iOS foreground server: background suspension or app termination can end guest access, and iOS
  has no Android-style foreground-service notification or persistent-host guarantee.
- NuTube and Music downloads share the iOS Downloads repository. The Wi-Fi-only policy is available
  in Settings › Downloads and media settings; iOS applies it to URLSession requests. Video downloads
  remain limited to direct progressive MP4 formats, and YouTube Music downloads to direct M4A. iOS
  cannot convert HLS video. Large playlists must stay open while their item URLs are resolved and
  queued, though already-queued file transfers can continue through background URLSession.
- Google Drive uploads require the user to configure an OAuth client in Music settings. Imported
  Files audio and completed Music downloads are supported; per-file uploads are limited to 256 MB,
  buffer the audio in memory, and may be suspended when iOS backgrounds the app. iOS does not mirror
  Drive changes or delete uploaded copies.
- The iOS provider set is YouTube Music, Navidrome, WebDAV, imported Files audio, direct HTTPS audio,
  supported HTTP JSON add-ons, and Google Drive upload for local music files.
- Navigation intentionally differs: the user selected customizable root tabs, iOS More after five
  visible items, and a separate Profile/Settings control. This preserves the approved iOS navigation
  design rather than Android's phone menu behavior.
- The Subscriptions request uses the pinned Android TV browse context and `FEsubscriptions` query,
  including the selected profile's bearer token and page-id header, matching the pinned engine's
  selected-account headers. iOS does not send the account data-sync identity as `onBehalfOfUser` in
  the TV request. Parsing prefers
  the TV secondary-navigation tabs used by Android's `BrowseResultTV.getTabs()`, with standard
  browse tabs as a compatibility fallback. The newest-first list follows the pinned engine's item
  source order (root grid, right-column playlist, selected `FEsubscriptions` tab, then root shelf),
  parses TV and regular feed renderer variants, and follows up to ten continuation pages while the
  combined list has at most 60 videos, as `BrowseService2.continueIfNeededTV()` does. Repeated
  cursors stop cleanly and a continuation failure preserves loaded videos while showing an error.
  It identifies channel tabs by thumbnail and browse ID, reads the selected tab's nested TV
  `sectionListRenderer` used by the upstream TV-list helper, and falls back to scanning that selected
  tab for video renderers. It displays the upstream “Most relevant” shelf, Shorts shelf, and channel
  row separately from the newest-first video list. Initial loading has a bounded timeout; empty and
  partially-loaded account feeds now explain whether videos, channels, or a continuation failed.
  Channel uploads use the same TV Videos-tab params as the upstream browse helper, then try the
  returned Videos endpoint and the `VL`-prefixed stable uploads playlist. When the direct channel
  page is an empty shell, the iOS channel view reuses matching videos already parsed from the
  signed-in Subscriptions feed.
  Unsupported non-empty feed layouts and network failures are shown as errors. If YouTube returns
  channel navigation without feed videos, iOS tries recent uploads from up to four subscribed
  channels as a bounded fallback, with an on-page notice. Empty channel and feed results show an
  explicit refresh/retry message. No authenticated iOS run has verified the signed-in feed yet, so a
  successful build alone is not evidence that the feed works.

## Current upstream dev alignment (2026-12-22)

The upstream Mobile `dev` tip was refreshed to `7734d10bc52fe043c983210bf903f9fcec69ba16`, 276
commits beyond the shared `6173a63d1d8d4e0854beb35a0371d99e5bf93be3` sync snapshot. The candidate
contains this tip as an ancestor. Upstream `mobile-media` (including its engine) has no changes since
the prior media audit at `9984c8b772078abc2ca633cc0ae1ece5ff7797dc`; the NuTube and Music behavior
described above remains the current upstream media port.

For the wider current-dev audit, 229 of the 255 changed common-source/resource paths since `9984c8b`
match the candidate byte-for-byte. The remaining 24 paths are iOS adaptations in root navigation,
localized resource additions, asynchronous Home catalog loading and playback scheduling, the Infuse
deep link, Simkl redirect, stream resolution, and sideload updater presentation. All upstream keys
from the changed localization files are present in the candidate. The two removed common files are
also absent from the candidate. No current upstream common-source file is missing from the candidate.

The iOS candidate now includes the current upstream shared application changes, with the existing
iOS implementation retained where the platform needs a different host:

- Simkl account-backed rewatch sessions, pre-play consent, run close/removal, account refresh,
  completion thresholds, anime receipts, and plan correction.
- Trakt snapshot sync and iOS persistence, MDBList v2 scrobble handling and completion thresholds,
  and the current history/sync reconciliation behavior.
- Library status lists, cross-device status sync, watch-activity automation, picker actions, and
  poster-menu actions.
- Subtitle and audio-sync reliability fixes, remembered player brightness, subtitle sync controls,
  and playback completion/seek behavior.
- Add-on catalog visibility rules, stream-template formatting for supported sources, rating order
  and logo sizing, Home Continue Watching fixes, and current updater-channel behavior.
- Current shared NuTube/Music settings wiring, while iOS keeps its page host, account storage,
  Downloads pipeline, MPV playback, and source integrations.

The iOS-specific navigation decisions remain in place: NuTube and Music are optional reorderable
native tabs, iOS More contains overflow after five visible tabs, and Profile/Settings is separate.
All NuTube/Music quick-access and continue-watching rows stay off the app Home screen at the user's
direction. iOS uses its own Music mini-player instead of Android's persistent Music bar. Android
media-session/UI code and test changes are not copied into the iOS candidate. The fork's Build IPA
Artifact workflow now has an optional GetMac backend (`getmac-tahoe`) for the connected free runner;
no release workflow was run and no paid allowance was used.

The latest upstream media behavior now also has iOS ports for the signed storyboard scrub preview,
one-shot Music URL refresh/resume, the TV Subscriptions tab parser and “Most relevant” shelf, and
local Music import duration/cover extraction. These use the existing iOS API, Coil, Files picker,
Keychain, Downloads repository, and MPV host in place of Media3 and Android storage services.

The current candidate also ports Android Music Home's distinct Because, New releases, and Music
Videos rows. Radio results preserve the audio/video marker, the rows have profile-scoped visibility
and order controls, and recommendations restore from a profile-scoped JSON cache keyed to a taste
fingerprint. The iOS curator follows Android's daily/weekly seed rotation and recommendation groups;
it uses linked artist browse IDs from YouTube Music track bylines when available and retains exact-name
search as a compatibility fallback for old cached or unlinked rows. The Now Playing artwork opens
the linked album or artist page when YouTube provides those browse IDs.

Music playback settings now also match upstream's bitrate quality choices, skip-silence toggle,
fade duration, and Off/Flat/Bass/Vocal/Rock EQ presets. The iOS MPV bridge applies the effects in
software; its fixed five-band EQ is an adaptation of Android's device-dependent equalizer. YouTube
Music downloads retain the chosen bitrate cap during URL refresh. These playback controls still need
runtime verification on iOS.

Upstream Mobile `dev` was rechecked on 2026-12-22 and remains at
`7734d10bc52fe043c983210bf903f9fcec69ba16`; no newer upstream commits were available to port at
that check. The device-code sign-in and Subscriptions feed work is statically reviewed, but no
authenticated iOS runtime session has confirmed that YouTube returns the expected video rows.
Earlier Debug runs
`50932015136`, `50934569578`, `50937098620`, `50939665786`, `50942121288`, `50944611763`,
`50947071149`, `50949506263`, and `50951925719` ended in the runner queue without executing build
steps; `50956949495` and `50979664509` ended before checkout. Run `50981997516` checked out the
integration input but Kotlin/Native compilation failed before IPA packaging. Run `51001228029`
remained queued for 15 minutes and was canceled by GitHub without runner steps. Run `51005978461`
also ended as a queued-run failure with no executed steps or artifact. Later compile diagnostics
were fixed, including the multiplatform Base64 API mismatch. Those repeated GitHub-hosted queue
timeouts were stopped after the user connected GetMac. The new candidate will be built once through
the fork Build IPA Artifact workflow using Debug, the integration branch as both workflow ref and
source input, and the connected GetMac free runner. `CURRENT_PROJECT_VERSION` is 235 for that
candidate. A matching successful artifact and exact commit still need confirmation; a successful
build alone will not establish signed-in feed behavior.
