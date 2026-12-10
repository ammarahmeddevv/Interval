# Interval: product spec (stage 2)

Status: draft for review. Visual direction is chosen separately (see the directions board); this spec is direction-independent.

## 1. What Interval is

A movies-and-TV app for Android TV, built for the remote. It is made for one household first, at public-release quality, and it is free. It runs on NuvioTV's engine: the addon protocol, stream resolution and player plumbing stay. The surface is new.

**Simple on the surface, powerful underneath.** A new user sees Home, a title, sources and Play. Everything else, like addons, debrid, players and sync, stays reachable but is never in the way.

### Goals
- Finding something to watch takes a few seconds, not a scroll marathon.
- Picking a source is a clear, informed choice made every time, never a guess.
- Every watch can become a rating or a diary entry in two presses, and doing so never interrupts the film.
- Each profile is a person: its own history, watchlist, ratings, stats and connections.
- On a 2.7 GB, 32-bit TCL TV it feels quick and never hangs.

### Non-goals
- Anime-, live-TV-, music- or game-first features. Movies and TV only.
- Phone, tablet or desktop layouts. Android TV only.
- A Nuvio account, a cloud backend, or social feeds. Interval is local-first; Trakt is optional.
- Hosting or recommending sources. Interval shows what the user's addons return.

