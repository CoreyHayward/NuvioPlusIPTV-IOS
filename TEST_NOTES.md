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
- **Posters match the rest of the app** in On Demand and Calendar: your poster service if you set one in Nuvio, otherwise the poster from the add-on highest in your list. TMDB's plain posters are only used when no add-on has the title.
- **On Demand opens with Home's banner** of titles you have, with Tidy View on or off. Tap one to open it. The playlist menu now sits next to Movies and Series.
- Settings › Downloads: NuTube videos can be kept **inside the app**, out of your gallery, and a folder picked for Movies & TV can be cleared again. Videos you already downloaded can move along, and Downloads has **Move all to…** for them.

## From Nuvio Mobile 1.1.0-beta.12
- Automatic subtitle sync is faster and more reliable, also for versions with cuts.
- Built-in Usenet: new filters, sort priority and search modes for each indexer, and results can be filtered by indexer.
- Your place is kept when a source changes, fails or a torrent stops, also when it hadn't started playing yet.
- Your audio track is kept when subtitles reload the player.
- Add-ons you add, remove or move are no longer undone by an older synced list.
- More add-ons can be installed, and skip intro tries again after a failed lookup.

## Good to know

## Fixed
- NuTube live streams should play again. YouTube had started refusing the links they used. If it refuses one again, NuTube gets another kind of link by itself.
- NuTube and Music start faster when YouTube refuses a kind of link: the kind that worked last is used first.

## Thanks
