Interval 1.0.0-beta.2, a fix for the first test release.

## Fixed

- On a new install (or any Home whose first row isn't Continue Watching), Up from the first row did nothing, so Play and the top bar with Settings and Search couldn't be reached. Up now goes to Play, then to the top bar.

Interval is an unofficial, independent fork of NuvioTV. NuvioMedia and the Nuvio project don't make, endorse or support it, so please don't report Interval problems to them.

## Install

Download `app-full-armeabi-v7a-release.apk` (most TVs) or the `universal` APK and install it with a file manager or `adb install`. It installs as its own app (`app.interval.tv`), next to Nuvio. Sign in with your Nuvio account to bring over your profiles, addons and history.

## What's different from Nuvio

- **Navigation:** a top bar with Home, Movies, Shows, Search, Journal and Library, in place of the side menu.
- **Home:** a hero that follows focus, showing time left and when a film ends. New rows: From your watchlist, Because you rated, New this week, and Short tonight (under 100 minutes).
- **Journal:** your diary, ratings, a To rate list, favourites and stats. It can import and export Letterboxd files, and sync directly with Letterboxd and Serializd.
- **Sources:** 4K, 1080p, HDR and Cached filters, counts for each addon, the release you played last listed first, and a 12-second limit per addon. Long-press a source to see its full release name.
- **Player:** Subtitles, Audio, Source and Speed buttons on the main row, and a clear message with a way forward when a link is dead. mpv is now only an automatic backup for streams that won't start in the main player.
- **Library:** filter chips, a watched mark, and sorting by rating.
- **Offline:** without a network, Home shows the rows it saved last time. Slow screens show Retry instead of loading forever.
- **Fewer settings by default:** Calendar, Watch party, and Media servers/Usenet/plugins are off until you turn them on in Advanced. Trakt is hidden.

## Known gaps

- What happens when a full-length film ends, and the rating prompt after an episode, haven't been tested on a TV yet.
- Only tested on one TCL Google TV (Android 14, 32-bit).

Source code: GPL-3.0, the same license as NuvioTV.
