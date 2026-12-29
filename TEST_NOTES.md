# Test build notes

<!--
Public Beta notes: what's changed on dev since the last public Beta (Release Beta to Users). Users read
these, so write them like release notes: short, what's new and what's fixed, no "To test" steps and nothing
internal. The same change goes in PRIVATE_TEST_NOTES.md too, with its "To test" steps. When the "What
changed" box is left empty, the Beta uses this list (headings with nothing under them are left out) and then
removes the lines it used. Lines that went out in a Stable release (Release Stable to Users) are removed
too. Typing in the box uses the box instead and leaves this file alone.
-->

## New
- More of the TV app's settings are on the phone: Starting group, Start in Full Screen, Buffer Size, country flags on groups, the favorite star and catch-up icon in the guide, and two-line show titles.
- What you watch and how Live TV works now matches between your phone and TVs, including whether a setting is for all profiles or only yours. How the guide and channel list look stays separate on each.
- NuTube and Music settings now have the "Applies to" line too: choose all profiles or just yours, and all devices or only this one.
- NuTube and Music settings now sync between your phone and TVs: hidden channels and words, SponsorBlock, DeArrow, playback speed, autoplay, pinned playlists and more. Quality and how the pages look stay separate on each.
- Usenet providers and indexers now sync between your phone and TVs, encrypted, along with your playlists. If you typed different ones on both, you keep them all.
- NuTube videos have a playback speed, from 0.25× to 2×: tap the gear on a video, then Playback speed. It's remembered for the next video.
- First-time setup: right after signing in, one page asks what you want to set up: IPTV, add-ons, debrid, media servers, NuTube, Music, tracking and Usenet. Pick what you use and skip the rest. If your account is already set up, you go straight to the app.
- Assign EPG has a tab for each guide, so you can look through one guide at a time.
- Your favorites and recently watched channels show right away when Live TV opens, while the rest of a big playlist is still loading.
- A game's channels have All, IPTV and Add-ons buttons when it has both kinds.
- Teams without a color of their own now get their crest's color on game cards, like on the TV app.
- NuTube can play louder than normal: +3 dB and +6 dB under Volume.
- Seek thumbnails can also use Seekr's pictures where your phone has none yet. Off until you turn it on and enter your own free key; the key stays on your phone.
- Skip Intro can recognize openings and endings by their sound, for shows no skip service knows. Off until you turn it on in Settings, Playback, Skip segments; sharing what it finds is a separate switch, also off.
- My Sports is split like on the TV: the big card has your games that are live or on today, and the row under it, now called Upcoming, starts with the next days, so a game no longer shows in both.
- Point Spread, off by default, like on the TV: shows the favorite and the betting line on games, like KC -3.5, and whether the favorite is covering during and after the game. Turn it on in the Live TV settings, under Sports.

## From Nuvio Mobile 1.1.0-beta.12

## Good to know

## Fixed
- The screen stays on while a NuTube video or Short plays.
- A playlist that's turned off for a profile is no longer used as a backup for that profile's series recordings.
- Problem reports no longer include your playlist logins, passwords or full stream links.
- Recordings, series and repeats only say they're set once they're really saved. If the phone can't save them, it says so.
- Saving a catch-up show stops with a clear message when the phone runs low on storage, instead of filling it up.
- Guide files that list a channel late, or leave out when a show ends, no longer lose shows.
- When a provider sends a half-finished guide, only that guide keeps its old listings and your other guides still update.
- Several playlists sharing one guide each keep their own guide time shift, and updating one of them updates the guide.
- Shows from earlier today move too when you change a guide's time shift.
- Searching the guide finds titles with accents and other alphabets, however they're capitalised.
- Guides picked in Assign EPG on the phone and the TV are combined instead of one replacing the other, and copied channels keep their guide in every profile.
- Changes you make while a sync is running are no longer undone.
- A channel renamed by your provider keeps the captions and audio track you picked for it.
- College games are found on channels that use a school's short name (FDU, W. Michigan, UNC), similar school names are no longer mixed up, and channels that have moved on to something else go last.
- The up and down arrows in league tables start fresh with a new season.
- Hide Scores no longer lets a finished game's status ("Final/OT", a cricket result) or a highlight's title give the result away.
- Channels whose link looks like TS but sends a playlist start properly, and pause, rewind and recording work on them.
- Pause and rewind work on channels that send their pieces as parts of one big file.
- Seek thumbnails work on secure (https) links, come out black far less often, are tried again once you pause, and say when they're slow instead of "Making thumbnails" forever.
- Recordings use your poster service, and shows recorded from 24/7 channels get the show's poster instead of a title named like the episode.
- On Demand series show their episodes on providers that send seasons as a list, and new episodes appear within a day without restarting the app.
- Continue Watching keeps titles like "Blade Runner 2049" and "Blade Runner" apart.
- Continue Watching and show pages use the Calendar's airing dates, so tomorrow's episode isn't shown as out today.
- Continue Watching titles you watched from your provider play straight from it again, even with no add-ons.
- Music: a long playlist plays to its end, not just the songs already on screen.
- Music: no more crash on songs without a video, and tapping a search suggestion plays that song.
- Music: Radio and autoplay no longer repeat the song that just played, and the sleep timer also stops a song that's still loading and music videos.
- Last.fm plays made without internet are kept and sent later.
- Music: a queue with the same song twice removes and jumps to the right one, and turning shuffle off puts the order back.
- Music: new songs and artists can climb into your mixes once your history is full.
- Music says there's no internet connection instead of a server error, and keeps your saved mixes offline.
- Music: long uploads to Google Drive no longer stop after an hour, and a deleted Drive folder is made again.
- Accented letters typed on the phone setup, Navidrome and party pages arrive correctly.
- NuTube lists no longer stop early when a page fails or your filters hide it: there's a Try again button, and an error page can be tried again too.
- NuTube: channels you hid stay hidden in Home and search too, and two channels with the same name are no longer mixed up.
- NuTube: the quality limit works on upright videos, sponsor parts are skipped again when a video loops, and a video never shows the last one's details or comments.

## Thanks
- dwk001, for Point Spread in Sports.