### Anti-goals: it has failed if…
- It reads as a recoloured Nuvio, or as an "AI-generated" streaming template (purple gradients, glassy cards everywhere, generic hero carousel).
- A spinner can run forever, or a failure leaves a dead button with no reason or next step (today's "Playback unavailable").
- Anything says "synced" when nothing was confirmed by an API.
- A rating prompt appears over playback, or twice for the same watch.
- An existing Stremio/Nuvio addon stops working.

## 2. Research: what to take and what to avoid

| App | Take | Avoid |
|---|---|---|
| Apple TV (tvOS 26) | Vertical poster tiles for density. Continue Watching as integrated cards with progress and text on the art. Player controls float over the picture. Profile picker on wake. Calm motion. | Effects that need a fast GPU (refraction/blur) on a low-end TV. |
| Netflix (2025 TV redesign) | Top navigation that is always one press of **Back** away. Focused title shows runtime, year and a one-line reason *why* ("Rated 4.5★ by you", "New season"). | Autoplaying trailers on focus. Focused card so big that only 4 titles fit. |
| HBO Max | Editorial voice: named collections with a line of copy, not "Popular - Movie". Type-led layouts. | Promo-heavy hero that crowds out the user's own stuff. |
| Disney+ | Collection pages with their own art and colour. | Brand-hub tiles (no brands here; addons are not brands to the user). |
| Plex | One watchlist and one search over every source. | Mixing "your library" and "discover" until users can't tell what they can actually play. |
| Letterboxd | Diary (date, half-star rating, like, rewatch flag, short review), four favourites, year stats, lists. | Social feed (out of scope). |
| Serializd | Rate a show, a season and an episode separately; quick logging (their 2026 addition). | Stats weighted only by minutes (users dislike it). Count episodes and titles too. |

## 2a. Visual direction (chosen 2026-12-05)
"Quiet chrome, the film's own art." Boards: `.design/final/` (open `.design/index.html`).
- **Title = the film's logo** over a full-bleed still (Apple TV). Typed title only when no logo exists.
- **Whole screen tinted by the art** (Netflix): the dark swatch of the focused backdrop becomes the page colour (see 5.1).
- **One credit line** ("Wim Wenders, 2023") and one plain sentence (MUBI). **One status chip** at most (Max).
- **The file in plain words** before Play: "4K, Dolby Vision, Atmos. Torrentio, cached on Real-Debrid" (Infuse).
- **End times everywhere**: "Start now and it ends at 23:16", "16 min left, ends 21:28".
- Type: Hanken Grotesk. Meta joined with commas, never middle dots. White pill for the main action, round translucent icon buttons, white focus ring.
- Library as a shelf of spines in each title's colour, wearing its logo.
- Left out: glass panels, red buttons, autoplaying trailers, poster walls under a faded hero.
- Type reference (2026-12-09, angelluiscreator.com): large grotesk headings set tight (about -0.03em), one idea per screen, lots of empty space, chrome reduced to one small pill. Applied to the theme's display and headline styles and to the welcome.

## 3. Navigation and the remote

- **Top bar**, not the current sidebar: Home · Movies · Shows · Search · Journal · Library, with the profile avatar at the right and Settings behind it. This is one row, always the same order.
- **Back always means "up one level"**: from a row it returns focus to the first item of that row, then to the top bar, then from the Home tab it asks "Exit Interval?" once. From any other tab, Back at the top bar goes to Home.
- **Focus restoration**: each screen remembers the focused item by stable key (title id + row id), not by index. Returning from Details lands on the same poster even if the row reloaded.
- **One focus model** replaces 436 ad-hoc `FocusRequester`s and 99 `BackHandler`s: a per-screen focus memory and a single back dispatcher. The sidebar's 15-attempt focus recovery goes away with the sidebar.
- **Focus states** are always visible from 3 m: a scale of about 1.06, a 3 px light outline at high contrast, and a soft shadow. Colour alone never signals focus.
- Long-press OK on any poster opens quick actions: Watchlist, Mark watched, Rate, Sources.

## 4. Screens

### 4.1 First run (onboarding)
Four steps, each one screen, each skippable except the first:
1. **Welcome**: name, one sentence, and the "Unofficial fork of NuvioTV" line.
2. **Who's watching**: create the first profile (name, colour/avatar). Add more now or later.
3. **Add sources**: Interval ships with Cinemeta for metadata but no stream addons, so this step explains why streams need an addon and offers the addon store, or "Install by URL" via phone (QR to a page served by the TV, reusing Nuvio's existing phone-config server).
4. **Bring your history** (optional): Letterboxd export, Trakt sign-in (device code), or skip.

No Nuvio account QR. No "Essential/Advanced" fork in the road: Advanced lives in Settings.

### 4.2 Profile picker
Shown on launch when there is more than one profile (setting: always / never). Large avatars, focus restores to the last-used profile, PIN for locked profiles (keeps Nuvio's model, max 6). Each avatar shows a one-line "Continue: The Bear S3·E4" under the name.

### 4.3 Home (discovery-first, editorial)
Order, top to bottom:
1. **Feature**: one title, not a carousel. It is chosen from Continue Watching if something is mid-episode, otherwise from the watchlist or a new season of a show the profile rated. It uses full-bleed backdrop art with the title, a reason line and Play/Details.
2. **Continue watching**: wide cards showing progress, the "S2·E5 · 23 min left" text on the art, and the source used last time.
3. **Editorial collections** built from addon catalogs and the journal, with names and one line of copy: "New this week", "Because you gave *Past Lives* 4.5★", "Short tonight (under 100 min)", "Finish what you started", "From your watchlist".
4. Raw addon catalogs come last, renamed sensibly ("Popular movies"), and the user can reorder or hide them.

All rows are deduped across addons by canonical id (IMDb, then TMDB + type), so a film appears once even if three addons list it.

### 4.4 Movies / Shows
The same structure as Home, filtered by type, plus a genre/year/sort strip at the top that drives a poster grid (`extra` on catalogs that support it).

### 4.5 Search
On-screen keyboard on the left; results on the right update as you type, debounced at 300 ms. Results are grouped as Movies / Shows / People and deduped across addons. There is a recent-searches list when empty. Voice search uses the system intent when it is available.

### 4.6 Details
The page is immersive: the backdrop fills the screen and the page takes its colour from the art (see 5.1).
- **Header**: logo art or title, year · runtime or seasons · rating · genres, a two-line synopsis that expands on focus, and the profile's own rating if any.
- **Primary actions**: Play (or "Resume 42:10" / "Play S2·E5"), Sources, Watchlist, Rate, More (Trailer, Mark watched).
- **For shows**: a season tabs row, then the episode list with stills, progress and per-episode rating stars. Long-press an episode to mark the season watched up to there.
- **Below**: Cast & crew, More like this, and Your history with this title (diary entries, rewatches).
- When no stream addon is installed or every addon returned nothing, the Play area says why in one sentence and offers the fix: "No source addons installed. Open Addon store" or "Your 3 addons found nothing for this title. Try again · Manage addons".

### 4.7 Source picker
Opened by Play every time; the user chose "pick the source every time".
- A full-height panel over the dimmed details. Sources arrive as each addon answers, with a per-addon status row: "Torrentio ✓ 24 · MediaFusion … · Comet ✗ timed out".
- Each row shows the **quality chip** (4K / 1080p / 720p), **HDR/DV**, **codec**, **audio** (Atmos/5.1), **size**, the **provider/addon**, and "cached" for debrid-cached results, plus the release name in small type.
- Default sort: last-used release for this title first, then the profile's preferred quality, then cached, then size. Filter chips: 4K · 1080p · HDR · Cached.
- Nothing auto-plays. OK plays; long-press shows the full release name and Copy link.
- Each addon has a 12 s per-addon timeout. When all addons are done or have timed out, the empty state explains what happened.

### 4.8 Player
- The engine is kept (Media3 + mpv fallback, AFR, DV handling, 12 s start watchdog with codec failover). The UI is replaced (today's `PlayerScreen.kt` is 4.8k lines).
- **Controls** float at the bottom over a gradient scrim: title, a scrub bar with chapter/intro markers, and elapsed and remaining time. Below them is a single row: Subtitles · Audio · Quality/Source · Speed · Episodes (for shows) · Next.
- D-pad: Left/Right seek ±10 s (hold to accelerate), OK pause, Up for the info strip, Down for the controls row, Back hides the controls, and Back again asks "Stop watching?" only when more than 5 minutes are left.
- Skip intro/recap/credits chips appear at the bottom right (IntroDB/AniSkip). **Up next** appears at the credits: a card with a 10 s countdown that can be cancelled.
- Subtitles: addon plus embedded tracks, with size, background and offset settings saved per profile.
- Errors: a clear sentence ("This source stopped responding.") and **Try next source** (the next row from the picker list) or **Back to sources**. No silent spinner beyond the 12 s watchdog.

### 4.9 Rating prompt (never during playback)
- **When**: on the post-play screen (credits reached or more than 90% watched and the player exited), for a movie, an episode, the end of a season (last episode), and the end of a show (series finale).
- **How**: a small sheet at the bottom of the post-play/details screen with half-stars controlled by Left/Right, OK to save, ♥ to like, and "Later" or Back to dismiss.
- **Rate later**: dismissed prompts go to Journal → "To rate". They are not shown again for that watch.
- **No repeats**: each prompt is keyed by (profile, title or episode id, watch session id). Rewatches get a new session id, so they prompt again, marked as a rewatch.
- **Season and show**: after the season finale, one combined prompt offers "Rate episode" with a secondary "Rate season". The show prompt appears only after the series finale or when the user marks the show finished.

### 4.10 Journal (Letterboxd/Serializd-style, per profile)
- **Diary**: a chronological list of watches showing date, title, rating, like, rewatch and an optional short review (typed via the on-screen keyboard or the phone-entry page).
- **Ratings**: half-stars for films, episodes, seasons and shows, kept separate (a show's rating is not the average of its episodes, but the average is shown alongside).
- **To rate**: the "later" queue.
- **Stats**: this year and all time, counting titles, episodes and hours; top genres; most-watched show by *episodes* (not minutes); rating distribution.
- **Favourites**: four films and four shows, shown on the profile.
- **Connections**: see 6.

### 4.11 Library
Watchlist, Watched, Lists (user-made), and Collections. These are filterable by Movies/Shows and sortable by added / released / rating.

### 4.12 Addons (store)
- **Installed**: order (drag via long-press, and the order drives source sorting ties), enable/disable, configure (opens the addon's `/configure` on the phone via QR), and remove.
- **Store**: a curated list of known community addons with descriptions and type badges (Streams / Metadata / Subtitles / Catalogs). Install by URL or QR. A health check pings `manifest.json` and shows the response time.
- Compatibility stays exact: manifests, resources, idPrefixes, `behaviorHints`, `configurationRequired`, signatures and Nuvio's `clientResolve` all work unchanged.

### 4.13 Settings
Two levels. **Simple** covers Profiles, Playback (preferred quality, subtitle style, auto-play next), Addons, Connections and About. **Advanced** covers players and decoders, AFR, debrid, plugins, usenet, media servers, network and diagnostics, all present but tucked away. About shows the version, "Unofficial independent fork of NuvioTV", GPL-3.0 with a link to the source, and credits.

## 5. Systems

### 5.1 Artwork-driven colour
- Each title gets a palette (dominant, muted dark, vibrant) extracted once from its backdrop at 64 px wide, off the main thread, and cached by image URL.
- The background is a vertical gradient from the muted-dark swatch to near-black, with a fixed scrim under text so contrast is always ≥ 4.5:1, whatever the art.
- Colour crossfades over 400 ms after focus has rested for 250 ms (so fast scrolling does not strobe).
- No live blur and no alpha `saveLayer` on the TV class of device (a Kineo finding). Pre-blurred tiny backdrops are scaled up instead.

### 5.2 Unified catalog and identity
- Canonical key: `imdb:tt…` when known, otherwise `tmdb:{movie|tv}:{id}`, otherwise the addon id as-is. Episodes use (show key, season, episode). Never match by title.
- Home and Search rows merge items from all addons by key and keep the richest meta.
- The journal and watchlist store the canonical key and every alias seen, so history survives an addon swap.

### 5.3 Reliability
- Every network load has a timeout and an end state: content, empty (with reason), or error (with Retry). There are no unbounded spinners anywhere; any loading indicator older than 12 s turns into the error state.
- Addon failures are isolated: one dead addon never blanks a row or the source list.
- Offline: Home shows cached rows with a quiet "Offline, showing saved results" line.

### 5.4 Performance budget (TCL, armeabi-v7a, ~1 GB free)
- Cold start to interactive Home in under 3 s; warm start under 1.2 s.
- D-pad focus moves render at 60 fps with no frame over 32 ms in rows.
- Posters are decoded at display size (≈ 220 × 330); backdrops at 1280 wide at most; there is a memory cache cap.
- Baseline profile kept and regenerated for new screens.

### 5.5 Profiles
Nuvio's model is kept (max 6, id 1 primary, PIN, per-profile DataStores). Each profile owns: history, watchlist, journal, ratings, stats, connections, subtitle style and preferred quality.

## 6. Letterboxd, Serializd, Trakt (legitimate methods only)

| Service | In | Out | Shown as |
|---|---|---|---|
| Letterboxd | Import the official export ZIP (diary, ratings, watched, watchlist, reviews). Optional: read the public RSS feed for new diary entries. | A CSV in Letterboxd's import format, which the user uploads at letterboxd.com/import. | "Imported 1 Dec 2026 · 412 films", "Export ready, 6 new since last upload". |
| Serializd | Not possible (no API, no export). | Via Trakt: Interval → Trakt (official API), then the user runs Serializd's Trakt importer. | "Sends via Trakt · last import is up to you". |
| Trakt | Official OAuth device code: history, ratings, watchlist. | The same, confirmed by the API response. | "Synced 2 min ago" only after a 2xx response. |

**Moving files between the TV and a computer**: the TV serves a small local page, reached through a QR code on screen. On that page the user uploads the Letterboxd ZIP or downloads the export CSV, on the same network. This reuses Nuvio's existing phone-config web server.

If Letterboxd grants API access later, a real connection replaces the CSV path behind the same screen.

## 7. What stays out of the default UI
Watch party, calendar (as a tab), media servers, usenet and the plugins UI stay in code but are reachable only in Advanced settings. Supporters stay out of the UI.

**Decided 2026-12-09: the Nuvio account stays.** Its sign-in (QR) and sync are kept, because addons, Continue Watching, history and the library for every profile come through it. Without it each TV would need its addons added by hand.

## 8. Decisions on the former open items (2026-12-10)
- Profiles: no "household" step in the welcome. Profiles stay in Settings > Profiles.
- Addons: no curated store list. Users add their own addons (by address, or from a phone through "Manage from phone").
- mpv: an automatic backup only. ExoPlayer is the engine; when a stream fails to start, the player switches to mpv by itself. mpv is not offered as a choice in Settings.
