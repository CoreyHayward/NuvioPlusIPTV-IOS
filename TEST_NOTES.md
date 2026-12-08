# Test build notes

<!--
What's changed on dev since the last test build. When Build Test App's "What changed" box is left
empty, the test build uses this list (headings with nothing under them are left out), and then
removes the lines it used, so the next test build only shows what's new since. Add lines under the
headings as changes land on dev. Typing in the box uses the box instead and leaves this file alone.
-->

## Live TV
- Assign EPG: the guide channel you picked yourself now shows at the top, ticked, when you open it (before, you had to search for it), and Automatic shows the matched channel's name, ID and guide
- Xtream logins on a server with a folder in its address (like TiviMate allows, e.g. http://provider.com/iptv) now work: the folder is kept instead of being cut off
- Sync: your own groups, favorites and hidden lists are never wiped because one device's copy is missing them, and a first sync combines both sides instead of one replacing the other
- Sync: channels in your own groups no longer vanish on devices still on the released app
- Add-on channel lists (like PenguPlay's "Channels - TV") no longer break when the add-on changes: if its address or the list's id changed, the app finds the list again in your installed add-ons, saves it and carries on, keeping your favorites and hidden groups. No more "didn't answer" / "no longer offers" pop-ups that only went away by removing and re-adding the list
- The guide no longer goes blank after an update when the provider's guide file was only half filled in: if a new guide download suddenly covers less than half the channels, the guide you had is kept (a guide that really got smaller is used after three downloads in a row)
- Recently watched: hold a channel in it to remove that one, or hold the Recently watched group to clear it (as on the TV)
- Pause buffer: when a channel stops sending video while you're paused or rewound, what was saved still plays to its end and then it goes back to live with a message, instead of sitting on a frozen picture (as on the TV)
- Multiview: HDR channels no longer look dark. An expanded HDR pane plays in the phone's video window; in the grid one HDR pane tries it first and, if the picture stays smooth, up to two use it from then on (if it goes black or choppy it switches back by itself and the phone remembers)
- Setup Sync: before a sync that would take out groups or favorites (or using or combining with the saved setup, restoring the earlier copy, or the first sync after an update), the phone saves an automatic backup. The newest 3 are under Profiles & Sync › Backups › Automatic backups, and one tap restores one

## Recordings
- Recordings now remember where you got to (resume, a Watched tick, "min left", a progress bar), and it follows the recording to your other phones and TVs on the same account; Mark as watched / unwatched in a recording's menu
- Network Folder: an optional Away address for the same NAS (for example through Tailscale when you're not home), with a Home / Away switch under the folder in Live TV settings. Your current address becomes Home (by bArKEr)
- Long or back-to-back recordings on Android 14+ phones no longer get cut off (or close the app) after 6 hours of recording in a day
- Recordings played on this phone can no longer be read by other apps on the same phone

## Faster and lighter

## Sports
- Game page: fight cards show weight classes in full ("Middleweight", not "Midd")
- Sports scores now load with the app's VPN on (Full app mode): Sports talks to ESPN and our scores service outside the VPN (streams stay inside), and if ESPN still won't answer, scores come from the shared copy instead of an empty page with "HTTP 403". When both fail, the message now says why each one failed
- Sports scores should no longer fail for everyone in some countries with "Couldn't reach the scores service (HTTP 403…)": the app stopped pretending to be a web browser when asking ESPN, which ESPN had started refusing
- While watching a game: no more score alerts for the game you're already watching (other games' alerts still come); goal pop-ups only in sports where a score is a big moment (soccer, hockey, American football, baseball, rugby, lacrosse), not every basket
- Sports uses less data in the background: while nobody is looking at scores, the app checks the score list every 5 minutes instead of every minute. Anything you're watching or following stays as fast as before: the Sports page, a game, the match centre and your teams' games
- Game Autoplay (Settings › Live TV › Sports, under Best channel first), same as on the TV: tapping a live game can play it straight away, or check 1–5 streams first and play the best one that works; Off (the default) opens the game as before. With Check streams first, the game page's Watch button checks too. A mode picked on the phone or the TV follows you to your other devices
- Pick your teams: follow a whole league too (the Follow chip under the leagues), as on the TV; followed leagues get a ★ and their own row on My Sports
- Leagues no longer vanish from Sports when the league list briefly fails to load
- Finding games in your guide is much faster on big guides (each show's text is worked out once instead of for every channel and game)
- Recheck gives streams that timed out longer to answer, and normal checks wait a little longer (10 s) (by bArKEr, as on the TV)
- Pick your teams: follow all of a sport's leagues at once (the chip under the leagues)
- Edit League List: search for a sport or a few leagues and turn all of them on or off at once
- A live or upcoming game with no channel yet is looked for as soon as you open it, then every minute while its page stays open; with Game Autoplay on, a game you tapped plays as soon as its channel turns up

## Other
- VPN (OpenVPN): the status no longer gets stuck on "Waiting for a verified VPN connection" during long sessions while everything plays; it now sorts itself out without turning protection off and on
- When add-ons don't answer (for example with the VPN on) and only On Demand copies come back, the source list now says so at the top, tries the add-ons again once by itself, and then points to Refresh
- VPN (WireGuard): when the VPN server never answers, the VPN page explains that a WireGuard file works on only one device at a time; the Setup Sync note on that page says the same
- French: Library, Downloads and a few other screens no longer crash the app when opened (some French text was in the app twice)
- New Settings › Profiles & Sync page on Android (by bArKEr): pick, setting by setting, whether it's the same for all profiles or just this one, and whether it syncs to your other devices; copy only chosen settings to other profiles. Setup Sync's switches now live there too (Live TV › Setup Sync links to it), and each opens to show the single settings inside. Every name on the page can now be translated
- Calendar: one Calendar now. Nuvio's Calendar button (in the Library) opens the same Calendar as Live TV's, with Nuvio's look: Agenda (date down the left, that day's shows, movies and games beside it), Week, and Month (each day shows a picture of what's out, today in an accent circle, "+2" for more). Upcoming / Airing today / Recently aired / Following and the filters all stay
- Calendar follows the same shows as Nuvio's own Calendar (your Trakt, Simkl and MDBList lists too; shows put on hold or dropped are left out); shows TVmaze doesn't know (anime and more) get their dates from your add-ons; premieres use Nuvio's badges
- Calendar's Following tab shows every show followed for you as well as your bells, each marked with why (Watching, Library, Your lists)
- Updated to Nuvio Mobile 1.1.0-beta.5 (everything new in Nuvio's own updates beta.4 and beta.5 comes along)
- On Demand Tidy View: only shows its own rows and folders now (the playlist groups no longer appear underneath); if there's nothing to tidy, a "Turn off Tidy View" button shows instead
- On Demand Tidy View: switching Movies/Series while in a genre stays in that genre instead of going back to the main page; inside a genre the Movies/Series buttons only show when it has both, and never in a director (movies only)
- On Demand: the page title stays on one line
- Movie and series pages: Download in the ⋯ menu next to Play (a movie opens its downloadable sources, a series the episode picker)
- Favorites: a favorite channel stays in Favorites (and the Home Favorites row) when you hide its group; hidden channels and parental-locked groups still keep it out
- Downloads are now shared by every profile on the phone, like on the TV. Each profile still won't see On Demand downloads from playlists or groups it hides or has PIN-locked, and keeps its own Continue Watching. Switching profiles no longer reloads the downloads list. On first open, each profile's existing downloads are merged into one list; if two profiles saved the same title, one copy is kept and the extra file is deleted
- Settings search now finds Live TV settings too (playlists, guide, channels, playback, On Demand, Sports, Calendar, recordings, backup): tap a result and it scrolls to that setting and highlights it; Back returns to your search (by bArKEr)
- Profiles & Sync is now one page in Settings (under Account) with Profiles, Sync, Backups and each setting's choices; sections open in place and a setting's choices open in a dialog. Live TV settings keeps a "Sync & backups" row that opens it, and Settings search finds these options there
- VPN (WireGuard, Full app mode): WireGuard now runs in its own process so it can't take the app down with it (by bArKEr, as on the TV)
