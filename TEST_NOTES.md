# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- TV setting changes (like quality badges) are no longer undone by the phone on the next sync
- Google Drive backup is no longer overwritten if Drive couldn't be read for a moment
- Cancelling a NuTube download and retrying it right away now works

## Recordings


## Faster and lighter


## Sports

## Other
- Counts like "5 settings" show the real number again, and some translated pop-ups show the right provider/value
- NuTube loads again (Home, Search and Subscriptions showed "Unable to create call adapter")
- New menu bar: pick which pages sit in the bottom bar (up to 5) and which go under the new More tab (four squares). Set it up in Settings › Menu & Features: Bar / More / Off for each page, drag to change the order
- More holds every page not in the bar (On Demand, Calendar, Recordings, Downloads, NuTube, Music) plus Settings, Switch Profile and Edit menu. Your current tabs stay; only Settings moves into More
- NuTube and Music have their own pages in Settings (no longer inside Live TV settings), and open straight from the bar or More
- Live TV's top row is shorter (Search, Guide, Multiview, Settings) and its ⋯ menu is just for playlists

- Fixed the test build failing on the Settings screen (NuTube, Music and Menu & Features pages)
