# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Guide: channel names with a frame rate ("BBC One FHD 50FPS") get the plain name's guide; name matches stay within the same country (an Austrian TV1 no longer gets Bulgaria's TV1); a guide file the provider is slow to start sending gets 4 minutes instead of 90 seconds
- Guide: "No information" entries are no longer stored (the guide shows a gap the same way), and a channel the guide file lists twice gets one schedule instead of shows on top of each other
- Guide on catch-up channels: an aired hour with nothing listed shows as a replay tile you can tap to watch that hour
- Guide search: new Channels / Shows in the guide choice; Shows lists every airing of a show (aired, on now and the days ahead) with its day, time and channel; tap one for its details, replay or watch
- Catch-up: the kind of link each provider answers is remembered after the app closes, so the first replay after a restart starts faster; one-piece catch-up streams close their connection when done (fixes "Unexpected status line" on the next link)
- Channel logos: asked for in the app's name (some logo sites refused the default); a logo that won't load falls back to the channel's other one (guide's or playlist's)
- Add-on channel lists (PenguPlay's "Channels - TV" and others): the whole list loads, not just the first 200 channels, and the add-on's own guide covers every channel, page by page. Requests to add-ons on the internet are spaced out to stay under their limits (PenguPlay allows 15 a minute), so a big list can take a few minutes to update in the background; tuning a channel never waits. If an add-on says it's being asked too often, the app waits and carries on; any other failed request is tried once more, and a page that still fails keeps everything read before it. Add-ons that offer bigger pages ("limit") are asked for 2,000 channels at a time. The app log says why an add-on failed
- Add-on channel lists with their own guide (Stremio's native EPG, like PenguPlay's "Channels - TV") now fill the guide with the add-on's own schedule, matched to each channel exactly; name matching only fills in channels the add-on has no schedule for. Lists added before this pick it up after Update now
- Add-on channel lists (like CNCVerse Bridge's) are saved properly again: their channels were written on one line, so the list came up empty
- Subtitle size and position for Live TV and catch-up (Settings › Live TV › Watching, or the player's subtitle menu), separate from movies; Android's automatic closed captions switch now shows in Watching
- A slow channel lookup no longer opens Live TV after you've started a movie, recording or another channel
- Multiview on HDMI: muted panes stay muted (sound kept as PCM)

## Recordings
- Starting a second recording while one is already going no longer restarts the recording notification (could freeze the app for a moment)
- Recordings of the same show go in one folder even when the guide added a part to one title ("South Park - City Endings" with "South Park"), when both matched the same show
- Recordings missing a description now get the guide's one when the guide's end time had moved, are checked against the guide again when opened, and can find TMDB's by the episode's name when the guide gave no season/episode number; episodes inside a show's folder show these descriptions too
- Keyword recording: in a channel's Schedule choose Keyword (e.g. "College Football") to record every upcoming show with it in the title; manage in Recordings › Rules

## Faster and lighter

## Sports
- Game panel while watching a live game (Game button in the player): score, events, stats, line-ups and table; opens below the video upright, beside it sideways. Events also on the game page
- Channel checks like the TV (Sports › Watching › Channel Checks): resolution, fps and whether a channel works, one at a time, remembered for an hour; new Preview on the game page
- A feed that switched to a backup moves down and shows Used backup; measured fps no longer disappears after a retune
- Quick Hide/Show scores in the Sports Hub; local time in the header
- Channel Order (was Backups & Game Channels) gains Preferred groups, used by Sports too

## Other
- VPN profiles: new "Allow LAN access" switch (off by default) so a stream from a server on your home network (e.g. local AIOStreams) connects directly instead of through the VPN; internet streams still follow your VPN setting
- Download from Home: Download in the poster and Continue Watching menus (movies straight to a source, shows pick an episode)
- On Demand downloads show the file size before starting
- Watch Stats (Settings › Account, off until you turn it on): today, this week and all time, top channels and genres
- Movies and episodes on ExoPlayer stop buffering at the set memory limit; optional adaptive buffer in Playback
- Start-Up Report shares as a text file; it also says why a VPN wait or source lookup took long
- Low-memory phones (2 GB or less): fancy subtitles use one worker, fewer stalls
