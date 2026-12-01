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

## Recordings
- Catch-up saves that fail because the phone is out of space now say so straight away, instead of quietly trying again every half hour
- Opening a recorded show's folder from the Recordings row on Home: Back from the folder goes straight back to Home
- Recording optimization (from bArKEr), Settings › Live TV › Recordings, Off by default: set to HEVC and new finished recordings and catch-up downloads are shrunk to HEVC while the app is open and nothing is playing or recording (Android only). Progress, Cancel and Retry show in Recordings. Only progressive H.264 recordings with one audio track are converted; anything else, or a copy that isn't smaller, keeps the original. Recordings going to a network folder are converted before they upload. The choice stays on each phone (not synced)

## Faster and lighter

## Sports
- Game panel, goal pop-ups and Backups now know the game on channels with no guide when they're played from the game's page; channel list scores also show on add-on streams and on guide-less channels Sports lists under only one live game

## Other
- New Home rows: **Downloaded** and **Recordings** (Settings › Homescreen › Add a row › Saved), the same rows as on the TV. Downloaded movies play from the row, shows open their episodes; recordings play where you left off, recorded shows open their folder. Back returns to Home. They stay on Home (and can be added) even when Live TV is off
- Home rows added on a TV that this phone doesn't know yet are no longer deleted when you change rows on the phone
