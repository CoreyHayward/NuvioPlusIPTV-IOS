# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Find in Nuvio picks the right movie when two have the same name: the listing's description now counts, not just which one is more famous
- Show details in the guide have a Fix match button to pick the right show or movie yourself; Find in Nuvio then opens it (the same pick as Recordings' Fix match, synced with the TV)
- Xtream logins can have backup servers: if the main address is down, the next one is used automatically
- Xtream playlists can use a tidier channel list from an M3U link (playlist menu › Channel lineup), while still playing through Xtream
- Changing channels now gets priority over background work, so tuning feels quicker
- Rewind starts once the spot you picked is actually ready to play
- Restarting an add-on channel gets a fresh link from the add-on
- A channel only remembers a switch to TS once it actually starts playing
- Backups list: copies of the same channel are found even when playlists name them differently (local channels' call letters, SportsNet versions, US package prefixes, NHL team channels); channels opened from a custom group find their backups too

## Recordings


## Faster and lighter
- Big guides use much less memory (repeated guide text is stored once)


## Sports
- New Sports setting "Include Hidden Groups" (off by default): turn it on and channels in groups you hid from Live TV can also be found for games. Hidden channels and hidden playlists still stay out. It takes effect at the next channel search.
- A finished game's Replays & highlights now also offer the full game from your channels' catch-up and your own recording of it; people without Nuvio Live Sports get a button that opens Add-ons
- Edit League List: press and hold a league to move it up or down, so Sports lists your leagues in your order (the order syncs with your TV)
- Team names written with dots, like "N.E.C." or "A.C. Milan", now match their usual spelling, so those games find their channels and show up when you search by name
- Sports rows (My Sports): games already played sit off to the left, and each row opens with the game on now or next in the first spot. Before, a row could open on games that had finished since the row was last loaded.
- Unfollowing a league (like WWE) no longer comes back after syncing: what you follow in Sports now syncs one item at a time, so another device's older list or an unrelated Sports change can't bring back something you removed

## Other
- Updates: everyone now starts on Stable. Picking Beta in Settings › About › Update channel shows a warning first (several test builds a day, may crash). Going back to Stable offers the last Stable version when it’s safe to. bArKEr’s change. Test: switch to Beta, Cancel once, then confirm; switch back to Stable.
- NuTube and Music on the phone (bArKEr’s port from the TV). Both start off: turn them on in Live TV settings › Channel display, then open them from the three-dot menu in Live TV. NuTube videos can be downloaded for offline viewing (Saved & downloads). Test: sign in, play a video, download one, play some music.
- Live TV guide: quality badges (HD, FHD, 4K) can be shown on channels, and the phone no longer undoes the TV’s “Show quality badges” choice when syncing. More of the TV’s guide display options are now on the phone (compact or detailed rows, two-line names, programme times, channel counts, group icons, All channels shortcut, remember last group, automatic name cleanup).
- Sports Hub: team and league logos, game card styles, up to three pinned scores and a score card in the player.
- Low-memory phones load the guide as you scroll instead of all at once.
- The new settings, the Beta warning and the NuTube/Music screen buttons are translated into every app language.
- Much more of Live TV, Sports, Recordings and their menus now shows in the phone's language instead of English
- Profiles & Sync › Choices for each setting: groups follow the Settings menu order, settings are listed A–Z under clearer headings, and a new "All settings in this group" row changes a whole group at once

- Updated to Nuvio Mobile 1.1.0-beta.8: animated start-up logo (then the Nuvio + IPTV screen as before), torrent streams can be downloaded, media-server downloads use the original file, library badge on posters, Catalogs and Collections moved to Settings › Content & Discovery (the "Add a row" button for Live TV, Sports and On Demand rows moved there with the catalog list), better right-to-left subtitles, resume without a flash of the first frame, clearer messages when a profile can't be created, setting changes that failed to sync are sent again
- Profiles & Sync › Choices for each setting has a row for the new "Show library badge" poster setting
- Catch-up: watching a show that's still on from its start no longer stops at the point you started it; it carries on with the rest, then switches to live once it catches up
- Live TV guides: a guide download that gets cut off partway no longer replaces fuller listings that were already saved
- Seek previews: black preview pictures on movies and episodes are tried again on a nearby frame (old black ones are made again)
- On Demand Tidy View: Directors show how many of their films you have, initials when there's no photo, and the best-known directors come first
- Sports: a game plays on the channel that worked for it last time (per profile, last 64 games), from a game card, Watch, or the player
- Sports: no scoring alert for a game you just started watching, even if it was already on its way
- Live TV pause buffer: channels whose links don't end in ".m3u8" (for example ".../hls/..." or "output_format=hls") are now recognised as HLS
- Fixed the test build not building after the translations and Nuvio update (no changes to what you see)
- bArKEr's fixes: episodes with only a date stay "upcoming" until midnight where you are (no "New Episode" the night before). Sync change: the "sync this" switches in Profiles & Sync now apply to your whole account, and a replaced OpenVPN profile now reaches your other devices (test with two devices).
- Seek thumbnails now work for downloads saved in a folder you picked, and for downloads whose names have special characters (like # or brackets). Test: play such a download and move through it.
- Opening the app: the animated Nuvio intro now stays on its last frame (with the loading spinner) until the app is ready, then fades straight into it. The old "Nuvio + IPTV" loading screen no longer shows up after the animation. Test: open the app from closed.
