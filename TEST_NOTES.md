# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- VPN (from bArKEr): playlist, guide and On Demand updates (manual and scheduled, Xtream, M3U and add-on lists) now go through the VPN when it covers your streams, like on the TV. If the VPN can't connect, the update stops instead of going around it
- Catch-up no longer gets stuck loading slowly on some providers: one failed replay no longer switches a provider to its slower kind of link for good, and the app keeps trying the faster kind. Each playlist's menu in Live TV settings has a new Catch-up format option (Automatic / Always HLS / Always TS), and switching Prefer HLS on makes every playlist try HLS again
- Pause and rewind live TV on the phone (from bArKEr), Settings › Live TV › Watching, all Off by default: Pause and rewind, Rewind from when I tuned in (1–30 min) and Cache catch-up on this phone, with a Go live button. Built-in Android player only; these choices stay on each phone
- Channel long-press (from bArKEr): change or reset a channel's number, copy a channel to another group and remove the copy. Reconnect automatically and channel logo choices are now in Live TV settings
- Guide (from bArKEr): rename a playlist from its heading's menu (no re-download); a channel's details can check which of its other feeds are working (Check alternatives)
- Fixes (from bArKEr): some OpenVPN profiles that were refused now import; playback that stopped after the VPN dropped restarts once the VPN is back; some broken HLS channels now play; picture no longer squashed/stretched on some HD channels
- Tablets (from bArKEr): extra Multiview layouts in landscape, and a pane can be made full size and back with Back
- Live TV: a channel that freezes (no error, picture stuck) is reloaded after 15 s; if it freezes again within 3 minutes, or never starts twice, it moves to a backup feed of the same station (as on the TV). Needs Reconnect automatically on; the backup also needs the backup channel switch
- Pause and rewind: live HLS channels are saved in the quality you were watching instead of always the top quality, so the saved copy keeps up on slower internet (as on the TV)

## Recordings
- Catch-up saves that fail because the phone is out of space now say so straight away, instead of quietly trying again every half hour
- Opening a recorded show's folder from the Recordings row on Home: Back from the folder goes straight back to Home
- Recording optimization (from bArKEr), Settings › Live TV › Recordings, Off by default: set to HEVC and new finished recordings and catch-up downloads are shrunk to HEVC while the app is open and nothing is playing or recording (Android only). Progress, Cancel and Retry show in Recordings. Only progressive H.264 recordings with one audio track are converted; anything else, or a copy that isn't smaller, keeps the original. Recordings going to a network folder are converted before they upload. The choice stays on each phone (not synced)
- Commercials (from bArKEr), Settings › Live TV › Recordings, all Off and marked BETA: Show commercial skip, Skip commercials automatically, Find commercials in new recordings (runs while the phone is idle and charging); Find commercials / Skip commercial in Recordings and the player
- Recordings (from bArKEr): Delete recordings after (Never by default), Keep forever per recording, Move to another location, and Save new recordings to a folder you choose on the phone or SD card (Choose a folder / Reconnect)
- Calendar (from bArKEr): Calendar entries show the real guide airing (channel and time) when there is one; movie bells; Record when listed / Remind when listed / Record new episodes from the Calendar

## Faster and lighter

## Sports
- Game panel, goal pop-ups and Backups now know the game on channels with no guide when they're played from the game's page; channel list scores also show on add-on streams and on guide-less channels Sports lists under only one live game
- Sports (from bArKEr): team rosters, player pages and richer Top Players in game pages; Preferred Channel Groups can be edited on the phone (Sports settings and Following); Replay only offered for Stalker games the portal can really replay; editing Sports settings on the phone no longer resets TV-only Sports settings

## Other
- New Home rows: **Downloaded** and **Recordings** (Settings › Homescreen › Add a row › Saved), the same rows as on the TV. Downloaded movies play from the row, shows open their episodes; recordings play where you left off, recorded shows open their folder. Back returns to Home. They stay on Home (and can be added) even when Live TV is off
- Home rows added on a TV that this phone doesn't know yet are no longer deleted when you change rows on the phone
- On Demand (from bArKEr): Tidy View (Trending, Popular, Top Rated, Genres, Directors) in On Demand Options; Artwork choice (TMDB / My addons / Provider); Shuffle sort that keeps its order while scrolling; choose where search looks and whether a title plays straight from your provider; Stalker movies and episodes can be downloaded
- Home rows (from bArKEr): an existing Channels / Sports / On Demand row's source can be changed in its edit sheet
- Backups (from bArKEr): exporting a setup keeps options like Clean On Demand group names; phone-only buffer choices aren't copied from a TV by sync
- On Demand Tidy View: an Adult folder at the end of Genres (as on the TV), with a lock while parental controls lock adult content; the PIN opens it and also opens adult groups on the normal On Demand page until the app is closed. Hold it to hide it like the other folders
- The new texts from bArKEr's phone PRs (and Adult) are translated into all the app's languages
