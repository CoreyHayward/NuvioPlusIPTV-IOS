# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- "Add channels from an add-on" now gives Pengu Play as the example add-on
- Guide matching now reads channel names written in tiny letters (like "ᴿᴬᵂ ⁶⁰ᶠᵖˢ") and with emoji in front (like "📺 TV: A&E") as plain names, so many more add-on channels (Pengu Play's, for example) get listings from your other guides. The guide matches once more on the next open
- Playlist via add-on: its guide now fills in. It was asking for days two weeks back first and stopping before today. After updating, open the add-on playlist and tap Update now
- Guide file from this phone: Settings › Live TV › Add EPG now has "Or choose a guide file" (.xml or .xml.gz, from Downloads, Drive and so on); it becomes a guide like a link would, and editing it offers "Choose a newer guide file". A guide made from a file on another device asks you to pick the file here too
- Audio sync per channel: on a Live TV channel the player's Audio › Audio delay is now remembered for that channel on this phone (channels without one keep the phone's own delay); Settings › Live TV › Watching shows how many channels have one and can reset them all
- Group duplicate channels (Settings › Live TV › Channel Display, off by default): one row per station in the channel list, guide and player panel (the copy Channel Order prefers); its other copies stay in the player's Backups. Manage and search still show every copy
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
- Channel filters (from bArKEr): the round filter button at the top of the guide. Show only one language's channels, and/or only channels with (or without) real guide listings in the next 24 hours. Kept until you clear them and synced with the TV. While a filter is on, a small tag at the start of the group row says the language (or "Filtered"); tap it to change them
- Event channels with no listing (like "Event 3 - 8:00 PM ..."): the guide fills in a block from the event's time, marked as from the event schedule (with "End time estimated" when the end is a guess)
- Group duplicate channels (from bArKEr): many more copies of the same station now group into one row (e.g. "US| ESPN HD", "ESPN 60fps" and "ESPN USA"), while ESPN2, ESPNU, ESPN+, local and East/West feeds stay separate; All channels groups after choosing playlists
- VPN (from bArKEr): playlist, guide and On Demand updates (manual and scheduled, Xtream, M3U and add-on lists) now go through the VPN when it covers your streams, like on the TV. If the VPN can't connect, the update stops instead of going around it

## Recordings
- Inside a show's folder, episodes show their name first (the guide's episode title, or TMDB's for its season and number) with the number or date smaller after it
- Starting a second recording while one is already going no longer restarts the recording notification (could freeze the app for a moment)
- Recordings of the same show go in one folder even when the guide added a part to one title ("South Park - City Endings" with "South Park"), when both matched the same show
- Recordings missing a description now get the guide's one when the guide's end time had moved, are checked against the guide again when opened, and can find TMDB's by the episode's name when the guide gave no season/episode number; episodes inside a show's folder show these descriptions too
- Keyword recording: in a channel's Schedule choose Keyword (e.g. "College Football") to record every upcoming show with it in the title; manage in Recordings › Rules
- Recording optimization (from bArKEr), Settings › Live TV › Recordings, Off by default: set to HEVC and new finished recordings and catch-up downloads are shrunk to HEVC while the app is open and nothing is playing or recording (Android only). Progress, Cancel and Retry show in Recordings. Only progressive H.264 recordings with one audio track are converted; anything else, or a copy that isn't smaller, keeps the original. Recordings going to a network folder are converted before they upload. The choice stays on each phone (not synced)

## Faster and lighter

## Sports
- Game page channels: quality as short badges (4K / FHD / HD / SD, plus the frame rate like 25fps or 50fps whenever it's known; filled when checked from the stream, outlined when only the name says so), channel names without provider tags and quality words (the tag and playlist go on the small line under), BEST on the best working channel, and a line above the list like "All 8 working · checked 2 min ago" while Channel Checks are on; a channel found broken is dimmed
- Game panel table: every football league now gets a live table (live scores counted in as they stand), not only the Premier League, Bundesliga and Eredivisie
- Goal pop-up while watching a live game (Sports › Watching › Goal pop-ups while watching, on by default): a short card in the corner when the game scores, with the team's place in the live table; tap it for the game panel
- Game page (from bArKEr): a Recheck button next to Sort channels for upcoming and live games re-tests only the streams that failed or weren't checked yet (Android); it waits while something plays or records
- Channel Checks: add-on channels get 15 seconds instead of 7; a channel that doesn't say what kind of stream it is is tried as HLS too; picking a channel while it's being checked starts it within a second
- Sports page lighter: the "Showing it now" lines and network channels read two guide rows a channel instead of hours or a week of listings, and game searches no longer read the whole guide between a game now and one tomorrow
- Game panel while watching a live game (Game button in the player): score, events, stats, line-ups and table; opens below the video upright, beside it sideways. Events also on the game page
- Channel checks like the TV (Sports › Watching › Channel Checks): resolution, fps and whether a channel works, one at a time, remembered for an hour; new Preview on the game page
- A feed that switched to a backup moves down and shows Used backup; measured fps no longer disappears after a retune
- Quick Hide/Show scores in the Sports Hub; local time in the header
- Channel Order (was Backups & Game Channels) gains Preferred groups, used by Sports too

## Other
- Downloads: inside a show, episodes show their name first, with the episode number next to the size
- VPN profiles: new "Allow LAN access" switch (off by default) so a stream from a server on your home network (e.g. local AIOStreams) connects directly instead of through the VPN; internet streams still follow your VPN setting
- Download from Home: Download in the poster and Continue Watching menus (movies straight to a source, shows pick an episode)
- On Demand downloads show the file size before starting
- Watch Stats (Settings › Account, off until you turn it on): today, this week and all time, top channels and genres
- Movies and episodes on ExoPlayer stop buffering at the set memory limit; optional adaptive buffer in Playback
- Start-Up Report shares as a text file; it also says why a VPN wait or source lookup took long
- Low-memory phones (2 GB or less): fancy subtitles use one worker, fewer stalls
