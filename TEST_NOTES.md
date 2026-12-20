# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV

## Recordings


## Faster and lighter


## Sports

## Other
- NuTube Subscriptions works like the YouTube app: the Channels tab is gone and your channels now sit in a row along the top of Subscriptions, with a dot on ones that have new videos. Tap a channel to see just its videos (with Videos, Shorts and Live chips, plus View channel and Subscribed); tap it again to go back to everything. All at the end of the row opens your full channel list, sortable by Most relevant, New activity or A–Z, with Manage to unsubscribe. Filter chips (All, Videos, Shorts, Live, Unwatched) sit over the feed, and your channels' Shorts show as a shelf after the first video.
- NuTube search works like YouTube's: results come in YouTube's own order instead of a long list of channels first. A channel card only shows at the top when you searched for that channel by name. New chips under the search (All, Videos, Shorts, Channels, Live) narrow the results, and Shorts show as a sideways shelf of tall cards instead of filling the screen one by one.
- NuTube videos: Full screen now stays full screen instead of flipping back upright, and turning the phone sideways while a video plays shows it full screen (like YouTube) instead of a jumbled page. Leaving full screen while sideways turns the screen upright until you turn the phone upright too.
- NuTube and Music settings are the same in both places now: Settings › NuTube and Settings › Music list every setting the page's ⚙ has (quality, SponsorBlock, add-ons, Last.fm and so on), and the Music page's ⚙ has "Play while browsing" and "Keep playing in background". These settings are now translated too.
- Music downloads work like the TV now: downloaded songs are saved as real music files (named Artist - Album - Title) in the phone's Music folder › Nuvio + IPTV, where other music apps see them too. Music has a Local tab (where "On this phone" was): Downloaded comes first, grouped by album (tap to open, hold for Play, Shuffle, Move to and Remove), with songs still downloading on top (Pause, Cancel, Try again). Below it: Phone music (plays in Music's own player), Navidrome, WebDAV and Saved queues. The ⋯ next to Downloaded has Save songs to (Music folder, with your other downloads, or a folder you choose), Pause all, Share on your network, Upload to Google Drive and Remove all. Holding any song anywhere in Music opens a new menu with Play, Add to queue, Download (or Cancel / Try again / Remove download) and Save songs to, plus the old options. The Library's Downloads tab and the separate Downloads page are gone. Songs downloaded before this keep playing and show in Local too. Sharing on the network and Google Drive upload now include your downloaded songs.
- Fixed the test app not building after the NuTube search change (nothing changes in the app itself).
