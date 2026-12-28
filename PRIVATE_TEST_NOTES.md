# Private test build notes

<!--
Private test notes: what's changed on dev since the last private test build (Build Private Test
App). Every change goes here with its "To test" steps, AND in TEST_NOTES.md without them. When the "What changed" box is
left empty, the private test build uses this list (headings with nothing under them are left out)
and then removes the lines it used, so the next one only shows what's new since. Typing in the box
uses the box instead and leaves this file alone.
-->

## Live TV
- **Backups** finds more copies of a channel: East and plain versions, names with or without "Channel" at the end or accents, and French Canadian copies. When a stream fails, copies in the other language are tried last. To test (#230): open Backups on a few channels that have East, French or "Channel" copies and check that none are missing and none are a different channel; check the Backup Channels of a series recording.
- Paused TV: changing channel while live TV is paused or behind live now asks first, so you don't lose your place by accident. To test: pause a channel, then swipe to another one, pick one in the channel panel and pick a backup. Each should ask. At live nothing asks.
- Big add-on lists are added much faster. To test: add or refresh a PenguPlay and an AIOStreams list, and open channels from it while it is still loading.
- Backup channels follow the TV's new rule. To test: open Backups on channels you know have copies.
- New sleep timer, move playlists up and down, delete your own groups, and Settings shows what is hidden from the Calendar.
- Live TV pauses when headphones are unplugged. A channel's own audio and captions choice comes back when you switch to it.
- Parental controls cover recordings, downloads, links and Manage, and lock again after 5 minutes away. To test: with a PIN set, open Manage and Recordings, then leave the app for 5 minutes and come back.
- Reminders ring for every profile. To test: set one, switch profile and wait for it.

## Recordings
- Several fixes to starting and keeping recordings. To test: record two shows in a row on one channel, tap Record during the first one's extra time, and delete a recording (it asks first).

## Faster and lighter
- Live TV, Sports, NuTube and Music are prepared when the app is installed or updated. To test: open each one right after updating.
- Guide updates use far less memory. To test: update a big guide, then check that it fills in and still opens straight away after a restart.

## Sports
- New game card styles: Split (default), Gradient, Stacked and Tiles, as on the TV, on every game card, with a pop-up that asks once per profile (not again if the TV already asked and the two are synced), and one color rule for a team everywhere. To test: open Sports and check the pop-up: tap each style, switch Show scores, then Done; open Sports again and check it doesn't come back. For each style look at My Sports (the big card and the rows), All Events, a league page, a game page, a Sports row on Home in both shapes and Multiview's games, with a live, an upcoming and a finished game, a race or golf tournament, a fight card, tennis and a football game (star, record and who has the ball still show). Hide scores and check none shows and no team is faded. Also check a long cricket score, a small phone and a phone turned sideways.
- Leagues you follow now send scoring alerts too, not just teams. Basketball, handball, netball and Aussie rules leagues only send the final score; a team you follow still sends every score. Scoring Alerts are off unless you turn them on. (#228, #229). To test: turn on Scoring alerts, follow a whole hockey or football league and wait for a score, also with the app closed; follow the NBA whole and check that only finals are sent; then follow one NBA team and check its scores are sent.
- World Juniors: teams show their hockey crests, and games are also found in guides that say "United States" or "Czech Republic". To test: open the World Juniors under Hockey, check the crests, and check that a USA game and a Czechia game find their channels.
- Fixed: Sports no longer says it couldn't reach the scores service when only one league has a problem (ESPN dropped rugby's Nations Championship). A league that fails is also asked less often. Please leave Sports open for a while and check that the red message stays away, and that it does appear after a few minutes offline.
- Games are found in guides in other alphabets. To test: check that your normal English games still find the same channels.
- Opening a game again shows its add-on streams right away. Each add-on's streams stay until that add-on has answered, so a slow one no longer makes working links disappear. A search that's under way also finishes after you leave the game's page. To test: open a live game that has add-on streams, go back, open it again and check they are all there at once and stay while it looks again; open a game, start a channel full screen before the slow add-ons answer, then look in Backups; switch off an add-on and open the game again (its streams should be gone); switch profile and check the other profile's streams don't show.
- When an add-on stream of a game stops working, the app asks that add-on for a new link before it switches to another channel. To test: watch a game on an add-on stream for a long time, or open one whose links are old, and check it comes back on the same stream; with a stream that's really dead, check it still moves to another channel within a few seconds. A report has the line "trying a new link from its add-on" when it happened.

## Fixed
- Protected (Widevine) channels play in the normal player, not only in Multiview. To test: a Widevine channel from an M3U full screen, with the VPN off and on, then switch to a normal channel and back, turn the phone, and use picture-in-picture. The TVNZ channels only work in New Zealand. Also check ClearKey channels still play.
- Game cards: fixed a name clash that stopped the phone Beta from building. To test: open Sports and look at team names on the cards in all four styles.
- Music videos: fixed the line that stopped the last Beta from building. To test: play a music video for more than a minute.
- NuTube and Music no longer stop after 30 to 60 seconds because YouTube refuses the video or song. If YouTube still refuses one, it's fetched another way and plays on, up to three times. To test: play several videos and songs for at least 3 minutes each, signed in and signed out, also a long video, a Short and a music video, and skip ahead a few times. Nothing should stop or pause for long. If one does stop, send a report right after: it has lines like "NuTube: HTTP 403 at 45000ms" and "NuTube: switched client from … to …".

## NuTube and Music
- NuTube live streams: go back in the stream, see how far behind live you are, and jump back with **Go live**. To test: open a stream that's been live for an hour or more. Drag the bar or double-tap the left side: the bar, the 'behind live' tag and Go live show; go to the start of the bar, then back to live with Go live and with the bar's end. Pause a few minutes and play: it goes on from there. Try a stream with a short rewind and one that doesn't allow it (no bar, as before). Tell me if going far back ends up at live.
- NuTube: the video's **description** is under the title. Times and links in it can be tapped. To test: a video with a long description: 'more' opens it, a time jumps there, a link opens the browser, Show less closes it. A video without one shows views and date as before.
- NuTube full screen: **Up next and suggestions**, swipe up on the video. To test: full screen, swipe up on the video: the row opens; swipe down, the ✕, Back and a tap beside it close it. Swipe down with it closed still leaves full screen.
- NuTube: **Not interested** now works on every video, live streams too, and the video stays away. A live stream that ends while you watch goes off the page. To test: long-press a video on Home, in a search and on the Live tab, pick Not interested, refresh and restart: it stays away. Also from the video's page. A video YouTube suggests to you should also teach YouTube.
- Downloaded music: **Shuffle all** plays every downloaded song in a random order, and **Play all** plays them in order. Podcasts have their own **Podcasts** section, by show, and stay out of the shuffle. To test in Music > Local: Shuffle all and Play all with a podcast downloaded never play the podcast.
- Podcasts pick up where you stopped, downloaded or streamed. Each episode shows how much is left or that you played it. To test: play an episode for a minute, stop, play it again from Local and from a search. Let one play to the end: it says Played and starts over next time. Songs must still start at the beginning.
- Mark a download as a podcast (or back as music), one episode or the whole show, when YouTube Music doesn't label it. To test: the three dots on a song, Mark as podcast, once with Only this one and once with Whole show; download another one from that show. Then Mark as music. The menu also has Move to for a downloaded song now.
- Music settings: the download quality is there too, next to the streaming quality. To test: change it there and check Settings > Downloads shows the same.

## Settings
- Stalker portals: new **Box type** (MAG200 to MAG524) for providers that only accept one model. The device options are now right under the MAC address. To test: a portal that works now keeps working without changing anything. Pick another model, save, open the portal's settings again and check it stayed, also after a backup and restore and on a second device.
- New VPN choice, **App information around the VPN**: when scores, artwork, ratings or trailers don't load through a Full app VPN, they can load over your normal connection. Off unless turned on (#226). To test, setting off: trailers, posters and channel logos load normally, with and without the VPN. Setting on, with a VPN server that doesn't work: scores, artwork and a trailer load, while channels and add-ons stay blocked. Must pass before a Stable release.
- New under Channels & playlists: Channel Order, Number Channels 1, 2, 3…, Group Order, Show Favorites and Show Recently Watched. Group by Playlist shows when groups are sorted by name and you have more than one playlist. To test: change each one and check the Live TV list and the guide follow.
- Many settings were renamed to match the TV (Start Recording Early, Past Shows Kept, Backup order and so on). What they do is the same.
- Goals in the game you're watching, Live scores on channels and Open the game from the reminder are now the phone's own. To test with a TV on the same setup: change each on the phone and check the TV's Goal Pop-ups, Score on the Info Bar and Switch to the Game Automatically stay as they were.
- Remember audio track is a real switch. To test: turn it off, pick another audio track on a channel, switch away and back: the channel's usual track should play. Turn it on again and your pick should come back.
- Skip commercials automatically turns on finding them and the Skip button. Let auto-play pick On Demand moves its tab to first. To test: turn each on and check the others follow.
- Profiles, sync & backup: "Choices for each setting" is now "Other settings" and only lists settings without their own line. To test: open it and change one.
- Music fades of 5, 8 and 10 seconds are kept and used, never more than a third of a song. To test: pick 10, let a song end into the next, then try it at 1.5× speed and with a very short song.
- New **Live TV & extras** in Settings, laid out like the TV app: 11 categories, each with headings to tap across the top. Live TV, Menu & Features, NuTube, Music, Downloads, VPN and Profiles & Sync moved here, and so did Quality Rules and Sort Sources (from Playback › Stream selection), Seek thumbnails (from Playback) and Watch Stats (from Account). To test: open every category and heading and check that your choices are as you left them, on a phone and on a tablet. Search Settings for "days ahead", "parental" and "quality rules": each should open on the right heading. With no playlist, "Add playlist" on the Live TV page should open Channels & playlists.
- Under most Live TV settings a line says who it is for and which devices get it ("All profiles · All devices"). Tap it to change that; it turns colored when it is limited. "Whole page applies to" does all the settings under a heading at once. To test: set one to only this profile, switch profiles and check the other one kept its own.
- Settings your Nuvio account syncs stay with it after you change who they are for, and the phone you shared a setting from always wins. To test on two phones or tablets with the same account: in Profiles & Sync › Choices for each setting, set Decoder priority to sync on phone A, wait a minute, open phone B and check it took A's value; then change it on B and check A follows. Also switch a setting between This profile and All profiles and check it keeps its value after a restart.

## Other
- NuTube Shorts: the next Shorts load in the background, so swiping starts them almost at once. To test: open a Short, check the first one shows a picture (not black), swipe up several times at a normal pace, then quickly; swipe back down and up again; pause and swipe; open comments and close them; leave the app and come back; go through 30 or more in one go; then play a normal video and check it still opens, docks and goes full screen.
- Trailers that YouTube sends as a stream play again (#225). To test: play trailers of several movies.
- Updated to Nuvio Mobile 1.1.0-beta.12: better automatic subtitle sync, Usenet filters and search modes, your place and audio track kept when a source changes, and add-on changes no longer undone by an older synced list. To test: change source halfway through a movie and right after opening one with a saved spot; do the same with an On Demand title from a portal; play something with styled (ASS) subtitles in a second language track; add, move and remove an add-on, then check it on another device; switch profiles and check each keeps its own add-ons; turn subtitle auto sync on for an episode; connect Trakt again; then check that a Live TV channel, a backup channel and a replay still open and reconnect.
- Updated to Nuvio Mobile 1.1.0-beta.11. To test: next episode with auto-play on, seeking and resuming a movie, the Trakt lists, switching profiles with debrid or plugins set up, and that a Live TV channel or a replay still reconnects after the connection drops.
- Episodes with embedded streams now also search your add-ons, on the streams page and in the player. Auto-play picks an add-on stream first. To test: a title with embedded streams, with auto-play off and on, and the next episode.
- Downloaded NuTube videos play in the main player instead of the small one. To test: play one from Downloads, change the picture size, leave halfway and open it again (it should carry on), then play one with an external player turned on. Try a video saved in the app and one saved to a folder. They should not show up in Continue Watching.
- Fixed: a stray \ showed in front of apostrophes and quote marks in some texts, in every language.
- Playback › Up Next: "Are You Still Watching?" now always shows. It is greyed out, with a note, while Auto-play Next Episode is off.
- Sports: leagues like FIBA, EuroLeague and Liga ACB no longer go missing from the league lists, or show without a name in Following, when the page opens quickly.
- About 10,000 missing translations added. On Demand: View All no longer opens empty, and a series page says when its episodes didn't load.

## Thanks
- Scottrulz, who found why protected channels only played in Multiview and sent a fix.
