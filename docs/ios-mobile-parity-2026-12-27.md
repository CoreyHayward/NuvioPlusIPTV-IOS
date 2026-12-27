# Android Mobile main parity candidate (iOS)

Upstream: `homelessbrian/NuvioPlusIPTV-Mobile` main, commit `733eac3782484ae588450ce615a1f743b951a48c`.
Base: iOS dev, `f1e1688ec8f31d1aa3a870f93fc9684be053740f`.

## Ported upstream behavior

- Keep saved playlists and On Demand catalogs when provider category/title responses fail; iOS implements the new store queries against its existing indexed SQLite database.
- Per-Xtream-playlist stream format with confirmation for applying across all playlists; select and move multiple channels/groups.
- Sports picker includes late-loaded leagues, supports following leagues, and updates the visible list. Retain the existing iOS retry and quiet-cache behavior rather than duplicating it.
- Hide download buttons and home-row channel numbers; upstream playback settings, inline ClearKey propagation, account-switch sync confirmation, download error presentation and translation updates.
- Preserve iOS release/CI configuration, existing guide optimizations, VPN protection, PiP and native persistence. Android-only media modules are deliberately not added back to this iOS project.

## Experimental media pages (Full iOS builds)

NuTube and Music remain opt-in via Menu & Features. Existing App Store distribution policy is unchanged.
The iOS implementations now use separate browsing/playback/download state, continuation handling and native playback lifetimes. Music has a dedicated audio-only player so tab navigation does not destroy playback; background play uses the existing bounded VPN playback lease. Signed-in account operations require the appropriate account. The unified Downloads page separates native videos, songs and movies using the normal durable queue.

## Validation

GitHub-hosted runners only. Code review and static checks are not evidence of playback success on an iPhone. Before enabling for a broad release, test with authorized/local fixtures:

- Fresh launch, enable NuTube/Music separately, switch profiles and tabs, disable each feature.
- NuTube: guest search, pagination, channel page, direct video URL, captions/chapter seek, rotation, mini-player, next video, download a permitted progressive MP4 and play it offline.
- Music: import a local audio file, queue/skip/pause/seek, navigate tabs, use lock-screen controls, configure background playback on/off, and test integrated VPN interruption with protected authorized sources.
- Downloads: filters, retry/pause/resume/delete, offline playback, and ensure feature/profile switches do not expose another profile's items.
- Retest Live TV guide, score overlay, sports filters, PiP, Usenet picker, and account sync with authorized inputs.

Known gaps: NuTube offline acquisition is currently limited to direct progressive formats (no split-stream mux or HLS-to-offline conversion); remote dubbed soundtrack selection is limited to loaded native tracks. Platform-dependent account, media source, background and playback paths need real-device testing. Do not treat the iOS candidate as complete Android parity until verified.
