# Private test build notes

<!--
Private test notes: what's changed on dev since the last private test build (Build Private Test
App). Every change gets the same line here AND in TEST_NOTES.md. When the "What changed" box is
left empty, the private test build uses this list (headings with nothing under them are left out)
and then removes the lines it used, so the next one only shows what's new since. Typing in the box
uses the box instead and leaves this file alone.
-->

## Live TV

## Recordings


## Faster and lighter


## Sports

## Other
- Updated to Nuvio Mobile 1.1.0-beta.10: library statuses, much better automatic subtitle sync with a new panel, Simkl rewatches, rebuilt Trakt sync, rating order and remembered brightness. Please check Home, Continue Watching, Trakt sign-in and sync, the player, external players and subtitles.
- Updates: everyone now starts on Stable. Frequent test builds are only for people who pick Beta in Settings › About › Update channel and confirm the warning, and switching back offers the last Stable version when it fits.
- Test notes are now split: private test builds use their own list, so they no longer take lines away from the public Beta notes.
- New "Build Private Test App" button in Actions: keeps sending test builds to the private test app, even after Build Test App switches to public Beta releases.
- Music: songs that failed with "The link stopped working" now try other ways of getting the song from YouTube before giving up. Failed song downloads now show in the debug report (what YouTube answered).
- Music Library opens much faster: your YouTube Music likes and playlists show straight away from the last visit and update quietly in the background, and the first songs appear while a big library is still loading. Pull down to refresh still reloads everything.

